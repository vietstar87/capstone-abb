package vn.abbank.lo.common.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import vn.abbank.lo.common.CommonTestApplication;
import vn.abbank.lo.common.event.EnvelopeCodec;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.outbox.OutboxTestListener;
import vn.abbank.lo.common.test.InfraTestBase;
import vn.abbank.lo.common.test.TestEvents;

/**
 * Graceful stop (NFR-01, BR-11): a message that is in flight when the service is told to stop finishes, its inbox row
 * commits and its offset is committed, so a restart neither loses nor repeats it.
 */
@Tag("NFR-01")
@Tag("BR-11")
class GracefulShutdownIT {

  @Test
  void inFlightMessageFinishesAndItsOffsetIsCommittedBeforeTheContextCloses() throws Exception {
    String group = "graceful-" + UUID.randomUUID();
    InfraTestBase.postgres();
    InfraTestBase.kafka();
    OutboxTestListener.reset();

    ConfigurableApplicationContext ctx = new SpringApplicationBuilder(CommonTestApplication.class)
        .properties(Map.ofEntries(
            Map.entry("server.port", "0"),
            Map.entry("DB_URL", InfraTestBase.postgres().getJdbcUrl()),
            Map.entry("DB_SCHEMA", "public"),
            Map.entry("DB_MIGRATOR_USER", InfraTestBase.postgres().getUsername()),
            Map.entry("DB_MIGRATOR_PASSWORD", InfraTestBase.postgres().getPassword()),
            Map.entry("DB_APP_USER", InfraTestBase.postgres().getUsername()),
            Map.entry("DB_APP_PASSWORD", InfraTestBase.postgres().getPassword()),
            Map.entry("KAFKA_BOOTSTRAP_SERVERS", InfraTestBase.kafka().getBootstrapServers()),
            Map.entry("lo.security.jwk-set-uri", "http://localhost:1/unused"),
            Map.entry("lo.security.issuer", "http://localhost:1/realms/unused"),
            Map.entry("lo.outbox.enabled", "false")))
        .run("--spring.kafka.consumer.group-id=" + group,
            "--spring.kafka.consumer.auto-offset-reset=latest"); // skip the backlog other ITs left on the shared topic // command-line args beat src/test/resources/application.yml
    try {
      ensureTopic();
      // with offset reset 'latest' the message must be sent only after partitions are assigned
      org.springframework.kafka.listener.MessageListenerContainer c =
          ctx.getBean(org.springframework.kafka.config.KafkaListenerEndpointRegistry.class).getListenerContainer("common-test-listener");
      int partitions;
      try (AdminClient admin = admin()) {
        partitions = admin.describeTopics(java.util.List.of("loan-applications")).allTopicNames().get()
            .get("loan-applications").partitions().size();
      }
      org.springframework.kafka.listener.ConcurrentMessageListenerContainer<?, ?> cc =
          (org.springframework.kafka.listener.ConcurrentMessageListenerContainer<?, ?>) c;
      await().atMost(Duration.ofSeconds(60)).until(() -> cc.getAssignedPartitions().size() == partitions);
      UUID loan = UUID.randomUUID();
      OutboxTestListener.DELAY_ONLY_FOR = loan;
      OutboxTestListener.DELAY_MS = 4000;
      EventEnvelope e = TestEvents.loanSubmitted(loan);
      ctx.getBean(KafkaTemplate.class).send("loan-applications", loan.toString(), ctx.getBean(EnvelopeCodec.class).serialize(e)).get();
      await().atMost(Duration.ofSeconds(60)).until(() -> OutboxTestListener.HANDLED_BY_KEY.containsKey(group + "|" + loan));

      ctx.close(); // the handler is still sleeping; graceful shutdown must wait for it

      // a fresh group reads the whole shared topic from the start, so count only this message
      assertThat(OutboxTestListener.HANDLED_BY_KEY.get(group + "|" + loan).get()).as("in-flight handler ran once").isEqualTo(1);
      assertThat(OutboxTestListener.EFFECTS.get()).as("in-flight handler completed").isGreaterThanOrEqualTo(1);
      await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(committedOffsetSum(group)).as("its offset is committed").isGreaterThanOrEqualTo(1));
      Long rows = jdbc().sql("SELECT count(*) FROM inbox_event WHERE event_id = :e AND consumer = :g")
          .param("e", e.eventId().toString()).param("g", group).query(Long.class).single();
      assertThat(rows).isEqualTo(1);
    } finally {
      OutboxTestListener.reset();
      if (ctx.isActive()) {
        ctx.close();
      }
    }
  }

  private static void ensureTopic() throws Exception {
    try (AdminClient admin = admin()) {
      try {
        admin.createTopics(java.util.List.of(new NewTopic("loan-applications", 1, (short) 1))).all().get();
      } catch (Exception alreadyThere) {
        // topic exists from an earlier IT
      }
    }
  }

  private static long committedOffsetSum(String group) throws Exception {
    try (AdminClient admin = admin()) {
      Map<TopicPartition, OffsetAndMetadata> offsets = admin.listConsumerGroupOffsets(group)
          .partitionsToOffsetAndMetadata().get();
      return offsets.values().stream().mapToLong(OffsetAndMetadata::offset).sum();
    }
  }

  private static AdminClient admin() {
    Properties p = new Properties();
    p.put("bootstrap.servers", InfraTestBase.kafka().getBootstrapServers());
    return AdminClient.create(p);
  }

  private static JdbcClient jdbc() {
    org.springframework.jdbc.datasource.DriverManagerDataSource ds = new org.springframework.jdbc.datasource.DriverManagerDataSource(
        InfraTestBase.postgres().getJdbcUrl(), InfraTestBase.postgres().getUsername(), InfraTestBase.postgres().getPassword());
    return JdbcClient.create(ds);
  }
}
