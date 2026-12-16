package vn.abbank.lo.approval.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import vn.abbank.lo.approval.model.QueueEntry;
import vn.abbank.lo.approval.repository.ApprovalQueueRepository;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.outbox.OutboxWriter;

/**
 * Every ScoringCompleted lands in the queue, whatever the band (exam section 3.4). No calls to other services:
 * inbox dedup (done by the caller), queue row and ApprovalQueued outbox row share one transaction (BR-11).
 */
@Service
public class QueueIntakeService {

  private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(QueueIntakeService.class);

  public static final String DECISIONS_TOPIC = "approval-decisions";

  private final ApprovalQueueRepository store;
  private final OutboxWriter outbox;
  private final ObjectMapper mapper = new ObjectMapper();

  public QueueIntakeService(ApprovalQueueRepository store, OutboxWriter outbox) {
    this.store = store;
    this.outbox = outbox;
  }

  public void enqueue(EventEnvelope event) {
    JsonNode p = event.payload();
    Instant queuedAt = Instant.now();
    UUID loanId = UUID.fromString(p.get("loanId").asText());
    UUID customerId = UUID.fromString(p.get("customerId").asText());
    QueueEntry entry = new QueueEntry(loanId, customerId, p.get("amount").asLong(), p.get("termMonths").asInt(),
        p.get("purpose").asText(), p.get("declaredMonthlyIncome").asLong(), p.get("score").asInt(),
        p.get("band").asText(), queuedAt);
    // ON CONFLICT guards a second ScoringCompleted with a different eventId; only a new row announces ApprovalQueued.
    if (store.insertQueued(loanId, customerId, entry.amount(), entry.termMonths(), entry.purpose(),
        entry.declaredMonthlyIncome(), entry.score(), entry.band(), queuedAt, event.traceId()) == 1) {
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
