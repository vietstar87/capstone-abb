package vn.abbank.lo.approval.consumer;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import vn.abbank.lo.approval.repository.ApprovalStore;
import vn.abbank.lo.approval.model.QueueEntry;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.kafka.EnvelopeProcessor;
import vn.abbank.lo.common.outbox.OutboxWriter;

/**
 * Every ScoringCompleted lands in the queue, whatever the band (exam section 3.4). No calls to other services:
 * inbox dedup, queue row and ApprovalQueued outbox row share one transaction (BR-11).
 */
@Component
public class ScoringResultsConsumer {

  private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ScoringResultsConsumer.class);

  /** Inbox consumer name; equals the consumer group so dead-letter replay finds the DEAD_LETTERED row. */
  static final String CONSUMER = "approval-service";

  public static final String DECISIONS_TOPIC = "approval-decisions";

  private final EnvelopeProcessor processor;
  private final ApprovalStore store;
  private final OutboxWriter outbox;
  private final ObjectMapper mapper = new ObjectMapper();

  public ScoringResultsConsumer(EnvelopeProcessor processor, ApprovalStore store, OutboxWriter outbox) {
    this.processor = processor;
    this.store = store;
    this.outbox = outbox;
  }

  @KafkaListener(id = "approval-scoring-results", topics = "scoring-results", groupId = CONSUMER)
  public void on(ConsumerRecord<String, String> record, Acknowledgment ack) {
    processor.process(record, ack, CONSUMER, Set.of("ScoringCompleted"), this::queue);
  }

  private void queue(EventEnvelope event) {
    JsonNode p = event.payload();
    Instant queuedAt = Instant.now();
    UUID loanId = UUID.fromString(p.get("loanId").asText());
    UUID customerId = UUID.fromString(p.get("customerId").asText());
    QueueEntry entry = new QueueEntry(loanId, customerId, p.get("amount").asLong(), p.get("termMonths").asInt(),
        p.get("purpose").asText(), p.get("declaredMonthlyIncome").asLong(), p.get("score").asInt(),
        p.get("band").asText(), queuedAt);
    // ON CONFLICT guards a second ScoringCompleted with a different eventId; only a new row announces ApprovalQueued.
    if (store.insertQueued(entry, event.traceId())) {
      log.info("queue entry created loanId={} band={}", loanId, entry.band());
      ObjectNode out = mapper.createObjectNode();
      out.put("loanId", loanId.toString());
      out.put("customerId", customerId.toString());
      out.put("queuedAt", queuedAt.toString());
      outbox.write(DECISIONS_TOPIC,
          EventEnvelope.of("ApprovalQueued", loanId, "approval-service", event.traceId(), out));
    }
  }
}
