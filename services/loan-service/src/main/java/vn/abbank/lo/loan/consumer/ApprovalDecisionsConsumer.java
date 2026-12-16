package vn.abbank.lo.loan.consumer;

import java.util.Set;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.kafka.EnvelopeProcessor;
import vn.abbank.lo.loan.service.LoanTransitions;
import vn.abbank.lo.loan.model.LoanStatus;

/** Applies ApprovalApproved/ApprovalRejected: WAITING_APPROVAL to APPROVED|REJECTED. ApprovalEnqueueFailed is delegated to {@link FailureSignalsConsumer}; a decision itself never makes FAILED. */
@Component
public class ApprovalDecisionsConsumer {

  static final String LISTENER = "loan-approval-decisions";

  private final EnvelopeProcessor processor;
  private final LoanTransitions transitions;
  private final FailureSignalsConsumer failures;
  /** Inbox consumer name = Kafka group id (see {@link ScoringResultsConsumer}). */
  private final String consumer;

  public ApprovalDecisionsConsumer(EnvelopeProcessor processor, LoanTransitions transitions,
                                   FailureSignalsConsumer failures,
                                   @Value("${spring.kafka.consumer.group-id}") String consumer) {
    this.processor = processor;
    this.transitions = transitions;
    this.failures = failures;
    this.consumer = consumer;
  }

  @KafkaListener(id = LISTENER, topics = "approval-decisions", groupId = "${spring.kafka.consumer.group-id}", idIsGroup = false)
  public void on(ConsumerRecord<String, String> record, Acknowledgment ack) {
    processor.process(record, ack, consumer, Set.of("ApprovalApproved", "ApprovalRejected", "ApprovalEnqueueFailed"),
        this::apply);
  }

  private void apply(EventEnvelope e) {
    if ("ApprovalEnqueueFailed".equals(e.eventType())) {
      failures.onApprovalEnqueueFailed(e);
      return;
    }
    LoanStatus to = "ApprovalApproved".equals(e.eventType()) ? LoanStatus.APPROVED : LoanStatus.REJECTED;
    if (!transitions.apply(e.aggregateId(), to, e.eventType().toUpperCase(), e.eventId())) {
      transitions.reject(e.aggregateId(), e.eventId(), e.eventType(), to);
    }
  }
}
