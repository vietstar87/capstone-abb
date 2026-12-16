package vn.abbank.lo.disbursement.service;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.abbank.lo.common.event.EnvelopeCodec;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.outbox.OutboxWriter;

/**
 * SIMULATED compensation (BR-16). One transaction moves {@code PROCESSING -> FAILED -> COMPENSATED}, writes the
 * compensation row and both outbox events, so no {@code FAILED} row ever stays visible. Idempotent: only the call
 * that wins {@code PROCESSING -> FAILED} (and the {@code ON CONFLICT DO NOTHING} insert) emits anything.
 */
@Service
public class CompensationService {

  private static final Logger log = LoggerFactory.getLogger(CompensationService.class);

  public static final String TOPIC = "disbursements";
  static final String PRODUCER = "disbursement-service";

  private final JdbcClient jdbc;
  private final OutboxWriter outbox;
  private final EnvelopeCodec codec;

  public CompensationService(JdbcClient jdbc, OutboxWriter outbox, EnvelopeCodec codec) {
    this.jdbc = jdbc;
    this.outbox = outbox;
    this.codec = codec;
  }

  /**
   * Ensures a disbursement row, fails and compensates it.
   *
   * @return true when this call produced the compensation; false when the disbursement was already finished
   *     (SUCCEEDED, COMPENSATED) so nothing changed
   */
  @Transactional
  public boolean compensate(UUID loanId, UUID customerId, long amount, String reason, String traceId) {
    jdbc.sql("INSERT INTO disbursement(id, loan_id, customer_id, amount, status) VALUES (:id, :l, :c, :a, 'PROCESSING') "
            + "ON CONFLICT (loan_id) DO NOTHING")
        .param("id", UUID.randomUUID()).param("l", loanId).param("c", customerId).param("a", amount).update();
    String shortReason = reason.length() > 500 ? reason.substring(0, 500) : reason;
    int failed = jdbc.sql("UPDATE disbursement SET status = 'FAILED', failure_reason = :r, updated_at = now() "
            + "WHERE loan_id = :l AND status = 'PROCESSING'")
        .param("r", shortReason).param("l", loanId).update();
    if (failed == 0) {
      return false;
    }
    int inserted = jdbc.sql("INSERT INTO disbursement_compensation(loan_id, reason) VALUES (:l, :r) "
            + "ON CONFLICT (loan_id) DO NOTHING")
        .param("l", loanId).param("r", shortReason).update();
    jdbc.sql("UPDATE disbursement SET status = 'COMPENSATED', updated_at = now() WHERE loan_id = :l")
        .param("l", loanId).update();
    if (inserted == 1) {
      Instant now = Instant.now();
      ObjectNode f = codec.mapper().createObjectNode();
      f.put("loanId", loanId.toString()).put("customerId", customerId.toString()).put("amount", amount)
          .put("reason", shortReason).put("failedAt", now.toString()).put("simulated", true);
      outbox.write(TOPIC, EventEnvelope.of("DisbursementFailed", loanId, PRODUCER, traceId, f));
      ObjectNode c = codec.mapper().createObjectNode();
      c.put("loanId", loanId.toString()).put("customerId", customerId.toString())
          .put("compensatedAt", now.toString()).put("simulated", true);
      outbox.write(TOPIC, EventEnvelope.of("DisbursementCompensated", loanId, PRODUCER, traceId, c));
      log.info("disbursement failed and compensated (SIMULATED) loanId={}", loanId);
    }
    return inserted == 1;
  }
}
