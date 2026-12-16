package vn.abbank.lo.scoring.consumer;

import java.util.Set;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import vn.abbank.lo.common.event.EnvelopeCodec;
import vn.abbank.lo.common.kafka.EnvelopeProcessor;
import vn.abbank.lo.scoring.service.ScoringService;

/**
 * Reacts to {@code LoanSubmitted} only. {@code LoanCancelled} and {@code LoanFailed} (and any other type on the
 * topic) are acknowledged without effect (DEBUG log); a cancelled or failed loan is never scored.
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
  /** Known events on the topic that Scoring deliberately ignores. */
  static final Set<String> IGNORED = Set.of("LoanCancelled", "LoanFailed");
  private static final Logger log = LoggerFactory.getLogger(LoanApplicationsConsumer.class);

  private final EnvelopeProcessor processor;
  private final ScoringService scoring;
  private final EnvelopeCodec codec;

  public LoanApplicationsConsumer(EnvelopeProcessor processor, ScoringService scoring, EnvelopeCodec codec) {
    this.processor = processor;
    this.scoring = scoring;
    this.codec = codec;
  }

  @KafkaListener(id = LISTENER_ID, topics = TOPIC_IN)
  public void onMessage(ConsumerRecord<String, String> record, Acknowledgment ack) {
    String type = codec.parse(record.value()).eventType();
    if (IGNORED.contains(type)) {
      log.debug("ignoring {} on {} (key {}): Scoring only reacts to LoanSubmitted", type, record.topic(), record.key());
      ack.acknowledge();
      return;
    }
    processor.process(record, ack, CONSUMER, Set.of("LoanSubmitted"), scoring::score);
  }
}
