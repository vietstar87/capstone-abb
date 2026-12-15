package vn.abbank.lo.approval.messaging;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.kafka.DeadLetterHook;
import vn.abbank.lo.common.outbox.OutboxWriter;

/**
 * Runs inside the atomic recoverer transaction (research B3b). A {@code ScoringCompleted} that exhausted its
 * retries and could not be queued becomes an {@code ENQUEUE_FAILED} row (data-model.md
 * {@code approval_queue_entry.state}) with {@code ON CONFLICT DO NOTHING} plus outbox {@code ApprovalEnqueueFailed}.
 * It is a signal to Loan, which alone decides {@code FAILED}. A loan that already has a row in any state
 * (QUEUED, DECIDED, VOID, ENQUEUE_FAILED) is left untouched and announces nothing: a queued or decided loan
 * never becomes ENQUEUE_FAILED, and a repeated dead-letter never repeats the event.
 */
@Component
public class ApprovalDeadLetterHook implements DeadLetterHook {

  private static final Logger log = LoggerFactory.getLogger(ApprovalDeadLetterHook.class);
  /** 1 delivery + 4 retries (research A2). */
  private static final int ATTEMPTS = 5;
  private static final int PURPOSE_MAX = 500;
  private static final Set<String> BANDS = Set.of("ELIGIBLE", "MANUAL_REVIEW", "NOT_ELIGIBLE");

  private final JdbcClient jdbc;
  private final OutboxWriter outbox;
  private final ObjectMapper mapper = new ObjectMapper();

  public ApprovalDeadLetterHook(JdbcClient jdbc, OutboxWriter outbox) {
    this.jdbc = jdbc;
    this.outbox = outbox;
  }

  @Override
  public void onDeadLetter(ConsumerRecord<String, String> record, Optional<EventEnvelope> envelope, Throwable error) {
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
    if (!recorded && exists(loanId)) {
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
    outbox.write(ScoringResultsConsumer.DECISIONS_TOPIC,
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
      return jdbc.sql("INSERT INTO approval_queue_entry(loan_id, customer_id, amount, term_months, purpose, "
              + "declared_monthly_income, score, band, state, queued_at) "
              + "VALUES (:loan, :cust, :amount, :term, :purpose, :income, :score, :band, 'ENQUEUE_FAILED', :at) "
              + "ON CONFLICT (loan_id) DO NOTHING")
          .param("loan", loanId).param("cust", UUID.fromString(p.get("customerId").asText()))
          .param("amount", p.get("amount").asLong()).param("term", p.get("termMonths").asInt())
          .param("purpose", purpose.length() > PURPOSE_MAX ? purpose.substring(0, PURPOSE_MAX) : purpose)
          .param("income", p.get("declaredMonthlyIncome").asLong()).param("score", p.get("score").asInt())
          .param("band", band).param("at", OffsetDateTime.now(ZoneOffset.UTC)).update() == 1;
    } catch (NullPointerException | IllegalArgumentException e) {
      // Payload too damaged to build a row (NOT NULL columns): the signal to Loan is still sent below.
      log.warn("cannot record ENQUEUE_FAILED row for loan {}: {}", loanId, e.toString());
      return false;
    }
  }

  private boolean exists(UUID loanId) {
    return jdbc.sql("SELECT EXISTS (SELECT 1 FROM approval_queue_entry WHERE loan_id = :l)").param("l", loanId)
        .query(Boolean.class).single();
  }

  private static UUID loanId(ConsumerRecord<String, String> record) {
    try {
      return record.key() == null ? null : UUID.fromString(record.key());
    } catch (IllegalArgumentException e) {
      return null;
    }
  }
}
