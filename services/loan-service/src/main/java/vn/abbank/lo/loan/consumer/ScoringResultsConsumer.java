package vn.abbank.lo.loan.consumer;

import java.util.Set;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.kafka.EnvelopeProcessor;
import vn.abbank.lo.loan.model.LoanStatus;
import vn.abbank.lo.loan.service.LoanTransitions;

/**
 * Applies {@code ScoringCompleted}: SCORING to WAITING_APPROVAL, or both moves in one transaction when the relay
 * hook has not yet moved a still-PENDING loan. The score itself is never stored (BR-09). Envelope only: the
 * decision uses nothing but the envelope's aggregateId. ScoringFailed is delegated to {@link FailureSignalsConsumer} (same topic, so the same listener).
 */
@Component
public class ScoringResultsConsumer {

  static final String LISTENER = "loan-scoring-results";

  private final EnvelopeProcessor processor;
  private final LoanTransitions transitions;
  private final FailureSignalsConsumer failures;
  /** Inbox consumer name = Kafka group id, the name the atomic dead-letter recoverer records (x-replay relies on it). */
  private final String consumer;

  public ScoringResultsConsumer(EnvelopeProcessor processor, LoanTransitions transitions,
                                FailureSignalsConsumer failures,
                                @Value("${spring.kafka.consumer.group-id}") String consumer) {
    this.processor = processor;
    this.transitions = transitions;
    this.failures = failures;
    this.consumer = consumer;
  }

  @KafkaListener(id = LISTENER, topics = "scoring-results", groupId = "${spring.kafka.consumer.group-id}", idIsGroup = false)
  public void on(ConsumerRecord<String, String> record, Acknowledgment ack) {
    processor.process(record, ack, consumer, Set.of("ScoringCompleted", "ScoringFailed"), this::apply);
  }

  private void apply(EventEnvelope e) {
    if ("ScoringFailed".equals(e.eventType())) {
      failures.onScoringFailed(e);
      return;
    }
    var loanId = e.aggregateId();
    transitions.apply(loanId, LoanStatus.SCORING, "SCORING_COMPLETED_BEFORE_PUBLISH_ACK", e.eventId());
    if (!transitions.apply(loanId, LoanStatus.WAITING_APPROVAL, "SCORING_COMPLETED", e.eventId())) {
      if (transitions.currentStatus(loanId).filter(st -> st == LoanStatus.CANCELLED).isPresent()) {
        // BR-13 loser: the cancel won, the scoring result is refused explicitly (WARN + rejection row), then acked.
        transitions.reject(loanId, e.eventId(), e.eventType(),
            "LOAN_CANCELLED: hồ sơ đã bị huỷ trước khi kết quả chấm điểm được áp dụng (BR-13)");
      } else {
        transitions.reject(loanId, e.eventId(), e.eventType(), LoanStatus.WAITING_APPROVAL);
      }
    }
  }
}
