package vn.abbank.lo.common.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.abbank.lo.common.CommonTestApplication;
import vn.abbank.lo.common.event.EnvelopeCodec;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.test.InfraTestBase;
import vn.abbank.lo.common.test.TestEvents;
import vn.abbank.lo.common.testconfig.TestKafkaConfig;

@SpringBootTest(classes = CommonTestApplication.class)
@Import(TestKafkaConfig.class)
@Tag("BR-11")
@Tag("T-01")
public class OutboxInboxIT {

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    InfraTestBase.registerDatabaseAndKafka(r, "public");
    r.add("lo.security.jwk-set-uri", () -> "http://localhost:1/unused");
    r.add("lo.security.issuer", () -> "http://localhost:1/realms/unused");
  }

  @Autowired OutboxWriter writer;
  @Autowired JdbcClient jdbc;
  @Autowired PlatformTransactionManager txm;
  @Autowired EnvelopeCodec codec;
  @Autowired org.springframework.kafka.core.KafkaTemplate<String, String> kafka;

  @BeforeEach
  void clean() {
    OutboxTestListener.reset();
  }

  @Test
  void relayPublishesInSequenceOrderPerLoanAndMarksSent() {
    UUID loan = UUID.randomUUID();
    List<EventEnvelope> sent = new ArrayList<>();
    TransactionTemplate tx = new TransactionTemplate(txm);
    tx.executeWithoutResult(s -> {
      for (int i = 0; i < 3; i++) {
        EventEnvelope e = TestEvents.loanSubmitted(loan);
        sent.add(e);
        writer.write("loan-applications", e);
      }
    });
    await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
      long pending = jdbc.sql("SELECT count(*) FROM outbox_event WHERE sent_at IS NULL AND message_key = :k")
          .param("k", loan.toString()).query(Long.class).single();
      assertThat(pending).isZero();
    });
    List<UUID> order = jdbc.sql("SELECT event_id FROM outbox_event WHERE message_key = :k ORDER BY seq")
        .param("k", loan.toString()).query(UUID.class).list();
    assertThat(order).containsExactlyElementsOf(sent.stream().map(EventEnvelope::eventId).toList());
    await().atMost(Duration.ofSeconds(20)).until(() -> OutboxTestListener.EFFECTS.get() == 3);
  }

  @Test
  void redeliveredEventHasNoSecondEffect() {
    UUID loan = UUID.randomUUID();
    EventEnvelope e = TestEvents.loanSubmitted(loan);
    String json = codec.serialize(e);
    kafka.send("loan-applications", loan.toString(), json);
    kafka.send("loan-applications", loan.toString(), json); // same eventId: a redelivery
    await().atMost(Duration.ofSeconds(20)).until(() -> OutboxTestListener.ATTEMPTS.get() >= 1);
    // give the duplicate time to arrive and be skipped
    await().pollDelay(Duration.ofSeconds(3)).atMost(Duration.ofSeconds(10)).until(() -> true);
    assertThat(OutboxTestListener.EFFECTS.get()).isEqualTo(1);
    long rows = jdbc.sql("SELECT count(*) FROM inbox_event WHERE event_id = :e").param("e", e.eventId().toString())
        .query(Long.class).single();
    assertThat(rows).isEqualTo(1);
  }

  @Test
  void onlyTheAdvisoryLockHolderMayRelay() throws Exception {
    UUID loan = UUID.randomUUID();
    CountDownLatch locked = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    TransactionTemplate tx = new TransactionTemplate(txm);
    Thread holder = new Thread(() -> tx.executeWithoutResult(s -> {
      jdbc.sql("SELECT pg_advisory_xact_lock(hashtext(:n))").param("n", "common-lib-test").query().singleRow();
      locked.countDown();
      try {
        release.await(30, TimeUnit.SECONDS);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
    }));
    holder.start();
    assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
    tx.executeWithoutResult(s -> writer.write("loan-applications", TestEvents.loanSubmitted(loan)));
    await().pollDelay(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(5)).until(() -> true);
    long pending = jdbc.sql("SELECT count(*) FROM outbox_event WHERE sent_at IS NULL AND message_key = :k")
        .param("k", loan.toString()).query(Long.class).single();
    assertThat(pending).as("another instance holds the leader lock, nothing is relayed").isEqualTo(1);
    release.countDown();
    holder.join();
    await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
      long left = jdbc.sql("SELECT count(*) FROM outbox_event WHERE sent_at IS NULL AND message_key = :k")
          .param("k", loan.toString()).query(Long.class).single();
      assertThat(left).isZero();
    });
  }

  public static List<ConsumerRecord<String, String>> readAll(String topic, Duration wait) {
    Properties p = new Properties();
    p.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, InfraTestBase.kafka().getBootstrapServers());
    p.put(ConsumerConfig.GROUP_ID_CONFIG, "reader-" + UUID.randomUUID());
    p.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
    p.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
    p.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
    List<ConsumerRecord<String, String>> out = new ArrayList<>();
    try (KafkaConsumer<String, String> c = new KafkaConsumer<>(p)) {
      c.subscribe(List.of(topic));
      long end = System.currentTimeMillis() + wait.toMillis();
      while (System.currentTimeMillis() < end) {
        c.poll(Duration.ofMillis(500)).forEach(out::add);
      }
    }
    return out;
  }
}
