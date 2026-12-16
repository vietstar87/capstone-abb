package vn.abbank.lo.loan.consumer;

import vn.abbank.lo.loan.model.Loan;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.stereotype.Component;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.kafka.DeadLetterHook;
import vn.abbank.lo.loan.service.FailLoanService;

/**
 * Runs inside the atomic recoverer transaction. An exhausted ScoringCompleted/ScoringFailed/ApprovalEnqueueFailed
 * means Loan cannot make progress on that loan: it goes to FAILED (cause LOAN_PROCESSING_FAILED) with LoanFailed,
 * provided the conditional update still wins. Decision and disbursement events are only dead-lettered, never FAILED
 * (a decision is final; disbursement is a timeline note).
 */
@Component
public class LoanDeadLetterHook implements DeadLetterHook {

  static final Set<String> FAILING_TYPES = Set.of("ScoringCompleted", "ScoringFailed", "ApprovalEnqueueFailed");

  private final FailLoanService fail;

  public LoanDeadLetterHook(FailLoanService fail) {
    this.fail = fail;
  }

  @Override
  public void onDeadLetter(ConsumerRecord<String, String> record, Optional<EventEnvelope> envelope, Throwable error) {
    if (envelope.isEmpty() || !FAILING_TYPES.contains(envelope.get().eventType())) {
      return;
    }
    UUID loanId = envelope.get().aggregateId();
    fail.fail(loanId, FailLoanService.LOAN_PROCESSING_FAILED, envelope.get().eventId(),
        envelope.get().eventType(), envelope.get().traceId());
  }
}
