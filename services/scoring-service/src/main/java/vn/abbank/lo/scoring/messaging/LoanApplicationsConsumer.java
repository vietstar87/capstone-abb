package vn.abbank.lo.scoring.messaging;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import vn.abbank.lo.common.event.EnvelopeCodec;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.kafka.EnvelopeProcessor;
import vn.abbank.lo.common.outbox.OutboxWriter;
import vn.abbank.lo.scoring.domain.ScoringRules;

/**
 * Reacts to {@code LoanSubmitted} only. {@code LoanCancelled} and {@code LoanFailed} (and any other type on the
 * topic) are acknowledged without effect (DEBUG log); a cancelled or failed loan is never scored.
 * One transaction: inbox dedup, assessment insert, outbox {@code ScoringCompleted}. SIMULATED scoring (BR-17).
 * Redelivery safety is layered: inbox (BR-11) first, then {@code UNIQUE(loan_id)} on the assessment.
 */
@Component
public class LoanApplicationsConsumer {

  /**
   * Inbox consumer name. Must equal the Kafka consumer group ({@code spring.kafka.consumer.group-id}) because the
   * atomic dead-letter recoverer records DEAD_LETTERED under the group name and replay relies on the same key.
   */
  public static final String CONSUMER = "scoring-service";
  static final String LISTENER_ID = "scoring-loan-applications";
  static final String TOPIC_IN = "loan-applications";
  static final String TOPIC_OUT = "scoring-results";
  /** Known events on the topic that Scoring deliberately ignores. */
  static final Set<String> IGNORED = Set.of("LoanCancelled", "LoanFailed");
  private static final Logger log = LoggerFactory.getLogger(LoanApplicationsConsumer.class);

  private final EnvelopeProcessor processor;
  private final JdbcClient jdbc;
  private final OutboxWriter outbox;
  private final EnvelopeCodec codec;
  private final boolean simulatedFailures;

  public LoanApplicationsConsumer(
      EnvelopeProcessor processor, JdbcClient jdbc, OutboxWriter outbox, EnvelopeCodec codec, Environment env) {
    this.processor = processor;
    this.jdbc = jdbc;
    this.outbox = outbox;
    this.codec = codec;
    this.simulatedFailures = env.acceptsProfiles(Profiles.of("sim"));
  }

  @KafkaListener(id = LISTENER_ID, topics = TOPIC_IN)
  public void onMessage(ConsumerRecord<String, String> record, Acknowledgment ack) {
    String type = codec.parse(record.value()).eventType();
    if (IGNORED.contains(type)) {
      log.debug("ignoring {} on {} (key {}): Scoring only reacts to LoanSubmitted", type, record.topic(), record.key());
      ack.acknowledge();
      return;
    }
    processor.process(record, ack, CONSUMER, Set.of("LoanSubmitted"), this::score);
  }

  private void score(EventEnvelope envelope) {
    JsonNode p = envelope.payload();
    UUID loanId = UUID.fromString(p.get("loanId").asText());
    boolean failed = jdbc.sql("SELECT EXISTS (SELECT 1 FROM scoring_failure WHERE loan_id = :l)")
        .param("l", loanId).query(Boolean.class).single();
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
    int inserted = jdbc.sql("""
            INSERT INTO credit_assessment (id, loan_id, customer_id, score, band, ruleset_version, input_snapshot, assessed_at)
            VALUES (:id, :loan, :cust, :score, :band, :ver, CAST(:snap AS jsonb), :at)
            ON CONFLICT (loan_id) DO NOTHING
            """)
        .param("id", UUID.randomUUID()).param("loan", loanId).param("cust", customerId)
        .param("score", r.score()).param("band", r.band().name()).param("ver", r.rulesetVersion())
        .param("snap", snapshot.toString()).param("at", java.sql.Timestamp.from(assessedAt)).update();
    if (inserted == 0) {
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
