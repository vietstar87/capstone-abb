package vn.abbank.lo.scoring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.test.TestEvents;

/** BR-11: one credit assessment (and one ScoringCompleted) per LoanSubmitted, however often it is delivered. */
@Tag("BR-11")
class RedeliveryIT extends ScoringITBase {

  static final String CONSUMER = "scoring-service";

  private long scoringCompleted(UUID loan) {
    return jdbc.sql("SELECT count(*) FROM outbox_event WHERE message_key = :k AND event_type = 'ScoringCompleted'")
        .param("k", loan.toString()).query(Long.class).single();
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
