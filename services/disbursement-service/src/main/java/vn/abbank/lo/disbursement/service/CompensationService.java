package vn.abbank.lo.disbursement.service;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.abbank.lo.common.event.EnvelopeCodec;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.outbox.OutboxWriter;
import vn.abbank.lo.disbursement.repository.DisbursementCompensationRepository;
import vn.abbank.lo.disbursement.repository.DisbursementRepository;

/**
 * SIMULATED compensation (BR-16). One transaction moves {@code PROCESSING -> FAILED -> COMPENSATED}, writes the
 * compensation row and both outbox events, so no {@code FAILED} row ever stays visible. Idempotent: only the call
 * that wins {@code PROCESSING -> FAILED} (and the {@code ON CONFLICT DO NOTHING} insert) emits anything.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class CompensationService {

  public static final String TOPIC = "disbursements";
  static final String PRODUCER = "disbursement-service";

  private final DisbursementRepository disbursements;
  private final DisbursementCompensationRepository compensations;
  private final OutboxWriter outbox;
  private final EnvelopeCodec codec;

  /**
   * Ensures a disbursement row, fails and compensates it.
   *
   * @return true when this call produced the compensation; false when the disbursement was already finished
   *     (SUCCEEDED, COMPENSATED) so nothing changed
   */
  @Transactional
  public boolean compensate(UUID loanId, UUID customerId, long amount, String reason, String traceId) {
    disbursements.startIfAbsent(UUID.randomUUID(), loanId, customerId, amount);
    String shortReason = reason.length() > 500 ? reason.substring(0, 500) : reason;
    if (disbursements.markFailedIfProcessing(loanId, shortReason) == 0) {
      return false;
    }
    int inserted = compensations.insertIfAbsent(loanId, shortReason);
    disbursements.markCompensated(loanId);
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
