package vn.abbank.lo.notification.consumer;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Set;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.kafka.EnvelopeProcessor;
import vn.abbank.lo.notification.service.Messages;
import vn.abbank.lo.notification.service.NotificationService;

/**
 * Notification reacts to decisions (approval-decisions) and disbursement outcomes (disbursements). The inbox
 * consumer name equals the Kafka group id so dead-letter replay finds its DEAD_LETTERED rows. Listener ids differ so
 * each can be stopped on its own; they share one group, and each subscribes to a different topic.
 */
@Component
public class NotificationConsumers {

  /** Inbox consumer name = consumer group id. */
  public static final String CONSUMER = "notification-service";

  public static final String DECISIONS_LISTENER = "notification-approval-decisions";
  public static final String DISBURSEMENTS_LISTENER = "notification-disbursements";

  private final EnvelopeProcessor processor;
  private final NotificationService notifications;

  public NotificationConsumers(EnvelopeProcessor processor, NotificationService notifications) {
    this.processor = processor;
    this.notifications = notifications;
  }

  @KafkaListener(id = DECISIONS_LISTENER, topics = "approval-decisions", groupId = CONSUMER)
  public void onDecision(ConsumerRecord<String, String> record, Acknowledgment ack) {
    processor.process(record, ack, CONSUMER, Set.of("ApprovalApproved", "ApprovalRejected"), this::decision);
  }

  @KafkaListener(id = DISBURSEMENTS_LISTENER, topics = "disbursements", groupId = CONSUMER)
  public void onDisbursement(ConsumerRecord<String, String> record, Acknowledgment ack) {
    processor.process(record, ack, CONSUMER, Set.of("DisbursementSucceeded", "DisbursementCompensated"),
        this::disbursement);
  }

  private void decision(EventEnvelope e) {
    JsonNode p = e.payload();
    UUID loanId = UUID.fromString(p.get("loanId").asText());
    UUID customerId = UUID.fromString(p.get("customerId").asText());
    if ("ApprovalApproved".equals(e.eventType())) {
      notifications.notifyOnce(customerId, loanId, "APPROVED", Messages.approved(loanId));
    } else {
      notifications.notifyOnce(customerId, loanId, "REJECTED",
          Messages.rejected(loanId, p.get("rejectReasonCode").asText()));
    }
  }

  private void disbursement(EventEnvelope e) {
    JsonNode p = e.payload();
    UUID loanId = UUID.fromString(p.get("loanId").asText());
    UUID customerId = UUID.fromString(p.get("customerId").asText());
    if ("DisbursementSucceeded".equals(e.eventType())) {
      notifications.notifyOnce(customerId, loanId, "DISBURSED", Messages.disbursed(loanId, p.get("amount").asLong()));
    } else {
      notifications.notifyOnce(customerId, loanId, "DISBURSEMENT_COMPENSATED", Messages.compensated(loanId));
    }
  }
}
