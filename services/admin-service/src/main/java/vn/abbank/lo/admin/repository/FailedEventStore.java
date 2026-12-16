package vn.abbank.lo.admin.repository;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import vn.abbank.lo.admin.dto.FailedEventView;
import vn.abbank.lo.admin.dto.ReplayLogEntry;

/** {@code failed_event} (what the four .DLT topics hold) and the append-only {@code replay_log}. */
@Repository
public class FailedEventStore {

  /** What a replay needs: the original bytes, key and headers, plus who dead-lettered it. */
  public record Replayable(
      long id, String topic, UUID eventId, UUID loanId, String eventType, String consumerGroup, String rawValue,
      String messageKey, String headersJson, String traceId) {}

  private final JdbcClient jdbc;
  private final ObjectMapper mapper;

  public FailedEventStore(JdbcClient jdbc, ObjectMapper mapper) {
    this.jdbc = jdbc;
    this.mapper = mapper;
  }

  /** Idempotent on the DLT record coordinates, so a redelivered DLT record adds nothing. */
  public boolean insert(
      String topic, int partition, long offset, UUID eventId, UUID loanId, String eventType, String consumerGroup,
      String payloadJson, String rawValue, String messageKey, String headersJson, String exception) {
    return jdbc.sql("INSERT INTO failed_event(topic, partition, kafka_offset, event_id, loan_id, event_type, "
            + "consumer_group, payload, raw_value, message_key, headers, exception) "
            + "VALUES (:topic, :partition, :offset, :eventId, :loanId, :eventType, :group, CAST(:payload AS jsonb), "
            + ":raw, :key, :headers, :exception) ON CONFLICT (topic, partition, kafka_offset) DO NOTHING")
        .param("topic", topic).param("partition", partition).param("offset", offset).param("eventId", eventId)
        .param("loanId", loanId).param("eventType", eventType).param("group", consumerGroup)
        .param("payload", payloadJson).param("raw", rawValue).param("key", messageKey).param("headers", headersJson)
        .param("exception", exception).update() == 1;
  }

  public List<FailedEventView> newestFirst(int limit) {
    return jdbc.sql("SELECT id, topic, partition, kafka_offset, event_id, loan_id, event_type, consumer_group, "
            + "payload::text AS payload, exception, seen_at FROM failed_event ORDER BY id DESC LIMIT " + limit)
        .query((rs, i) -> new FailedEventView(rs.getLong("id"), rs.getString("topic"), rs.getInt("partition"),
            rs.getLong("kafka_offset"), rs.getObject("event_id", UUID.class), rs.getObject("loan_id", UUID.class),
            rs.getString("event_type"), rs.getString("consumer_group"), json(rs.getString("payload")),
            rs.getString("exception"), rs.getObject("seen_at", OffsetDateTime.class).toInstant())).list();
  }

  public Optional<Replayable> find(long id) {
    return jdbc.sql("SELECT id, topic, event_id, loan_id, event_type, consumer_group, raw_value, message_key, headers, "
            + "payload->>'traceId' AS trace_id FROM failed_event WHERE id = :id")
        .param("id", id)
        .query((rs, i) -> new Replayable(rs.getLong("id"), rs.getString("topic"), rs.getObject("event_id", UUID.class),
            rs.getObject("loan_id", UUID.class), rs.getString("event_type"), rs.getString("consumer_group"),
            rs.getString("raw_value"), rs.getString("message_key"), rs.getString("headers"), rs.getString("trace_id")))
        .optional();
  }

  public ReplayLogEntry appendReplayLog(String actor, long failedEventId, UUID loanId, String result, String reason) {
    return jdbc.sql("INSERT INTO replay_log(actor, failed_event_id, loan_id, result, reason) "
            + "VALUES (:actor, :fe, :loan, :result, :reason) RETURNING id, actor, failed_event_id, loan_id, result, reason, at")
        .param("actor", actor).param("fe", failedEventId).param("loan", loanId).param("result", result)
        .param("reason", reason).query(FailedEventStore::replayEntry).single();
  }

  public List<ReplayLogEntry> replayLogNewestFirst(int limit) {
    return jdbc.sql("SELECT id, actor, failed_event_id, loan_id, result, reason, at FROM replay_log "
        + "ORDER BY id DESC LIMIT " + limit).query(FailedEventStore::replayEntry).list();
  }

  private static ReplayLogEntry replayEntry(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
    return new ReplayLogEntry(rs.getLong("id"), rs.getString("actor"), rs.getLong("failed_event_id"),
        rs.getObject("loan_id", UUID.class), rs.getString("result"), rs.getString("reason"),
        rs.getObject("at", OffsetDateTime.class).toInstant());
  }

  private JsonNode json(String text) {
    try {
      return mapper.readTree(text);
    } catch (Exception e) {
      throw new IllegalStateException("stored payload is not JSON", e);
    }
  }
}
