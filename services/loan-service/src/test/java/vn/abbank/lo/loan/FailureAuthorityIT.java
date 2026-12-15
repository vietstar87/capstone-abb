package vn.abbank.lo.loan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.kafka.AtomicDeadLetterRecoverer;

/** Loan is the sole authority of FAILED; signals only count when the conditional update wins (BR-13, BR-14). */
@Tag("BR-14")
@Tag("BR-13")
@Tag("T-02")
class FailureAuthorityIT extends LoanITBase {

  @Autowired AtomicDeadLetterRecoverer recoverer;

  @Test
  void cancelWinsThenScoringFailedMakesNoLoanFailed() {
    UUID id = submitOk(15_000_000L);
    assertThat(cancel(id).status()).isEqualTo(200);
    publish("scoring-results", failureSignal("ScoringFailed", id));
    await().atMost(Duration.ofSeconds(20)).until(() -> rejections(id) == 1);
    awaitScoringTopicDrained();
    assertThat(status(id)).isEqualTo("CANCELLED");
    assertThat(outboxEvents(id, "LoanFailed")).isZero();
    assertThat(historyRows(id, "FAILED")).isZero();
  }

  @Test
  void scoringFailedFirstThenCancelIsRefusedExplicitly() {
    UUID id = submitOk(15_000_000L);
    awaitStatus(id, "SCORING");
    publish("scoring-results", failureSignal("ScoringFailed", id));
    awaitStatus(id, "FAILED");
    Resp r = cancel(id);
    assertThat(r.status()).isEqualTo(409);
    assertThat(r.json().get("code").asText()).isEqualTo("LOAN_NOT_CANCELLABLE");
    assertThat(outboxEvents(id, "LoanCancelled")).isZero();
    assertThat(outboxEvents(id, "LoanFailed")).isEqualTo(1);
    var payload = jdbc.sql("SELECT payload FROM outbox_event WHERE message_key = :k AND event_type = 'LoanFailed'")
        .param("k", id.toString()).query(String.class).single();
    assertThat(codec.parse(payload).payload().get("cause").asText()).isEqualTo("SCORING_FAILED");
    assertThat(codec.parse(payload).payload().get("previousStatus").asText()).isEqualTo("SCORING");
  }

  @Test
  void decisionRecordedThenEnqueueFailedIsIgnored() {
    UUID id = submitOk(15_000_000L);
    publish("scoring-results", scoringCompleted(id, "MANUAL_REVIEW"));
    awaitStatus(id, "WAITING_APPROVAL");
    publish("approval-decisions", approval(id, true));
    awaitStatus(id, "APPROVED");
    publish("approval-decisions", failureSignal("ApprovalEnqueueFailed", id));
    await().atMost(Duration.ofSeconds(20)).until(() -> rejections(id) == 1);
    assertThat(status(id)).isEqualTo("APPROVED");
    assertThat(outboxEvents(id, "LoanFailed")).isZero();
    assertThat(historyRows(id, "FAILED")).isZero();
  }

  @Test
  void enqueueFailedFailsAWaitingLoanAndExactlyOneLoanFailedIsEmitted() {
    UUID id = submitOk(15_000_000L);
    publish("scoring-results", scoringCompleted(id, "ELIGIBLE"));
    awaitStatus(id, "WAITING_APPROVAL");
    publish("approval-decisions", failureSignal("ApprovalEnqueueFailed", id));
    awaitStatus(id, "FAILED");
    // more signals for the same loan, distinct events: all lose, none emits a second LoanFailed
    publish("approval-decisions", failureSignal("ApprovalEnqueueFailed", id));
    publish("scoring-results", failureSignal("ScoringFailed", id));
    awaitApprovalTopicDrained();
    awaitScoringTopicDrained();
    assertThat(rejections(id)).isEqualTo(2);
    assertThat(outboxEvents(id, "LoanFailed")).isEqualTo(1);
    assertThat(historyRows(id, "FAILED")).isEqualTo(1);
    var payload = jdbc.sql("SELECT payload FROM outbox_event WHERE message_key = :k AND event_type = 'LoanFailed'")
        .param("k", id.toString()).query(String.class).single();
    assertThat(codec.parse(payload).payload().get("cause").asText()).isEqualTo("APPROVAL_ENQUEUE_FAILED");
    assertThat(getLoan(id).json().get("status").asText()).isEqualTo("FAILED");
  }

