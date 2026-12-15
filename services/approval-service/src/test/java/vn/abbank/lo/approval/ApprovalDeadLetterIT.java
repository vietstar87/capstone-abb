package vn.abbank.lo.approval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import vn.abbank.lo.approval.messaging.ApprovalDeadLetterHook;
import vn.abbank.lo.common.event.EventEnvelope;

/** T100: the dead-letter hook writes ENQUEUE_FAILED once and never touches a queued or decided loan. */
@Tag("BR-14")
class ApprovalDeadLetterIT extends ApprovalITSupport {

  @Autowired ApprovalDeadLetterHook hook;

  private ConsumerRecord<String, String> record(EventEnvelope e) {
    return new ConsumerRecord<>("scoring-results", 0, 0L, e.aggregateId().toString(), codec.serialize(e));
  }

  private long failedEvents(UUID loanId) {
    return count("SELECT count(*) FROM outbox_event WHERE message_key = ? AND event_type = 'ApprovalEnqueueFailed'",
        loanId.toString());
  }

  @Test
  void deadLetteredScoringCompletedBecomesEnqueueFailedAndCannotBeDecided() {
    UUID loanId = UUID.randomUUID();
    EventEnvelope e = scoringCompleted(loanId, UUID.randomUUID(), 650, "MANUAL_REVIEW");
    ((ObjectNode) e.payload()).put("purpose", "x".repeat(600)); // insert into the queue fails on every attempt
    send(e);
    await().atMost(Duration.ofSeconds(60)).until(() -> "ENQUEUE_FAILED".equals(entryState(loanId)));
    assertThat(failedEvents(loanId)).isEqualTo(1);
    LOAN.set(loanId, "WAITING_APPROVAL");
    assertThat(get("/api/v1/approvals/queue", officer1()).body().toString()).doesNotContain(loanId.toString());
    Resp r = decide(officer1(), loanId, approve());
    assertThat(r.status()).isEqualTo(409);
    assertThat(r.code()).isEqualTo("LOAN_NOT_DECIDABLE");
    assertThat(entryState(loanId)).isEqualTo("ENQUEUE_FAILED");
  }

  @Test
  void hookRunTwiceLeavesOneRowAndOneEvent() {
    UUID loanId = UUID.randomUUID();
    EventEnvelope e = scoringCompleted(loanId, UUID.randomUUID(), 700, "ELIGIBLE");
    hook.onDeadLetter(record(e), Optional.of(e), new IllegalStateException("boom"));
    hook.onDeadLetter(record(e), Optional.of(e), new IllegalStateException("boom"));
    assertThat(entryState(loanId)).isEqualTo("ENQUEUE_FAILED");
    assertThat(count("SELECT count(*) FROM approval_queue_entry WHERE loan_id = ?", loanId)).isEqualTo(1);
    assertThat(failedEvents(loanId)).isEqualTo(1);
  }

  @Test
  void aQueuedLoanNeverBecomesEnqueueFailed() {
    UUID loanId = queued(UUID.randomUUID(), "ELIGIBLE", "WAITING_APPROVAL");
    EventEnvelope other = scoringCompleted(loanId, UUID.randomUUID(), 700, "ELIGIBLE");
    hook.onDeadLetter(record(other), Optional.of(other), new IllegalStateException("boom"));
    assertThat(entryState(loanId)).isEqualTo("QUEUED");
    assertThat(failedEvents(loanId)).isZero();
  }

  @Test
  void aDecidedLoanNeverBecomesEnqueueFailed() {
    UUID loanId = queued(UUID.randomUUID(), "ELIGIBLE", "WAITING_APPROVAL");
    assertThat(decide(officer1(), loanId, approve()).status()).isEqualTo(200);
    EventEnvelope other = scoringCompleted(loanId, UUID.randomUUID(), 700, "ELIGIBLE");
    hook.onDeadLetter(record(other), Optional.of(other), new IllegalStateException("boom"));
    assertThat(entryState(loanId)).isEqualTo("DECIDED");
    assertThat(failedEvents(loanId)).isZero();
  }

  @Test
  void otherTopicsAreIgnored() {
    UUID loanId = UUID.randomUUID();
    EventEnvelope e = scoringCompleted(loanId, UUID.randomUUID(), 700, "ELIGIBLE");
    hook.onDeadLetter(new ConsumerRecord<>("something-else", 0, 0L, loanId.toString(), codec.serialize(e)),
        Optional.of(e), new IllegalStateException("boom"));
    assertThat(entryState(loanId)).isNull();
    assertThat(failedEvents(loanId)).isZero();
  }
}
