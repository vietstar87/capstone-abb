package vn.abbank.lo.loan.service;

import vn.abbank.lo.loan.model.Loan;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.abbank.lo.common.event.EnvelopeCodec;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.outbox.OutboxWriter;
import vn.abbank.lo.loan.model.LoanStatus;

/**
 * Loan is the sole authority of {@code FAILED} (D-2, research B3). ScoringFailed, ApprovalEnqueueFailed and an
 * exhausted Loan consumer are only signals: the conditional update to FAILED (from PENDING/SCORING/WAITING_APPROVAL,
 * never after a decision or a cancel) decides. Only the winner emits {@code LoanFailed}; a loser is recorded in
 * {@code loan_event_rejection}. Runs in the caller's transaction (consumer or atomic dead-letter recoverer).
 */
@Service
public class FailLoanService {

  public static final String SCORING_FAILED = "SCORING_FAILED";
  public static final String APPROVAL_ENQUEUE_FAILED = "APPROVAL_ENQUEUE_FAILED";
  public static final String LOAN_PROCESSING_FAILED = "LOAN_PROCESSING_FAILED";

  private final LoanTransitions transitions;
  private final JdbcClient jdbc;
  private final OutboxWriter outbox;
  private final EnvelopeCodec codec;

  public FailLoanService(LoanTransitions transitions, JdbcClient jdbc, OutboxWriter outbox, EnvelopeCodec codec) {
    this.transitions = transitions;
    this.jdbc = jdbc;
    this.outbox = outbox;
    this.codec = codec;
  }

  /** @return true when this call won and emitted LoanFailed. */
  @Transactional(propagation = Propagation.MANDATORY)
  public boolean fail(UUID loanId, String cause, UUID signalEventId, String signalEventType, String traceId) {
    UUID customerId = jdbc.sql("SELECT customer_id FROM loan WHERE id = :id").param("id", loanId)
        .query(UUID.class).optional().orElse(null);
    if (customerId == null) {
      transitions.reject(loanId, signalEventId, signalEventType, "LOAN_NOT_FOUND");
      return false;
    }
    var previous = transitions.move(loanId, LoanStatus.FAILED, cause, signalEventId);
    if (previous.isEmpty()) {
      String current = transitions.currentStatus(loanId).map(Enum::name).orElse("?");
      transitions.reject(loanId, signalEventId, signalEventType,
          "Hồ sơ đang ở trạng thái " + current + ", tín hiệu thất bại " + cause + " bị từ chối (Loan là nguồn duy nhất của FAILED)");
      return false;
    }
    ObjectNode p = codec.mapper().createObjectNode();
    p.put("loanId", loanId.toString());
    p.put("customerId", customerId.toString());
    p.put("cause", cause);
    p.put("previousStatus", previous.get().name());
    p.put("failedAt", Instant.now().toString());
    String trace = traceId != null && !traceId.isBlank() ? traceId : MDC.get("traceId");
    outbox.write("loan-applications", EventEnvelope.of("LoanFailed", loanId, "loan-service",
        trace != null ? trace : UUID.randomUUID().toString().replace("-", ""), p));
    return true;
  }
}
