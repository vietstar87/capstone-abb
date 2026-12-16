package vn.abbank.lo.common.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import vn.abbank.lo.common.CommonTestApplication;
import vn.abbank.lo.common.event.EnvelopeCodec;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.outbox.OutboxTestListener;
import vn.abbank.lo.common.test.InfraTestBase;
import vn.abbank.lo.common.test.TestEvents;
import vn.abbank.lo.common.testconfig.TestKafkaConfig;

@SpringBootTest(classes = CommonTestApplication.class)
@Import(TestKafkaConfig.class)
@Tag("BR-14")
@Tag("BR-11")
class AtomicDeadLetterRecovererIT {

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    InfraTestBase.registerDatabaseAndKafka(r, "public");
    r.add("lo.security.jwk-set-uri", () -> "http://localhost:1/unused");
    r.add("lo.security.issuer", () -> "http://localhost:1/realms/unused");
  }

  @Autowired KafkaTemplate<String, String> kafka;
  @Autowired EnvelopeCodec codec;
  @Autowired JdbcClient jdbc;

  @BeforeEach
  void reset() {
    OutboxTestListener.reset();
  }

  @Test
  void exhaustedRetriesLandOnTheSourceTopicDltExactlyOnce() {
    UUID loan = UUID.randomUUID();
    OutboxTestListener.FAIL_FOR.add(loan);
    EventEnvelope e = TestEvents.loanSubmitted(loan);
    String json = codec.serialize(e);
    kafka.send("loan-applications", loan.toString(), json);

    // 1 attempt + 4 retries (1s+2s+4s+8s) then the atomic recoverer
    await().atMost(Duration.ofSeconds(60)).until(() -> OutboxTestListener.HOOK_CALLS.get() == 1);
    assertThat(OutboxTestListener.ATTEMPTS.get()).isEqualTo(5);

    // redelivery of the same record after dead-lettering must not dead-letter twice
    kafka.send("loan-applications", loan.toString(), json);
    await().pollDelay(Duration.ofSeconds(3)).atMost(Duration.ofSeconds(10)).until(() -> true);
    assertThat(OutboxTestListener.HOOK_CALLS.get()).isEqualTo(1);

    List<ConsumerRecord<String, String>> dlt =
        vn.abbank.lo.common.outbox.OutboxInboxIT_Reader.read("loan-applications.DLT", Duration.ofSeconds(8));
    List<ConsumerRecord<String, String>> mine = dlt.stream().filter(r -> loan.toString().equals(r.key())).toList();
    assertThat(mine).hasSize(1);
    assertThat(mine.get(0).value()).isEqualTo(json); // byte-for-byte copy
    assertThat(new String(mine.get(0).headers().lastHeader("x-consumer-group").value())).isEqualTo("common-lib-test");

    String outcome = jdbc.sql("SELECT outcome FROM inbox_event WHERE event_id = :e AND consumer = 'common-lib-test'")
        .param("e", e.eventId().toString()).query(String.class).single();
    assertThat(outcome).isEqualTo("DEAD_LETTERED");
  }

  @Test
  void poisonMessageIsNotRetried() {
    UUID loan = UUID.randomUUID();
    kafka.send("loan-applications", loan.toString(), "{not json");
    // A retried message would need 1+2+4+8s = 15s before the recoverer runs; a poison message goes straight there.
    await().atMost(Duration.ofSeconds(9)).until(() -> OutboxTestListener.HOOK_CALLS.get() == 1);
    List<ConsumerRecord<String, String>> dlt =
        vn.abbank.lo.common.outbox.OutboxInboxIT_Reader.read("loan-applications.DLT", Duration.ofSeconds(8));
    assertThat(dlt.stream().filter(r -> loan.toString().equals(r.key())).toList()).hasSize(1);
    // delivered to the listener exactly once, and the business handler never ran for it
    assertThat(OutboxTestListener.RECORDS_BY_KEY.get(loan.toString()).get()).isEqualTo(1);
    assertThat(OutboxTestListener.HANDLED_BY_KEY.keySet()).noneMatch(k -> k.endsWith("|" + loan));
  }
}
