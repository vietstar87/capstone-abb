package vn.abbank.lo.admin.consumer;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Set;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import vn.abbank.lo.admin.repository.LoanOverviewStore;
import vn.abbank.lo.admin.repository.LoanOverviewStore.Fact;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.kafka.EnvelopeProcessor;

/**
 * Builds {@code loan_overview} from all four topics (the only service that consumes them all, exam section 5).
 * Status comes only from LoanSubmitted, ScoringCompleted, ApprovalApproved/Rejected, LoanCancelled and LoanFailed;
 * ScoringFailed/ApprovalEnqueueFailed are signals for Loan and only land in {@code failure_claim} (D-2).
 * Disbursement events and ApprovalQueued carry no loan status, so they are acknowledged and skipped.
 */
@Component
public class ReadModelConsumers {

  /** Inbox consumer name; equals the consumer group so a replay of a DEAD_LETTERED row is accepted. */
  static final String CONSUMER = "admin-service";

  private final EnvelopeProcessor processor;
  private final LoanOverviewStore store;

  public ReadModelConsumers(EnvelopeProcessor processor, LoanOverviewStore store) {
    this.processor = processor;
    this.store = store;
  }

  @KafkaListener(id = "admin-loan-applications", topics = "loan-applications", groupId = CONSUMER)
  public void onLoanApplications(ConsumerRecord<String, String> record, Acknowledgment ack) {
    processor.process(record, ack, CONSUMER, Set.of("LoanSubmitted", "LoanCancelled", "LoanFailed"), this::apply);
  }

  @KafkaListener(id = "admin-scoring-results", topics = "scoring-results", groupId = CONSUMER)
  public void onScoringResults(ConsumerRecord<String, String> record, Acknowledgment ack) {
    processor.process(record, ack, CONSUMER, Set.of("ScoringCompleted", "ScoringFailed"), this::apply);
  }

  @KafkaListener(id = "admin-approval-decisions", topics = "approval-decisions", groupId = CONSUMER)
  public void onApprovalDecisions(ConsumerRecord<String, String> record, Acknowledgment ack) {
    processor.process(record, ack, CONSUMER,
        Set.of("ApprovalApproved", "ApprovalRejected", "ApprovalEnqueueFailed"), this::apply);
  }

  @KafkaListener(id = "admin-disbursements", topics = "disbursements", groupId = CONSUMER)
  public void onDisbursements(ConsumerRecord<String, String> record, Acknowledgment ack) {
    processor.process(record, ack, CONSUMER, Set.of(), e -> { });
  }

  private void apply(EventEnvelope e) {
    JsonNode p = e.payload();
    UUID loanId = UUID.fromString(p.get("loanId").asText());
    UUID customer = uuid(p, "customerId");
    Fact fact = switch (e.eventType()) {
      case "LoanSubmitted" -> new Fact(loanId, e.eventId(), customer, p.get("amount").asLong(),
          p.get("termMonths").asInt(), "PENDING", null, null, null, null);
      case "ScoringCompleted" -> new Fact(loanId, e.eventId(), customer, p.get("amount").asLong(),
          p.get("termMonths").asInt(), "WAITING_APPROVAL", p.get("score").asInt(), p.get("band").asText(), null, null);
      case "ApprovalApproved" -> new Fact(loanId, e.eventId(), customer, p.get("amount").asLong(), null,
          "APPROVED", null, null, p.get("decidedBy").asText(), null);
      case "ApprovalRejected" -> new Fact(loanId, e.eventId(), customer, null, null, "REJECTED", null, null,
          p.get("decidedBy").asText(), null);
      case "LoanCancelled" -> new Fact(loanId, e.eventId(), customer, null, null, "CANCELLED", null, null, null, null);
      case "LoanFailed" -> new Fact(loanId, e.eventId(), customer, null, null, "FAILED", null, null, null, null);
      case "ScoringFailed" -> new Fact(loanId, e.eventId(), customer, null, null, null, null, null, null,
          "SCORING_FAILED");
      case "ApprovalEnqueueFailed" -> new Fact(loanId, e.eventId(), customer, null, null, null, null, null, null,
          "APPROVAL_ENQUEUE_FAILED");
      default -> throw new IllegalStateException("unhandled " + e.eventType());
    };
    store.apply(fact);
  }

  private static UUID uuid(JsonNode p, String field) {
    JsonNode n = p.get(field);
    return n == null || !n.isTextual() ? null : UUID.fromString(n.asText());
  }
}
