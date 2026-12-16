package vn.abbank.lo.admin.consumer;

import java.util.Set;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import vn.abbank.lo.admin.service.LoanOverviewService;
import vn.abbank.lo.common.kafka.EnvelopeProcessor;

/**
 * Feeds {@code loan_overview} from all four topics (the only service that consumes them all, exam section 5).
 * Disbursement events and ApprovalQueued carry no loan status, so they are acknowledged and skipped.
 */
@Component
public class ReadModelConsumers {

  /** Inbox consumer name; equals the consumer group so a replay of a DEAD_LETTERED row is accepted. */
  static final String CONSUMER = "admin-service";

  private final EnvelopeProcessor processor;
  private final LoanOverviewService overview;

  public ReadModelConsumers(EnvelopeProcessor processor, LoanOverviewService overview) {
    this.processor = processor;
    this.overview = overview;
  }

  @KafkaListener(id = "admin-loan-applications", topics = "loan-applications", groupId = CONSUMER)
  public void onLoanApplications(ConsumerRecord<String, String> record, Acknowledgment ack) {
    processor.process(record, ack, CONSUMER, Set.of("LoanSubmitted", "LoanCancelled", "LoanFailed"), overview::apply);
  }

  @KafkaListener(id = "admin-scoring-results", topics = "scoring-results", groupId = CONSUMER)
  public void onScoringResults(ConsumerRecord<String, String> record, Acknowledgment ack) {
    processor.process(record, ack, CONSUMER, Set.of("ScoringCompleted", "ScoringFailed"), overview::apply);
  }

  @KafkaListener(id = "admin-approval-decisions", topics = "approval-decisions", groupId = CONSUMER)
  public void onApprovalDecisions(ConsumerRecord<String, String> record, Acknowledgment ack) {
    processor.process(record, ack, CONSUMER,
        Set.of("ApprovalApproved", "ApprovalRejected", "ApprovalEnqueueFailed"), overview::apply);
  }

  @KafkaListener(id = "admin-disbursements", topics = "disbursements", groupId = CONSUMER)
  public void onDisbursements(ConsumerRecord<String, String> record, Acknowledgment ack) {
    processor.process(record, ack, CONSUMER, Set.of(), e -> { });
  }
}
