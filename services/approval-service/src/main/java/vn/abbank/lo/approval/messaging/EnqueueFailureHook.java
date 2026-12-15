package vn.abbank.lo.approval.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.kafka.DeadLetterHook;
import vn.abbank.lo.common.outbox.OutboxWriter;

/** A ScoringCompleted that cannot be queued is a signal to Loan (which alone decides FAILED), never a state here. */
@Component
public class EnqueueFailureHook implements DeadLetterHook {

  private static final Logger log = LoggerFactory.getLogger(EnqueueFailureHook.class);
  /** 1 delivery + 4 retries (research A2). */
  private static final int ATTEMPTS = 5;

  private final OutboxWriter outbox;
  private final ObjectMapper mapper = new ObjectMapper();

  public EnqueueFailureHook(OutboxWriter outbox) {
    this.outbox = outbox;
  }

  @Override
  public void onDeadLetter(ConsumerRecord<String, String> record, Optional<EventEnvelope> envelope, Throwable error) {
    if (!"scoring-results".equals(record.topic())) {
      return;
    }
    UUID loanId;
    try {
      loanId = UUID.fromString(record.key());
    } catch (RuntimeException e) {
      log.error("dead-lettered record without a loan id key, no ApprovalEnqueueFailed possible");
      return;
    }
    ObjectNode p = mapper.createObjectNode();
    p.put("loanId", loanId.toString());
    envelope.map(EventEnvelope::payload).map(n -> n.get("customerId")).filter(n -> n != null && n.isTextual())
        .ifPresent(n -> p.put("customerId", n.asText()));
    p.put("reason", error.getClass().getSimpleName());
    p.put("attempts", ATTEMPTS);
    p.put("failedAt", Instant.now().toString());
    String trace = envelope.map(EventEnvelope::traceId).orElse(UUID.randomUUID().toString().replace("-", ""));
    outbox.write(ScoringResultsConsumer.DECISIONS_TOPIC,
        EventEnvelope.of("ApprovalEnqueueFailed", loanId, "approval-service", trace, p));
  }
}
