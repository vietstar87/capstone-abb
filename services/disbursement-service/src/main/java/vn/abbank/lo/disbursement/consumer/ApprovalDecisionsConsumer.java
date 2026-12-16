package vn.abbank.lo.disbursement.consumer;

import java.util.Set;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import vn.abbank.lo.common.kafka.EnvelopeProcessor;
import vn.abbank.lo.disbursement.service.DisbursementService;

/** Only ApprovalApproved starts a (SIMULATED) disbursement; every other event type on the topic is skipped. */
@Component
public class ApprovalDecisionsConsumer {

  /** Inbox consumer name; equals the consumer group so dead-letter replay finds the DEAD_LETTERED row. */
  static final String CONSUMER = "disbursement-service";

  private final EnvelopeProcessor processor;
  private final DisbursementService service;

  public ApprovalDecisionsConsumer(EnvelopeProcessor processor, DisbursementService service) {
    this.processor = processor;
    this.service = service;
  }

  @KafkaListener(id = "disbursement-approval-decisions", topics = "approval-decisions", groupId = CONSUMER)
  public void on(ConsumerRecord<String, String> record, Acknowledgment ack) {
    processor.process(record, ack, CONSUMER, Set.of("ApprovalApproved"), service::disburse);
  }
}
