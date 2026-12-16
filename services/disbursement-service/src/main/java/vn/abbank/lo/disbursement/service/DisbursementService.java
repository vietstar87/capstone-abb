package vn.abbank.lo.disbursement.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.abbank.lo.common.event.EnvelopeCodec;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.outbox.OutboxWriter;
import vn.abbank.lo.disbursement.repository.DisbursementRepository;

/**
 * SIMULATED disbursement: no bank rail is called. Runs inside the consumer transaction together with the inbox row.
 * Under Spring profile {@code sim} an amount with {@code amount % 1000 == 666} deterministically fails (BR-15/16
 * demo); without the profile every approved loan succeeds.
 */
@Service
public class DisbursementService {

  private static final Logger log = LoggerFactory.getLogger(DisbursementService.class);

  private final DisbursementRepository disbursements;
  private final OutboxWriter outbox;
  private final EnvelopeCodec codec;
  private final CompensationService compensation;
  private final boolean simulatedFailures;

  public DisbursementService(
      DisbursementRepository disbursements, OutboxWriter outbox, EnvelopeCodec codec, CompensationService compensation, Environment env) {
    this.disbursements = disbursements;
    this.outbox = outbox;
    this.codec = codec;
    this.compensation = compensation;
    this.simulatedFailures = env.acceptsProfiles(Profiles.of("sim"));
  }

  @Transactional
  public void disburse(EventEnvelope event) {
    JsonNode p = event.payload();
    UUID loanId = UUID.fromString(p.get("loanId").asText());
    UUID customerId = UUID.fromString(p.get("customerId").asText());
    long amount = p.get("amount").asLong();
    int started = disbursements.startIfAbsent(UUID.randomUUID(), loanId, customerId, amount);
    if (started == 0) {
      log.info("loan {} already has a disbursement, ApprovalApproved {} has no effect", loanId, event.eventId());
      return;
    }
    if (simulatedFailures && amount % 1000 == 666) {
      compensation.compensate(loanId, customerId, amount,
          "SIMULATED disbursement failure (amount % 1000 == 666)", event.traceId());
      return;
    }
    disbursements.markSucceeded(loanId);
    ObjectNode out = codec.mapper().createObjectNode();
    out.put("loanId", loanId.toString()).put("customerId", customerId.toString()).put("amount", amount)
        .put("disbursedAt", Instant.now().toString()).put("simulated", true);
    outbox.write(CompensationService.TOPIC,
        EventEnvelope.of("DisbursementSucceeded", loanId, CompensationService.PRODUCER, event.traceId(), out));
    log.info("disbursement succeeded (SIMULATED) loanId={}", loanId);
  }
}
