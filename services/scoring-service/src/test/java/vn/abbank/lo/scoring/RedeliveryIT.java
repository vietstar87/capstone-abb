package vn.abbank.lo.scoring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.UUID;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import vn.abbank.lo.common.event.EnvelopeCodec;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.test.InfraTestBase;
import vn.abbank.lo.common.test.TestEvents;

/** BR-11: one credit assessment (and one ScoringCompleted) per LoanSubmitted, however often it is delivered. */
@SpringBootTest(classes = ScoringApplication.class)
@Import(RedeliveryIT.Topics.class)
@Tag("BR-11")
class RedeliveryIT {

  static final String CONSUMER = "scoring-service";

  @TestConfiguration
  static class Topics {
    @Bean NewTopic loanApplications() { return new NewTopic("loan-applications", 1, (short) 1); }
    @Bean NewTopic loanApplicationsDlt() { return new NewTopic("loan-applications.DLT", 1, (short) 1); }
    @Bean NewTopic scoringResults() { return new NewTopic("scoring-results", 1, (short) 1); }
    @Bean NewTopic scoringResultsDlt() { return new NewTopic("scoring-results.DLT", 1, (short) 1); }
  }

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    InfraTestBase.registerDatabaseAndKafka(r, "public");
    r.add("lo.security.jwk-set-uri", () -> "http://localhost:1/unused");
    r.add("lo.security.issuer", () -> "http://localhost:1/realms/unused");
  }

  @Autowired KafkaTemplate<String, String> kafka;
  @Autowired EnvelopeCodec codec;
  @Autowired JdbcClient jdbc;

  private long assessments(UUID loan) {
    return jdbc.sql("SELECT count(*) FROM credit_assessment WHERE loan_id = :l").param("l", loan).query(Long.class).single();
  }

  private long scoringCompleted(UUID loan) {
    return jdbc.sql("SELECT count(*) FROM outbox_event WHERE message_key = :k AND event_type = 'ScoringCompleted'")
        .param("k", loan.toString()).query(Long.class).single();
  }

  private void send(UUID loan, String json, boolean replay) throws Exception {
    ProducerRecord<String, String> rec = new ProducerRecord<>("loan-applications", loan.toString(), json);
    if (replay) {
      rec.headers().add("x-replay", "true".getBytes());
    }
    kafka.send(rec).get();
  }

  /** The topic has one partition, so once the sentinel is scored everything sent before it was consumed. */
  private void drain() throws Exception {
    UUID sentinel = UUID.randomUUID();
    send(sentinel, codec.serialize(TestEvents.loanSubmitted(sentinel)), false);
    await().atMost(Duration.ofSeconds(30)).until(() -> assessments(sentinel) == 1);
  }

  @Test
  void redeliveredLoanSubmittedCreatesOneAssessmentAndOneEvent() throws Exception {
    UUID loan = UUID.randomUUID();
    String json = codec.serialize(TestEvents.loanSubmitted(loan));
    send(loan, json, false);
    send(loan, json, false);
    send(loan, json, false);
    await().atMost(Duration.ofSeconds(30)).until(() -> assessments(loan) == 1);
    drain();
    assertThat(assessments(loan)).isEqualTo(1);
    assertThat(scoringCompleted(loan)).isEqualTo(1);
  }

  @Test
  void sameLoanWithANewEventIdStillGetsOnlyOneAssessment() throws Exception {
    // inbox does not catch this (different eventId): UNIQUE(loan_id) is the last line of defence
    UUID loan = UUID.randomUUID();
    send(loan, codec.serialize(TestEvents.loanSubmitted(loan)), false);
    send(loan, codec.serialize(TestEvents.loanSubmitted(loan)), false);
    drain();
    assertThat(assessments(loan)).isEqualTo(1);
    assertThat(scoringCompleted(loan)).isEqualTo(1);
  }

  @Test
  void replayReprocessesADeadLetteredRowExactlyOnce() throws Exception {
    UUID loan = UUID.randomUUID();
    EventEnvelope event = TestEvents.loanSubmitted(loan);
    String json = codec.serialize(event);
    jdbc.sql("INSERT INTO inbox_event(event_id, consumer, outcome) VALUES (:e, :c, 'DEAD_LETTERED')")
        .param("e", event.eventId().toString()).param("c", CONSUMER).update();

    send(loan, json, false); // plain redelivery of a dead-lettered event: no effect
    drain();
    assertThat(assessments(loan)).isZero();

    send(loan, json, true); // Admin replay: processed once
    await().atMost(Duration.ofSeconds(30)).until(() -> assessments(loan) == 1);
    assertThat(jdbc.sql("SELECT outcome FROM inbox_event WHERE event_id = :e AND consumer = :c")
        .param("e", event.eventId().toString()).param("c", CONSUMER).query(String.class).single())
        .isEqualTo("PROCESSED");

    send(loan, json, true); // replayed twice: the row is PROCESSED now, no second effect
    drain();
    assertThat(assessments(loan)).isEqualTo(1);
    assertThat(scoringCompleted(loan)).isEqualTo(1);
  }
}
