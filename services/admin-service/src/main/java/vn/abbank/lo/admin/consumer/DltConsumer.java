package vn.abbank.lo.admin.consumer;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import vn.abbank.lo.admin.repository.FailedEventStore;

/**
 * Reads the four .DLT topics with its own consumer group and keeps every record in {@code failed_event}. The record
 * coordinates are unique, so a redelivery is a no-op; poison bytes that are not JSON are stored as {@code {"raw": ..}}
 * (and kept verbatim in {@code raw_value} for replay).
 */
@Component
public class DltConsumer {

  static final String GROUP = "admin-service-dlt";

  private final FailedEventStore store;
  private final ObjectMapper mapper;

  public DltConsumer(FailedEventStore store, ObjectMapper mapper) {
    this.store = store;
    this.mapper = mapper;
  }

  @KafkaListener(id = "admin-dlt", groupId = GROUP,
      topics = {"loan-applications.DLT", "scoring-results.DLT", "approval-decisions.DLT", "disbursements.DLT"})
  public void on(ConsumerRecord<String, String> record, Acknowledgment ack) throws Exception {
    String raw = record.value() == null ? "" : record.value();
    JsonNode tree = parse(raw);
    boolean json = tree != null && tree.isObject();
    ObjectNode display = json ? (ObjectNode) tree : mapper.createObjectNode().put("raw", raw);

    UUID eventId = json ? uuid(tree.get("eventId")) : null;
    UUID loanId = uuid(record.key());
    if (loanId == null && json) {
      loanId = uuid(tree.get("aggregateId"));
      if (loanId == null && tree.path("payload").isObject()) {
        loanId = uuid(tree.path("payload").get("loanId"));
      }
    }
    String eventType = json && tree.path("eventType").isTextual() ? tree.get("eventType").asText() : null;

    String group = "unknown";
    String exception = "unknown";
    Map<String, String> passthrough = new LinkedHashMap<>();
    for (Header h : record.headers()) {
      if (h.value() == null) {
        continue;
      }
      String v = new String(h.value(), StandardCharsets.UTF_8);
      switch (h.key()) {
        case "x-consumer-group" -> group = v;
        case "x-exception" -> exception = v;
        default -> {
          if (!h.key().startsWith("x-") && !h.key().startsWith("traceparent")) {
            passthrough.put(h.key(), v);
          }
        }
      }
    }
    store.insert(record.topic(), record.partition(), record.offset(), eventId, loanId, eventType, group,
        mapper.writeValueAsString(display), raw, record.key(),
        passthrough.isEmpty() ? null : mapper.writeValueAsString(passthrough), exception);
    ack.acknowledge();
  }

  private JsonNode parse(String raw) {
    try {
      return mapper.readTree(raw);
    } catch (Exception e) {
      return null;
    }
  }

  private static UUID uuid(JsonNode n) {
    return n != null && n.isTextual() ? uuid(n.asText()) : null;
  }

  private static UUID uuid(String s) {
    if (s == null) {
      return null;
    }
    try {
      return UUID.fromString(s);
    } catch (IllegalArgumentException e) {
      return null;
    }
  }
}
