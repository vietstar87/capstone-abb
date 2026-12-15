package vn.abbank.lo.common.kafka;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.listener.ConsumerRecordRecoverer;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.abbank.lo.common.event.EnvelopeCodec;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.inbox.InboxService;
import vn.abbank.lo.common.outbox.OutboxWriter;

/**
 * Atomic dead-letter recoverer (research B3b). One DB transaction: inbox {@code DEAD_LETTERED} (ON CONFLICT DO
 * NOTHING; 0 rows means a previous attempt already finished, so only ack), service hooks, and an outbox copy of
 * the failed record bound for {@code <source topic>.DLT} keeping key, bytes and headers. The relay publishes the
 * DLT copy, so there is no crash window between "DLT sent" and "failure recorded".
 */
@Component
public class AtomicDeadLetterRecoverer implements ConsumerRecordRecoverer {

  private static final Logger log = LoggerFactory.getLogger(AtomicDeadLetterRecoverer.class);

  private final TransactionTemplate tx;
  private final InboxService inbox;
  private final OutboxWriter outbox;
  private final EnvelopeCodec codec;
  private final List<DeadLetterHook> hooks;
  private final String consumerGroup;

  public AtomicDeadLetterRecoverer(
      PlatformTransactionManager txm,
      InboxService inbox,
      OutboxWriter outbox,
      EnvelopeCodec codec,
      ObjectProvider<DeadLetterHook> hooks,
      @Value("${spring.kafka.consumer.group-id:${spring.application.name}}") String consumerGroup) {
    this.tx = new TransactionTemplate(txm);
    this.inbox = inbox;
    this.outbox = outbox;
    this.codec = codec;
    this.hooks = hooks.orderedStream().toList();
    this.consumerGroup = consumerGroup;
  }

  @Override
  public void accept(ConsumerRecord<?, ?> raw, Exception error) {
    @SuppressWarnings("unchecked")
    ConsumerRecord<String, String> record = (ConsumerRecord<String, String>) raw;
    Throwable cause = error.getCause() != null ? error.getCause() : error;
    Optional<EventEnvelope> envelope = tryParse(record.value());
    String eventId = envelope.map(e -> e.eventId().toString())
        .orElseGet(() -> fallbackEventId(record));
    tx.executeWithoutResult(status -> {
      if (!inbox.markDeadLettered(eventId, consumerGroup)) {
        log.info("record {} already dead-lettered, skipping", eventId);
        return;
      }
      for (DeadLetterHook hook : hooks) {
        hook.onDeadLetter(record, envelope, cause);
      }
      Map<String, String> headers = new LinkedHashMap<>();
      for (Header h : record.headers()) {
        if (h.value() != null && !h.key().startsWith("x-") && !h.key().startsWith("traceparent")) {
          headers.put(h.key(), new String(h.value(), StandardCharsets.UTF_8));
        }
      }
      headers.put("x-consumer-group", consumerGroup);
      headers.put("x-exception", truncate(cause.getClass().getSimpleName() + ": " + cause.getMessage()));
      outbox.writeRaw(record.topic() + ".DLT", record.key(), record.value(), headers,
          envelope.map(EventEnvelope::eventType).orElse(null), envelope.map(EventEnvelope::traceId).orElse(null));
      log.warn("dead-lettered {} from {} ({})", eventId, record.topic(), cause.toString());
    });
  }

  private Optional<EventEnvelope> tryParse(String value) {
    try {
      return Optional.of(codec.parse(value));
    } catch (RuntimeException e) {
      // Fall back to whatever eventId/eventType can be read so the DLT row is still identifiable.
      return Optional.empty();
    }
  }

  private String fallbackEventId(ConsumerRecord<String, String> r) {
    try {
      JsonNode tree = codec.mapper().readTree(r.value());
      if (tree != null && tree.hasNonNull("eventId")) {
        return tree.get("eventId").asText();
      }
    } catch (Exception ignored) {
      // not JSON: use the coordinates
    }
    return r.topic() + "-" + r.partition() + "-" + r.offset();
  }

  private static String truncate(String s) {
    return s.length() > 500 ? s.substring(0, 500) : s;
  }
}
