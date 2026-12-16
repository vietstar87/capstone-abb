package vn.abbank.lo.loan.consumer;

import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import vn.abbank.lo.common.outbox.OutboxPublishListener;
import vn.abbank.lo.loan.service.LoanTransitions;
import vn.abbank.lo.loan.model.LoanStatus;

/** Runs in the relay transaction: a Kafka-acknowledged {@code LoanSubmitted} moves PENDING to SCORING. */
@Component
public class LoanSubmittedRelayHook implements OutboxPublishListener {

  private static final com.fasterxml.jackson.databind.ObjectMapper JSON = new com.fasterxml.jackson.databind.ObjectMapper();

  private final LoanTransitions transitions;

  public LoanSubmittedRelayHook(LoanTransitions transitions) {
    this.transitions = transitions;
  }

  @Override
  public void afterPublished(OutboxRecord r) {
    if ("loan-applications".equals(r.topic()) && "LoanSubmitted".equals(r.eventType())) {
      // The relay hook runs outside the relay's trace scope: restore the envelope's traceId for the log line.
      String previous = MDC.get("traceId");
      try {
        String trace = JSON.readTree(r.payload()).path("traceId").asText(null);
        if (trace != null) {
          MDC.put("traceId", trace);
        }
      } catch (Exception ignored) {
        // no trace id available: log without one
      }
      try {
        // 0 rows is fine: the loan already moved on (e.g. cancelled, or ScoringCompleted raced the relay).
        transitions.apply(UUID.fromString(r.key()), LoanStatus.SCORING, "LOAN_SUBMITTED_PUBLISHED",
            UUID.fromString(r.eventId()));
      } finally {
        if (previous == null) {
          MDC.remove("traceId");
        } else {
          MDC.put("traceId", previous);
        }
      }
    }
  }
}
