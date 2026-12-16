package vn.abbank.lo.scoring.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Service;
import vn.abbank.lo.common.event.EnvelopeCodec;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.outbox.OutboxWriter;
import vn.abbank.lo.scoring.repository.CreditAssessmentRepository;
import vn.abbank.lo.scoring.repository.ScoringFailureRepository;

/**
 * Scores a {@code LoanSubmitted}: assessment insert + outbox {@code ScoringCompleted} in the caller's transaction
 * (inbox dedup is done by the consumer). SIMULATED scoring (BR-17). Redelivery safety: inbox (BR-11) first, then
 * {@code UNIQUE(loan_id)} on the assessment.
 */
@Service
public class ScoringService {

  static final String TOPIC_OUT = "scoring-results";
  private static final Logger log = LoggerFactory.getLogger(ScoringService.class);

  private final CreditAssessmentRepository assessments;
  private final ScoringFailureRepository failures;
  private final OutboxWriter outbox;
  private final EnvelopeCodec codec;
  private final boolean simulatedFailures;

  public ScoringService(CreditAssessmentRepository assessments, ScoringFailureRepository failures, OutboxWriter outbox, EnvelopeCodec codec, Environment env) {
    this.assessments = assessments;
    this.failures = failures;
    this.outbox = outbox;
    this.codec = codec;
    this.simulatedFailures = env.acceptsProfiles(Profiles.of("sim"));
  }

  public void score(EventEnvelope envelope) {
    JsonNode p = envelope.payload();
    UUID loanId = UUID.fromString(p.get("loanId").asText());
    boolean failed = failures.existsById(loanId);
    if (failed) {
      log.info("loan {} already has a scoring_failure, not scoring again", loanId);
      return;
    }
    long amount = p.get("amount").asLong();
    int termMonths = p.get("termMonths").asInt();
    long income = p.get("declaredMonthlyIncome").asLong();
    if (simulatedFailures && amount % 1000 == 999) {
      // SIMULATED forced permanent failure (profile sim): exhausts retries, the dead-letter hook then
      // records scoring_failure and emits ScoringFailed.
      throw new IllegalStateException("SIMULATED scoring failure (amount % 1000 == 999)");
    }
    UUID customerId = UUID.fromString(p.get("customerId").asText());
    ScoringRules.Result r = ScoringRules.score(amount, termMonths, income);

    ObjectNode snapshot = codec.mapper().createObjectNode();
    snapshot.put("amount", amount).put("termMonths", termMonths).put("declaredMonthlyIncome", income)
        .put("simulated", true);
    Instant assessedAt = Instant.now();
    boolean inserted = assessments.insertIfAbsent(UUID.randomUUID(), loanId, customerId, r.score(),
        r.band().name(), r.rulesetVersion(), snapshot.toString(), assessedAt) == 1;
    if (!inserted) {
      log.info("assessment for loan {} exists, not emitting a second ScoringCompleted", loanId);
      return;
    }
    ObjectNode out = codec.mapper().createObjectNode();
    out.put("loanId", loanId.toString()).put("customerId", customerId.toString())
        .put("score", r.score()).put("band", r.band().name()).put("rulesetVersion", r.rulesetVersion())
        .put("assessedAt", assessedAt.toString()).put("amount", amount).put("termMonths", termMonths)
        .put("purpose", p.get("purpose").asText()).put("declaredMonthlyIncome", income);
    log.info("assessment stored loanId={} band={} rulesetVersion={}", loanId, r.band(), r.rulesetVersion());
    outbox.write(TOPIC_OUT, new EventEnvelope(UUID.randomUUID(), "ScoringCompleted", 1, assessedAt,
        envelope.traceId(), envelope.correlationId(), loanId, "scoring-service", out));
  }
}