  @Test
  void exhaustedFailureCapableEventsFailTheLoanThroughTheAtomicRecoverer() {
    for (String type : new String[] {"ScoringCompleted", "ScoringFailed", "ApprovalEnqueueFailed"}) {
      UUID id = submitOk(15_000_000L);
      awaitStatus(id, "SCORING");
      EventEnvelope e = type.equals("ScoringCompleted") ? scoringCompleted(id, "ELIGIBLE") : failureSignal(type, id);
      String topic = type.startsWith("Approval") ? "approval-decisions" : "scoring-results";
      recoverer.accept(new ConsumerRecord<>(topic, 0, 0L, id.toString(), codec.serialize(e)),
          new IllegalStateException("retries exhausted"));
      assertThat(status(id)).as(type).isEqualTo("FAILED");
      assertThat(outboxEvents(id, "LoanFailed")).as(type).isEqualTo(1);
      assertThat(jdbc.sql("SELECT cause FROM loan_status_history WHERE loan_id = :i AND to_status = 'FAILED'")
          .param("i", id).query(String.class).single()).isEqualTo("LOAN_PROCESSING_FAILED");
      assertThat(count("SELECT count(*) FROM outbox_event WHERE topic = ? AND message_key = ?", topic + ".DLT",
          id.toString())).isEqualTo(1);
      assertThat(count("SELECT count(*) FROM inbox_event WHERE event_id = ? AND consumer = 'loan-service' "
          + "AND outcome = 'DEAD_LETTERED'", e.eventId().toString())).isEqualTo(1);
      // the same exhausted record again changes nothing
      recoverer.accept(new ConsumerRecord<>(topic, 0, 0L, id.toString(), codec.serialize(e)),
          new IllegalStateException("retries exhausted"));
      assertThat(outboxEvents(id, "LoanFailed")).isEqualTo(1);
      var payload = jdbc.sql("SELECT payload FROM outbox_event WHERE message_key = :k AND event_type = 'LoanFailed'")
          .param("k", id.toString()).query(String.class).single();
      assertThat(codec.parse(payload).payload().get("cause").asText()).isEqualTo("LOAN_PROCESSING_FAILED");
      detachFromCustomer(id);
    }
  }

  @Test
  void exhaustedDecisionAndDisbursementEventsAreOnlyDeadLettered() {
    UUID id = submitOk(15_000_000L);
    publish("scoring-results", scoringCompleted(id, "ELIGIBLE"));
    awaitStatus(id, "WAITING_APPROVAL");
    EventEnvelope decision = approval(id, false);
    recoverer.accept(new ConsumerRecord<>("approval-decisions", 0, 1L, id.toString(), codec.serialize(decision)),
        new IllegalStateException("retries exhausted"));
    EventEnvelope paid = disbursement("DisbursementSucceeded", id);
    recoverer.accept(new ConsumerRecord<>("disbursements", 0, 1L, id.toString(), codec.serialize(paid)),
        new IllegalStateException("retries exhausted"));
    assertThat(status(id)).isEqualTo("WAITING_APPROVAL");
    assertThat(outboxEvents(id, "LoanFailed")).isZero();
    assertThat(count("SELECT count(*) FROM outbox_event WHERE topic IN ('approval-decisions.DLT','disbursements.DLT') "
        + "AND message_key = ?", id.toString())).isEqualTo(2);
  }
}
