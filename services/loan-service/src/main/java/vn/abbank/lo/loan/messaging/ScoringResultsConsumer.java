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

/**
 * Applies {@code ScoringCompleted}: SCORING to WAITING_APPROVAL, or both moves in one transaction when the relay
 * hook has not yet moved a still-PENDING loan. The score itself is never stored (BR-09). Envelope only: the
 * decision uses nothing but the envelope's aggregateId. ScoringFailed belongs to the failure-signals consumer.
 */
@Component
public class ScoringResultsConsumer {

  static final String CONSUMER = "loan-scoring-results";

  private final EnvelopeProcessor processor;
  private final LoanTransitions transitions;

  public ScoringResultsConsumer(EnvelopeProcessor processor, LoanTransitions transitions) {
    this.processor = processor;
    this.transitions = transitions;
  }

  @KafkaListener(id = CONSUMER, topics = "scoring-results", groupId = "${spring.kafka.consumer.group-id}", idIsGroup = false)
  public void on(ConsumerRecord<String, String> record, Acknowledgment ack) {
    processor.process(record, ack, CONSUMER, Set.of("ScoringCompleted"), this::apply);
  }

  private void apply(EventEnvelope e) {
    var loanId = e.aggregateId();
    transitions.apply(loanId, LoanStatus.SCORING, "SCORING_COMPLETED_BEFORE_PUBLISH_ACK", e.eventId());
    if (!transitions.apply(loanId, LoanStatus.WAITING_APPROVAL, "SCORING_COMPLETED", e.eventId())) {
      transitions.reject(loanId, e.eventId(), e.eventType(), LoanStatus.WAITING_APPROVAL);
    }
  }
}
