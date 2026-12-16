package vn.abbank.lo.admin.consumer;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import vn.abbank.lo.admin.service.FailedEventService;

/** Reads the four .DLT topics with its own consumer group; every record is kept by {@link FailedEventService}. */
@Component
public class DltConsumer {

  static final String GROUP = "admin-service-dlt";

  private final FailedEventService failedEvents;

  public DltConsumer(FailedEventService failedEvents) {
    this.failedEvents = failedEvents;
  }

  @KafkaListener(id = "admin-dlt", groupId = GROUP,
      topics = {"loan-applications.DLT", "scoring-results.DLT", "approval-decisions.DLT", "disbursements.DLT"})
  public void on(ConsumerRecord<String, String> record, Acknowledgment ack) throws Exception {
    failedEvents.ingest(record);
    ack.acknowledge();
  }
}
