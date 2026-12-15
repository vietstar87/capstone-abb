package vn.abbank.lo.loan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import vn.abbank.lo.common.event.EventEnvelope;

/** One effect per redelivered event (BR-11), incl. x-replay of a DEAD_LETTERED inbox row. */
@Tag("BR-11")
class RedeliveryIT extends LoanITBase {

  @Test
  void redeliveredScoringResultMakesNoSecondTransition() {
    UUID id = submitOk(15_000_000L);
    awaitStatus(id, "SCORING");
    EventEnvelope e = scoringCompleted(id, "ELIGIBLE");
    publish("scoring-results", e);
    publish("scoring-results", e);
    publish("scoring-results", e);
    awaitStatus(id, "WAITING_APPROVAL");
    awaitScoringTopicDrained();
    assertThat(historyRows(id, "WAITING_APPROVAL")).isEqualTo(1);
    assertThat(rejections(id)).as("a duplicate is skipped, not rejected").isZero();
    assertThat(count("SELECT count(*) FROM inbox_event WHERE event_id = ?", e.eventId().toString())).isEqualTo(1);
  }

  @Test
  void redeliveredApprovalMakesNoSecondTransitionAndLateOppositeDecisionIsRecorded() {
    UUID id = submitOk(15_000_000L);
    publish("scoring-results", scoringCompleted(id, "MANUAL_REVIEW"));
    awaitStatus(id, "WAITING_APPROVAL");
    EventEnvelope approved = approval(id, true);
    publish("approval-decisions", approved);
    publish("approval-decisions", approved);
    awaitStatus(id, "APPROVED");
    // a different decision for an already decided loan loses explicitly
    publish("approval-decisions", approval(id, false));
    await().atMost(Duration.ofSeconds(20)).until(() -> rejections(id) == 1);
    awaitApprovalTopicDrained();
    assertThat(status(id)).isEqualTo("APPROVED");
    assertThat(historyRows(id, "APPROVED")).isEqualTo(1);
    assertThat(historyRows(id, "REJECTED")).isZero();
    assertThat(historyRows(id, "FAILED")).isZero();
    assertThat(rejections(id)).isEqualTo(1);
  }

  @Test
  void replayOfADeadLetteredRowIsAppliedExactlyOnce() {
    UUID id = submitOk(15_000_000L);
    awaitStatus(id, "SCORING");
    EventEnvelope e = scoringCompleted(id, "ELIGIBLE");
    jdbc.sql("INSERT INTO inbox_event(event_id, consumer, outcome) VALUES (:e, 'loan-scoring-results', 'DEAD_LETTERED')")
        .param("e", e.eventId().toString()).update();

    publish("scoring-results", e); // no replay header: the dead-lettered row blocks it
    awaitScoringTopicDrained();
    assertThat(status(id)).isEqualTo("SCORING");

    publish("scoring-results", e, "x-replay", "true");
    awaitStatus(id, "WAITING_APPROVAL");
    publish("scoring-results", e, "x-replay", "true"); // row is PROCESSED now: replay again is a duplicate
    awaitScoringTopicDrained();
    assertThat(historyRows(id, "WAITING_APPROVAL")).isEqualTo(1);
    assertThat(rejections(id)).isZero();
    assertThat(jdbc.sql("SELECT outcome FROM inbox_event WHERE event_id = :e AND consumer = 'loan-scoring-results'")
        .param("e", e.eventId().toString()).query(String.class).single()).isEqualTo("PROCESSED");
  }
}
