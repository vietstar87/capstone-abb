package vn.abbank.lo.scoring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Duration;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.test.InfraTestBase;
import vn.abbank.lo.common.test.TestEvents;

/**
 * T-02 failure branch (BR-14): SIMULATED forced failure (profile sim, amount % 1000 == 999) is retried 5 times in
 * total, then exactly one DLT record, one scoring_failure row and one ScoringFailed event exist, even when the
 * broker disappears right after the failure is recorded.
 */
@Tag("BR-14")
@Tag("T-02")
class DeadLetterFlowIT extends ScoringITBase {

  private EventEnvelope forcedFailure(UUID loan) {
    EventEnvelope e = TestEvents.loanSubmitted(loan);
    ((ObjectNode) e.payload()).put("amount", 50_000_999L);
    return e;
  }

  private long failureRows(UUID loan) {
    return jdbc.sql("SELECT count(*) FROM scoring_failure WHERE loan_id = :l").param("l", loan).query(Long.class).single();
  }

  private long failedEventsInOutbox(UUID loan) {
    return jdbc.sql("SELECT count(*) FROM outbox_event WHERE message_key = :k AND event_type = 'ScoringFailed' "
        + "AND topic = 'scoring-results'").param("k", loan.toString()).query(Long.class).single();
  }

  /** Reads the whole topic from the start and returns the records whose key is the loan id. */
  private List<ConsumerRecord<String, String>> recordsFor(String topic, UUID loan) {
    Properties p = new Properties();
    p.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, InfraTestBase.kafka().getBootstrapServers());
    p.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
    p.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
    p.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false");
    try (KafkaConsumer<String, String> c = new KafkaConsumer<>(p)) {
      TopicPartition tp = new TopicPartition(topic, 0);
      c.assign(List.of(tp));
      c.seekToBeginning(List.of(tp));
      long end = c.endOffsets(List.of(tp)).get(tp);
      List<ConsumerRecord<String, String>> out = new java.util.ArrayList<>();
      while (c.position(tp) < end) {
        for (ConsumerRecord<String, String> r : c.poll(Duration.ofMillis(500))) {
          if (loan.toString().equals(r.key())) {
            out.add(r);
          }
        }
      }
      return out;
    }
  }

  private void pauseBroker(Duration d) throws InterruptedException {
    var kafkaContainer = InfraTestBase.kafka();
    var docker = kafkaContainer.getDockerClient();
    docker.pauseContainerCmd(kafkaContainer.getContainerId()).exec();
    try {
      Thread.sleep(d.toMillis()); // the outage itself is the thing under test; nothing to await
    } finally {
      docker.unpauseContainerCmd(kafkaContainer.getContainerId()).exec();
    }
  }

  @Test
  void forcedFailureIsRetriedFiveTimesThenDeadLetteredOnceEvenAcrossABrokerOutage() throws Exception {
    UUID loan = UUID.randomUUID();
    EventEnvelope event = forcedFailure(loan);
    send(loan, codec.serialize(event), false);

    await().atMost(Duration.ofSeconds(90)).pollInterval(Duration.ofMillis(50)).until(() -> failureRows(loan) == 1);
    // retries are over once the recoverer has run: 1 delivery + 4 retries
    assertThat(FAILED_ATTEMPTS.get(loan.toString())).containsExactly(1, 2, 3, 4, 5);
    pauseBroker(Duration.ofSeconds(4)); // broker gone while the offset commit / relay of the recovery are pending

    drain(); // consumer is past the failed record, even if it had to be redelivered after the outage
    await().atMost(Duration.ofSeconds(60)).until(() -> recordsFor("loan-applications.DLT", loan).size() >= 1
        && recordsFor("scoring-results", loan).size() >= 1);

    assertThat(failureRows(loan)).isEqualTo(1);
    assertThat(assessments(loan)).isZero();
    assertThat(failedEventsInOutbox(loan)).isEqualTo(1);
    assertThat(jdbc.sql("SELECT count(*) FROM inbox_event WHERE event_id = :e AND outcome = 'DEAD_LETTERED'")
        .param("e", event.eventId().toString()).query(Long.class).single()).isEqualTo(1);
    assertThat(jdbc.sql("SELECT count(*) FROM outbox_event WHERE message_key = :k AND topic = 'loan-applications.DLT'")
        .param("k", loan.toString()).query(Long.class).single()).isEqualTo(1);

    List<ConsumerRecord<String, String>> dlt = recordsFor("loan-applications.DLT", loan);
    assertThat(dlt).hasSize(1);
    assertThat(codec.parse(dlt.get(0).value()).eventId()).isEqualTo(event.eventId());
    List<ConsumerRecord<String, String>> results = recordsFor("scoring-results", loan);
    assertThat(results).hasSize(1);
    JsonNode failed = codec.mapper().readTree(results.get(0).value());
    assertThat(failed.get("eventType").asText()).isEqualTo("ScoringFailed");
    assertThat(failed.get("payload").get("loanId").asText()).isEqualTo(loan.toString());
    assertThat(failed.get("payload").get("attempts").asInt()).isEqualTo(5);
  }
}
