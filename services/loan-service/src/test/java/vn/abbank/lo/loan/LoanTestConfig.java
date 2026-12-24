package vn.abbank.lo.loan;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.Acknowledgment;
import vn.abbank.lo.common.event.EnvelopeCodec;
import vn.abbank.lo.common.event.EventEnvelope;

@TestConfiguration
public class LoanTestConfig {

  @Bean NewTopic loanApplications() { return new NewTopic("loan-applications", 1, (short) 1); }
  @Bean NewTopic scoringResults() { return new NewTopic("scoring-results", 1, (short) 1); }
  @Bean NewTopic approvalDecisions() { return new NewTopic("approval-decisions", 1, (short) 1); }
  @Bean NewTopic disbursements() { return new NewTopic("disbursements", 1, (short) 1); }
  @Bean NewTopic scoringResultsDlt() { return new NewTopic("scoring-results.DLT", 1, (short) 1); }

  @Bean FakeScoring fakeScoring(KafkaTemplate<String, String> kafka, EnvelopeCodec codec) {
    return new FakeScoring(kafka, codec);
  }

  /**
   * Plays the Credit Scoring service: consumes LoanSubmitted from real Kafka and produces a schema-valid
   * ScoringCompleted. Inactive unless a test enables it; only reacts to loans submitted after enabling.
   */
  public static class FakeScoring {
    public static final AtomicBoolean ENABLED = new AtomicBoolean();
    public static volatile Instant since = Instant.MAX;
    /** loanId -> band that was produced. */
    public static final Map<UUID, String> PRODUCED = new ConcurrentHashMap<>();

    private final KafkaTemplate<String, String> kafka;
    private final EnvelopeCodec codec;

    FakeScoring(KafkaTemplate<String, String> kafka, EnvelopeCodec codec) {
      this.kafka = kafka;
      this.codec = codec;
    }

    public static void enable() {
      PRODUCED.clear();
      since = Instant.now();
      ENABLED.set(true);
    }

    public static void disable() {
      ENABLED.set(false);
    }

    /** Band by amount: 20M NOT_ELIGIBLE, 60M MANUAL_REVIEW, otherwise ELIGIBLE. */
    static String bandFor(long amount) {
      return amount == 20_000_000L ? "NOT_ELIGIBLE" : amount == 60_000_000L ? "MANUAL_REVIEW" : "ELIGIBLE";
    }

    @KafkaListener(id = "fake-scoring", topics = "loan-applications",
        groupId = "fake-scoring-group", idIsGroup = false)
    public void on(ConsumerRecord<String, String> record, Acknowledgment ack) throws Exception {
      try {
        if (!ENABLED.get()) {
          return;
        }
        EventEnvelope in = codec.parse(record.value());
        if (!"LoanSubmitted".equals(in.eventType())) {
          return;
        }
        JsonNode p = in.payload();
        if (Instant.parse(p.get("submittedAt").asText()).isBefore(since)) {
          return;
        }
        String band = bandFor(p.get("amount").asLong());
        ObjectNode out = codec.mapper().createObjectNode();
        out.put("loanId", p.get("loanId").asText());
        out.put("customerId", p.get("customerId").asText());
        out.put("score", band.equals("ELIGIBLE") ? 80 : band.equals("MANUAL_REVIEW") ? 55 : 20);
        out.put("band", band);
        out.put("rulesetVersion", 1);
        out.put("assessedAt", Instant.now().toString());
        out.put("amount", p.get("amount").asLong());
        out.put("termMonths", p.get("termMonths").asInt());
        out.put("purpose", p.get("purpose").asText());
        out.put("declaredMonthlyIncome", p.get("declaredMonthlyIncome").asLong());
        EventEnvelope e = EventEnvelope.of("ScoringCompleted", in.aggregateId(), "scoring-service", in.traceId(), out);
        kafka.send("scoring-results", in.aggregateId().toString(), codec.serialize(e)).get();
        PRODUCED.put(in.aggregateId(), band);
      } finally {
        ack.acknowledge();
      }
    }
  }
}
