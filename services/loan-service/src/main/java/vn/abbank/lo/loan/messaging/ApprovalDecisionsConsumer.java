package vn.abbank.lo.loan.messaging;

import java.util.Set;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.kafka.EnvelopeProcessor;
import vn.abbank.lo.loan.app.LoanTransitions;
import vn.abbank.lo.loan.domain.LoanStatus;

/** Applies ApprovalApproved/ApprovalRejected: WAITING_APPROVAL to APPROVED|REJECTED. Never FAILED. */
@Component
public class ApprovalDecisionsConsumer {

  static final String CONSUMER = "loan-approval-decisions";

  private final EnvelopeProcessor processor;
  private final LoanTransitions transitions;

  public ApprovalDecisionsConsumer(EnvelopeProcessor processor, LoanTransitions transitions) {
    this.processor = processor;
    this.transitions = transitions;
  }

  @KafkaListener(id = CONSUMER, topics = "approval-decisions", groupId = "${spring.kafka.consumer.group-id}", idIsGroup = false)
  public void on(ConsumerRecord<String, String> record, Acknowledgment ack) {
    processor.process(record, ack, CONSUMER, Set.of("ApprovalApproved", "ApprovalRejected"), this::apply);
  }

  private void apply(EventEnvelope e) {
    LoanStatus to = "ApprovalApproved".equals(e.eventType()) ? LoanStatus.APPROVED : LoanStatus.REJECTED;
    if (!transitions.apply(e.aggregateId(), to, e.eventType().toUpperCase(), e.eventId())) {
      transitions.reject(e.aggregateId(), e.eventId(), e.eventType(), to);
    }
  }
}
