package vn.abbank.lo.admin.dto;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.UUID;

/** {@code partition}/{@code offset} are the coordinates of the record inside the {@code .DLT} topic. */
public record FailedEventView(
    long id, String topic, int partition, long offset, UUID eventId, UUID loanId, String eventType,
    String consumerGroup, JsonNode payload, String exception, Instant seenAt) {}
