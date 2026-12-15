package vn.abbank.lo.approval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import vn.abbank.lo.common.event.EventEnvelope;

@Tag("BR-11")
class RedeliveryIT extends ApprovalITSupport {

  private boolean inboxHas(EventEnvelope e) {
    return count("SELECT count(*) FROM inbox_event WHERE event_id = ?", e.eventId().toString()) == 1;
  }

  private long queueRows(UUID loanId) {
    return count("SELECT count(*) FROM approval_queue_entry WHERE loan_id = ?", loanId);
  }

  private long queuedEvents(UUID loanId) {
    return count("SELECT count(*) FROM outbox_event WHERE message_key = ? AND event_type = 'ApprovalQueued'",
        loanId.toString());
  }

  @Test
  void redeliveredScoringCompletedCreatesOneQueueEntryAndOneEvent() {
    UUID loanId = UUID.randomUUID();
    EventEnvelope original = scoringCompleted(loanId, UUID.randomUUID(), 700, "ELIGIBLE");
    send(original);
    await().atMost(Duration.ofSeconds(30)).until(() -> inboxHas(original));

    send(original); // same eventId: a redelivery
    // Same key, so same partition: once the marker (a new eventId for the same loan) is consumed the
    // redelivery before it has been consumed as well.
    EventEnvelope marker = scoringCompleted(loanId, UUID.randomUUID(), 700, "ELIGIBLE");
    send(marker);
    await().atMost(Duration.ofSeconds(30)).until(() -> inboxHas(marker));

    assertThat(queueRows(loanId)).isEqualTo(1);
    assertThat(queuedEvents(loanId)).as("a second ScoringCompleted never announces a second ApprovalQueued").isEqualTo(1);
    assertThat(count("SELECT count(*) FROM inbox_event WHERE event_id = ?", original.eventId().toString())).isEqualTo(1);
  }

  /** Single-partition topic: once this later event of another loan is consumed, everything sent before it was. */
  private void barrier() {
    EventEnvelope b = scoringCompleted(UUID.randomUUID(), UUID.randomUUID(), 600, "ELIGIBLE");
    send(b);
    await().atMost(Duration.ofSeconds(30)).until(() -> inboxHas(b));
  }

  private String inboxOutcome(EventEnvelope e) {
    return jdbc.sql("SELECT outcome FROM inbox_event WHERE event_id = :e AND consumer = 'approval-service'")
        .param("e", e.eventId().toString()).query(String.class).single();
  }

  @Test
  void deadLetteredInboxRowIsSkippedUnlessReplayedAndThenProcessedOnce() {
    UUID loanId = UUID.randomUUID();
    EventEnvelope e = scoringCompleted(loanId, UUID.randomUUID(), 650, "MANUAL_REVIEW");
    jdbc.sql("INSERT INTO inbox_event(event_id, consumer, outcome) VALUES (:e, 'approval-service', 'DEAD_LETTERED')")
        .param("e", e.eventId().toString()).update();

    send(e); // plain redelivery: the dead-lettered row blocks it
    barrier();
    assertThat(queueRows(loanId)).isZero();
    assertThat(inboxOutcome(e)).isEqualTo("DEAD_LETTERED");

    send(e, "x-replay", "true"); // Admin replay
    await().atMost(Duration.ofSeconds(30)).until(() -> queueRows(loanId) == 1);
    assertThat(inboxOutcome(e)).isEqualTo("PROCESSED");

    send(e, "x-replay", "true"); // replaying again has no further effect
    send(e);
    barrier();
    assertThat(queueRows(loanId)).isEqualTo(1);
    assertThat(queuedEvents(loanId)).isEqualTo(1);
  }

  @Test
  void eventThatCannotBeQueuedIsDeadLetteredAndLoanIsToldWithEnqueueFailed() {
    UUID loanId = UUID.randomUUID();
    EventEnvelope e = scoringCompleted(loanId, UUID.randomUUID(), 650, "MANUAL_REVIEW");
    // schema-valid but longer than approval_queue_entry.purpose: the insert fails on every attempt
    ((com.fasterxml.jackson.databind.node.ObjectNode) e.payload()).put("purpose", "x".repeat(600));
    send(e);

    await().atMost(Duration.ofSeconds(60)).until(() -> inboxHas(e));
    assertThat(inboxOutcome(e)).isEqualTo("DEAD_LETTERED");
    assertThat(entryState(loanId)).isEqualTo("ENQUEUE_FAILED");
    assertThat(count("SELECT count(*) FROM outbox_event WHERE message_key = ? AND event_type = 'ApprovalEnqueueFailed' "
        + "AND topic = 'approval-decisions'", loanId.toString())).isEqualTo(1);
    assertThat(count("SELECT count(*) FROM outbox_event WHERE message_key = ? AND topic = 'scoring-results.DLT'",
        loanId.toString())).isEqualTo(1);
    assertThat(count("SELECT count(*) FROM outbox_event WHERE message_key = ? AND event_type = 'ApprovalQueued'",
        loanId.toString())).isZero();
  }
}
