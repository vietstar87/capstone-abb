package vn.abbank.lo.scoring.service;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import vn.abbank.lo.common.event.EnvelopeCodec;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.outbox.OutboxWriter;
import vn.abbank.lo.scoring.repository.CreditAssessmentRepository;
import vn.abbank.lo.scoring.repository.ScoringFailureRepository;

/**
 * Called by the dead-letter hook inside the atomic recoverer transaction (research B3b): a {@code LoanSubmitted} that exhausted its retries
 * becomes {@code scoring_failure} (ON CONFLICT DO NOTHING, data-model.md {@code scoring_failure.loan_id}) plus outbox
 * {@code ScoringFailed}, emitted at most once. A loan that already has an assessment is never marked failed.
 */
@Service
public class ScoringFailureService {

  /** 1 attempt + 4 retries (research A2). */
  static final int ATTEMPTS = 5;

  private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ScoringFailureService.class);

  private final CreditAssessmentRepository assessments;
  private final ScoringFailureRepository failures;
  private final OutboxWriter outbox;
  private final EnvelopeCodec codec;

  public ScoringFailureService(CreditAssessmentRepository assessments, ScoringFailureRepository failures, OutboxWriter outbox, EnvelopeCodec codec) {
    this.assessments = assessments;
    this.failures = failures;
    this.outbox = outbox;
    this.codec = codec;
  }

  public void record(ConsumerRecord<String, String> record, Optional<EventEnvelope> envelope, Throwable error) {
    if (!"loan-applications".equals(record.topic())) {
      return;
    }
    if (envelope.isPresent() && !"LoanSubmitted".equals(envelope.get().eventType())) {
      return; // other event types are never scored, so they can never fail scoring
    }
    UUID loanId = loanId(record, envelope);
    if (loanId == null) {
      return;
    }
    if (assessments.existsByLoanId(loanId)) {
      return;
    }
    String reason = error.getClass().getSimpleName() + ": " + error.getMessage();
    reason = reason.length() > 500 ? reason.substring(0, 500) : reason;
    if (failures.insertIfAbsent(loanId, reason) != 1) {
      return;
    }
    Instant now = Instant.now();
    ObjectNode payload = codec.mapper().createObjectNode();
    payload.put("loanId", loanId.toString());
    envelope.map(e -> e.payload().path("customerId").asText(null)).ifPresent(c -> payload.put("customerId", c));
    payload.put("reason", reason).put("attempts", ATTEMPTS).put("failedAt", now.toString());
    String traceId = envelope.map(EventEnvelope::traceId).orElseGet(() -> {
      String t = MDC.get("traceId");
      return t != null ? t : UUID.randomUUID().toString().replace("-", "");
    });
    String correlation = envelope.map(EventEnvelope::correlationId).orElse(loanId.toString());
    outbox.write("scoring-results", new EventEnvelope(UUID.randomUUID(), "ScoringFailed", 1, now, traceId,
        correlation, loanId, "scoring-service", payload));
    // The recoverer runs outside EnvelopeProcessor, so bind the envelope's traceId for this log line.
    String previous = MDC.get("traceId");
    MDC.put("traceId", traceId);
    try {
      log.info("ScoringFailed emitted loanId={} attempts={}", loanId, ATTEMPTS);
    } finally {
      if (previous == null) {
        MDC.remove("traceId");
      } else {
        MDC.put("traceId", previous);
      }
    }
  }

  private static UUID loanId(ConsumerRecord<String, String> record, Optional<EventEnvelope> envelope) {
    if (envelope.isPresent()) {
      return envelope.get().aggregateId();
    }
    try {
      return record.key() == null ? null : UUID.fromString(record.key());
    } catch (IllegalArgumentException e) {
      return null;
    }
  }
}
