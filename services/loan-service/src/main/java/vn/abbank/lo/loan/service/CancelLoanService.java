package vn.abbank.lo.loan.service;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.abbank.lo.common.error.ApiException;
import vn.abbank.lo.common.event.EnvelopeCodec;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.outbox.OutboxWriter;
import vn.abbank.lo.loan.dto.LoanView;
import vn.abbank.lo.loan.model.LoanStatus;

/**
 * Customer cancel (BR-12/BR-13): conditional update to CANCELLED from PENDING/SCORING only (the from-set comes from
 * {@code loan_transition_rule}); history, outbox {@code LoanCancelled} and cache eviction in the same step. The loser of
 * a race with ScoringCompleted gets an explicit 409 here, or a {@code loan_event_rejection} row on the event side.
 */
@Service
public class CancelLoanService {

  private final TransactionTemplate tx;
  private final JdbcClient jdbc;
  private final LoanTransitions transitions;
  private final OutboxWriter outbox;
  private final EnvelopeCodec codec;
  private final LoanQueryService queries;

  public CancelLoanService(PlatformTransactionManager txm, JdbcClient jdbc, LoanTransitions transitions,
                           OutboxWriter outbox, EnvelopeCodec codec, LoanQueryService queries) {
    this.tx = new TransactionTemplate(txm);
    this.jdbc = jdbc;
    this.transitions = transitions;
    this.outbox = outbox;
    this.codec = codec;
    this.queries = queries;
  }

  public LoanView cancel(UUID customerId, UUID loanId) {
    UUID owner = jdbc.sql("SELECT customer_id FROM loan WHERE id = :id").param("id", loanId)
        .query(UUID.class).optional().orElse(null);
    if (owner == null || !owner.equals(customerId)) {
      throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy hồ sơ"); // never leak existence (BR-08)
    }
    boolean won = Boolean.TRUE.equals(tx.execute(s -> {
      var previous = transitions.move(loanId, LoanStatus.CANCELLED, "CUSTOMER_CANCELLED", null);
      if (previous.isEmpty()) {
        return false;
      }
      ObjectNode p = codec.mapper().createObjectNode();
      p.put("loanId", loanId.toString());
      p.put("customerId", customerId.toString());
      p.put("cancelledAt", Instant.now().toString());
      p.put("previousStatus", previous.get().name());
      String t = MDC.get("traceId");
      outbox.write("loan-applications", EventEnvelope.of("LoanCancelled", loanId, "loan-service",
          t == null || t.isBlank() ? UUID.randomUUID().toString().replace("-", "") : t, p));
      return true;
    }));
    if (!won) {
      throw new ApiException(HttpStatus.CONFLICT, "LOAN_NOT_CANCELLABLE",
          "Hồ sơ không thể huỷ ở trạng thái hiện tại");
    }
    return queries.load(loanId);
  }
}
