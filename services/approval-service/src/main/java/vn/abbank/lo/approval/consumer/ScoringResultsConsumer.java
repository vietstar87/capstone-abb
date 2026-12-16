package vn.abbank.lo.approval.consumer;

import java.util.Set;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import vn.abbank.lo.approval.service.QueueIntakeService;
import vn.abbank.lo.common.kafka.EnvelopeProcessor;

/** ScoringCompleted -> approval queue (see {@link QueueIntakeService}). */
@Component
public class ScoringResultsConsumer {

  /** Inbox consumer name; equals the consumer group so dead-letter replay finds the DEAD_LETTERED row. */
  static final String CONSUMER = "approval-service";

  private final EnvelopeProcessor processor;
  private final QueueIntakeService intake;

  public ScoringResultsConsumer(EnvelopeProcessor processor, QueueIntakeService intake) {
    this.processor = processor;
    this.intake = intake;
  }

  @KafkaListener(id = "approval-scoring-results", topics = "scoring-results", groupId = CONSUMER)
  public void on(ConsumerRecord<String, String> record, Acknowledgment ack) {
    processor.process(record, ack, CONSUMER, Set.of("ScoringCompleted"), intake::enqueue);
  }
}
