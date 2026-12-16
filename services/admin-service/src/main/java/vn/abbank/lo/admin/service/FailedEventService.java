package vn.abbank.lo.admin.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.abbank.lo.admin.dto.FailedEventView;
import vn.abbank.lo.admin.dto.ReplayLogEntry;
import vn.abbank.lo.admin.model.FailedEvent;
import vn.abbank.lo.admin.model.ReplayLog;
import vn.abbank.lo.admin.repository.FailedEventRepository;
import vn.abbank.lo.admin.repository.ReplayLogRepository;

/**
 * Permanent failures (records of the four .DLT topics). The record coordinates are unique, so a redelivery is a
 * no-op; poison bytes that are not JSON are stored as {@code {"raw": ..}} (and kept verbatim in {@code raw_value}
 * for replay).
 */
@Service
public class FailedEventService {

  private static final Logger log = LoggerFactory.getLogger(FailedEventService.class);

  /** What a replay needs: the original bytes, key and headers, plus who dead-lettered it. */
  public record Replayable(
      long id, String topic, UUID eventId, UUID loanId, String eventType, String consumerGroup, String rawValue,
      String messageKey, String headersJson, String traceId) {}

  private final FailedEventRepository failedEvents;
  private final ReplayLogRepository replayLog;
  private final ObjectMapper mapper;

  public FailedEventService(FailedEventRepository failedEvents, ReplayLogRepository replayLog, ObjectMapper mapper) {
    this.failedEvents = failedEvents;
    this.replayLog = replayLog;
    this.mapper = mapper;
  }

  public List<FailedEventView> newestFirst() {
    return failedEvents.findAllByOrderByIdDesc(PageRequest.of(0, 500)).stream()
        .map(e -> new FailedEventView(e.getId(), e.getTopic(), e.getKafkaPartition(), e.getKafkaOffset(),
            e.getEventId(), e.getLoanId(), e.getEventType(), e.getConsumerGroup(), json(e.getPayload()),
            e.getException(), e.getSeenAt()))
        .toList();
  }

  public List<ReplayLogEntry> replayLogNewestFirst() {
    return replayLog.findAllByOrderByIdDesc(PageRequest.of(0, 500)).stream().map(FailedEventService::entry).toList();
  }

  public Optional<Replayable> find(long id) {
    return failedEvents.findById(id).map(e -> new Replayable(e.getId(), e.getTopic(), e.getEventId(), e.getLoanId(),
        e.getEventType(), e.getConsumerGroup(), e.getRawValue(), e.getMessageKey(), e.getHeaders(),
        traceId(e.getPayload())));
  }

  /** Joins the caller's transaction so the log row commits with the replay publication. */
  @Transactional
  public ReplayLogEntry appendReplayLog(String actor, long failedEventId, UUID loanId, String result, String reason) {
    return entry(replayLog.saveAndFlush(new ReplayLog(actor, failedEventId, loanId, result, reason)));
  }

  @Transactional
  public void ingest(ConsumerRecord<String, String> record) throws JsonProcessingException {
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
    int inserted = failedEvents.insertIgnoringDuplicate(record.topic(), record.partition(), record.offset(), eventId,
        loanId, eventType, group, mapper.writeValueAsString(display), raw, record.key(),
        passthrough.isEmpty() ? null : mapper.writeValueAsString(passthrough), exception);
    if (inserted == 0) {
      warnOnCollision(record, eventId);
    }
  }

  /**
   * A conflict is normally a redelivery of the same DLT record. If the stored row carries another event, the
   * coordinates were reused (e.g. the topic was recreated) and the new failure was NOT stored: say so loudly.
   */
  private void warnOnCollision(ConsumerRecord<String, String> record, UUID eventId) {
    failedEvents.findByTopicAndKafkaPartitionAndKafkaOffset(record.topic(), record.partition(), record.offset())
        .filter(stored -> !Objects.equals(stored.getEventId(), eventId)
            || !Objects.equals(stored.getMessageKey(), record.key()))
        .ifPresent(stored -> log.warn(
            "DLT record {}-{}@{} collides with failed_event {} that holds another event (stored eventId={} key={}, "
                + "incoming eventId={} key={}); the incoming failure was not stored",
            record.topic(), record.partition(), record.offset(), stored.getId(), stored.getEventId(),
            stored.getMessageKey(), eventId, record.key()));
  }

  private static ReplayLogEntry entry(ReplayLog r) {
    return new ReplayLogEntry(r.getId(), r.getActor(), r.getFailedEventId(), r.getLoanId(), r.getResult(),
        r.getReason(), r.getAt());
  }

  private JsonNode json(String text) {
    try {
      return mapper.readTree(text);
    } catch (Exception e) {
      throw new IllegalStateException("stored payload is not JSON", e);
    }
  }

  /** {@code payload->>'traceId'}: null when absent or not a plain value. */
  private String traceId(String payload) {
    JsonNode t = json(payload).get("traceId");
    return t == null || t.isNull() || t.isContainerNode() ? null : t.asText();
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
