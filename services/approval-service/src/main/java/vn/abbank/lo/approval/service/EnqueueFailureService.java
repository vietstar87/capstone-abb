package vn.abbank.lo.approval.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import vn.abbank.lo.approval.repository.ApprovalQueueRepository;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.outbox.OutboxWriter;

/**
 * Called by the dead-letter hook inside the atomic recoverer transaction (research B3b). A {@code ScoringCompleted} that exhausted its
 * retries and could not be queued becomes an {@code ENQUEUE_FAILED} row (data-model.md
 * {@code approval_queue_entry.state}) with {@code ON CONFLICT DO NOTHING} plus outbox {@code ApprovalEnqueueFailed}.
 * It is a signal to Loan, which alone decides {@code FAILED}. A loan that already has a row in any state
 * (QUEUED, DECIDED, VOID, ENQUEUE_FAILED) is left untouched and announces nothing: a queued or decided loan
 * never becomes ENQUEUE_FAILED, and a repeated dead-letter never repeats the event.
 */
@Service
public class EnqueueFailureService {

  private static final Logger log = LoggerFactory.getLogger(EnqueueFailureService.class);
  /** 1 delivery + 4 retries (research A2). */
  private static final int ATTEMPTS = 5;
  private static final int PURPOSE_MAX = 500;
  private static final Set<String> BANDS = Set.of("ELIGIBLE", "MANUAL_REVIEW", "NOT_ELIGIBLE");

  private final ApprovalQueueRepository store;
  private final OutboxWriter outbox;
  private final ObjectMapper mapper = new ObjectMapper();

  public EnqueueFailureService(ApprovalQueueRepository store, OutboxWriter outbox) {
    this.store = store;
    this.outbox = outbox;
  }

  public void record(ConsumerRecord<String, String> record, Optional<EventEnvelope> envelope, Throwable error) {
    if (!"scoring-results".equals(record.topic())) {
      return;
    }
    if (envelope.isPresent() && !"ScoringCompleted".equals(envelope.get().eventType())) {
      return; // only a ScoringCompleted can fail to be queued
    }
    UUID loanId = loanId(record);
    if (loanId == null) {
      log.error("dead-lettered record without a loan id key, no ApprovalEnqueueFailed possible");
      return;
    }
    JsonNode payload = envelope.map(EventEnvelope::payload).orElse(null);
    boolean recorded = payload != null && insertFailedRow(loanId, payload);
    if (!recorded && store.existsById(loanId)) {
      return; // already queued, decided, void or failed: never overwritten, never announced twice
    }
    ObjectNode p = mapper.createObjectNode();
    p.put("loanId", loanId.toString());
    Optional.ofNullable(payload).map(n -> n.get("customerId")).filter(n -> n.isTextual())
        .ifPresent(n -> p.put("customerId", n.asText()));
    p.put("reason", error.getClass().getSimpleName());
    p.put("attempts", ATTEMPTS);
    p.put("failedAt", Instant.now().toString());
    String trace = envelope.map(EventEnvelope::traceId).orElse(UUID.randomUUID().toString().replace("-", ""));
    outbox.write(QueueIntakeService.DECISIONS_TOPIC,
        EventEnvelope.of("ApprovalEnqueueFailed", loanId, "approval-service", trace, p));
  }

  /** @return true when this call created the ENQUEUE_FAILED row. */
  private boolean insertFailedRow(UUID loanId, JsonNode p) {
    try {
      String purpose = p.get("purpose").asText();
      String band = p.get("band").asText();
      if (!BANDS.contains(band)) {
        throw new IllegalArgumentException("unknown band " + band); // would violate ck_approval_queue_band
      }
      return store.insertEnqueueFailed(loanId, UUID.fromString(p.get("customerId").asText()), p.get("amount").asLong(),
          p.get("termMonths").asInt(), purpose.length() > PURPOSE_MAX ? purpose.substring(0, PURPOSE_MAX) : purpose,
          p.get("declaredMonthlyIncome").asLong(), p.get("score").asInt(), band) == 1;
    } catch (NullPointerException | IllegalArgumentException e) {
      // Payload too damaged to build a row (NOT NULL columns): the signal to Loan is still sent below.
      log.warn("cannot record ENQUEUE_FAILED row for loan {}: {}", loanId, e.toString());
      return false;
    }
  }

  private static UUID loanId(ConsumerRecord<String, String> record) {
    try {
      return record.key() == null ? null : UUID.fromString(record.key());
    } catch (IllegalArgumentException e) {
      return null;
    }
  }
}
