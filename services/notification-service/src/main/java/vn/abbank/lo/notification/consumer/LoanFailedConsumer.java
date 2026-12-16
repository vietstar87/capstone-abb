package vn.abbank.lo.notification.consumer;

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
 * D-2 exception to the exam table: Notification also reads {@code loan-applications}, only to turn {@code LoanFailed}
 * into one {@code LOAN_FAILED} notification per loan. Every other event type on that topic is skipped.
 */
@Component
public class LoanFailedConsumer {

  public static final String LISTENER_ID = "notification-loan-applications";

  private final EnvelopeProcessor processor;
  private final NotificationService notifications;

  public LoanFailedConsumer(EnvelopeProcessor processor, NotificationService notifications) {
    this.processor = processor;
    this.notifications = notifications;
  }

  @KafkaListener(id = LISTENER_ID, topics = "loan-applications", groupId = NotificationConsumers.CONSUMER)
  public void on(ConsumerRecord<String, String> record, Acknowledgment ack) {
    processor.process(record, ack, NotificationConsumers.CONSUMER, Set.of("LoanFailed"), this::failed);
  }

  private void failed(EventEnvelope e) {
    UUID loanId = UUID.fromString(e.payload().get("loanId").asText());
    UUID customerId = UUID.fromString(e.payload().get("customerId").asText());
    notifications.notifyOnce(customerId, loanId, "LOAN_FAILED", Messages.loanFailed(loanId));
  }
}
