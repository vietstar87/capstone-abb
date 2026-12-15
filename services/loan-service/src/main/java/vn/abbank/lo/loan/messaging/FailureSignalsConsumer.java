package vn.abbank.lo.loan.messaging;

import org.springframework.stereotype.Component;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.loan.app.FailLoanService;

/**
 * Handler for the two failure signals Loan accepts: {@code ScoringFailed} (scoring-results) and
 * {@code ApprovalEnqueueFailed} (approval-decisions). Not a listener of its own: a Kafka partition goes to one
 * member of the consumer group, so each topic has exactly one listener ({@link ScoringResultsConsumer},
 * {@link ApprovalDecisionsConsumer}) and they delegate here, inside the inbox transaction.
 */
@Component
public class FailureSignalsConsumer {

  private final FailLoanService fail;

  public FailureSignalsConsumer(FailLoanService fail) {
    this.fail = fail;
  }

  public void onScoringFailed(EventEnvelope e) {
    fail.fail(e.aggregateId(), FailLoanService.SCORING_FAILED, e.eventId(), e.eventType(), e.traceId());
  }

  public void onApprovalEnqueueFailed(EventEnvelope e) {
    fail.fail(e.aggregateId(), FailLoanService.APPROVAL_ENQUEUE_FAILED, e.eventId(), e.eventType(), e.traceId());
  }
}
