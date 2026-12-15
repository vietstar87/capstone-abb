package vn.abbank.lo.loan.messaging;

import java.util.UUID;
import org.springframework.stereotype.Component;
import vn.abbank.lo.common.outbox.OutboxPublishListener;
import vn.abbank.lo.loan.app.LoanTransitions;
import vn.abbank.lo.loan.domain.LoanStatus;

/** Runs in the relay transaction: a Kafka-acknowledged {@code LoanSubmitted} moves PENDING to SCORING. */
@Component
public class LoanSubmittedRelayHook implements OutboxPublishListener {

  private final LoanTransitions transitions;

  public LoanSubmittedRelayHook(LoanTransitions transitions) {
    this.transitions = transitions;
  }

  @Override
  public void afterPublished(OutboxRecord r) {
    if ("loan-applications".equals(r.topic()) && "LoanSubmitted".equals(r.eventType())) {
      // 0 rows is fine: the loan already moved on (e.g. cancelled, or ScoringCompleted raced the relay).
      transitions.apply(UUID.fromString(r.key()), LoanStatus.SCORING, "LOAN_SUBMITTED_PUBLISHED",
          UUID.fromString(r.eventId()));
    }
  }
}
