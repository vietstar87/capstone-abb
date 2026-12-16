package vn.abbank.lo.loan.consumer;

import java.util.Set;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.kafka.EnvelopeProcessor;
import vn.abbank.lo.loan.service.DisbursementTimelineService;

/** Disbursement* events -> timeline notes (see {@link DisbursementTimelineService}). */
@Component
public class DisbursementsConsumer {

  static final Set<String> TYPES = Set.of("DisbursementSucceeded", "DisbursementFailed", "DisbursementCompensated");

  private final EnvelopeProcessor processor;
  private final DisbursementTimelineService timeline;
  private final String consumer;

  public DisbursementsConsumer(EnvelopeProcessor processor, DisbursementTimelineService timeline,
                               @Value("${spring.kafka.consumer.group-id}") String consumer) {
    this.processor = processor;
    this.timeline = timeline;
    this.consumer = consumer;
  }

  @KafkaListener(id = "loan-disbursements", topics = "disbursements", groupId = "${spring.kafka.consumer.group-id}", idIsGroup = false)
  public void on(ConsumerRecord<String, String> record, Acknowledgment ack) {
    processor.process(record, ack, consumer, TYPES, timeline::record);
  }
}
