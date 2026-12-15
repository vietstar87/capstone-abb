package vn.abbank.lo.common.event;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.UUID;

/**
 * Common Kafka event envelope (contracts/events.md). One definition for the whole system (constitution VI).
 * {@code aggregateId} is the loan id and is also the Kafka message key.
 */
public record EventEnvelope(
    UUID eventId,
    String eventType,
    int version,
    Instant occurredAt,
    String traceId,
    String correlationId,
    UUID aggregateId,
    String producer,
    JsonNode payload) {

  public static EventEnvelope of(
      String eventType, UUID aggregateId, String producer, String traceId, JsonNode payload) {
    return new EventEnvelope(
        UUID.randomUUID(),
        eventType,
        1,
        Instant.now(),
        traceId,
        aggregateId.toString(),
        aggregateId,
        producer,
        payload);
  }
}
