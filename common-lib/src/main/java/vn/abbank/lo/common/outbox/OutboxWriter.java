package vn.abbank.lo.common.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import vn.abbank.lo.common.event.EnvelopeCodec;
import vn.abbank.lo.common.event.EventEnvelope;

/** Writes events to the outbox inside the business transaction (transactional outbox, constitution III). */
@Component
public class OutboxWriter {

  private final JdbcClient jdbc;
  private final EnvelopeCodec codec;

  public OutboxWriter(JdbcClient jdbc, EnvelopeCodec codec) {
    this.jdbc = jdbc;
    this.codec = codec;
  }

  /** Validates the envelope against its JSON Schema, then stores it for the relay. Key = loan id. */
  public void write(String topic, EventEnvelope envelope) {
    insert(envelope.eventId(), envelope.aggregateId().toString(), topic, envelope.eventType(),
        codec.serialize(envelope), null, envelope.traceId());
  }

  /** Stores a record byte-for-byte (dead-letter copies); the value may be invalid JSON. */
  public void writeRaw(String topic, String key, String value, Map<String, String> headers, String eventType, String traceId) {
    String headersJson;
    try {
      headersJson = headers == null || headers.isEmpty() ? null : codec.mapper().writeValueAsString(headers);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException(e);
    }
    insert(UUID.randomUUID(), key == null ? "none" : key, topic, eventType, value == null ? "" : value, headersJson, traceId);
  }

  private void insert(UUID eventId, String key, String topic, String eventType, String payload, String headers, String traceId) {
    jdbc.sql("INSERT INTO outbox_event(event_id, message_key, topic, event_type, payload, headers, trace_id) "
            + "VALUES (:id, :key, :topic, :type, :payload, :headers, :trace)")
        .param("id", eventId).param("key", key).param("topic", topic).param("type", eventType)
        .param("payload", payload).param("headers", headers).param("trace", traceId).update();
  }
}
