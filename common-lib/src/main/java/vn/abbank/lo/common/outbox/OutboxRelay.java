package vn.abbank.lo.common.outbox;

import com.fasterxml.jackson.core.type.TypeReference;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.abbank.lo.common.event.EnvelopeCodec;
import vn.abbank.lo.common.observability.EnvelopeTraceContext;

/**
 * Polls the outbox every <=300ms. Each batch runs in one transaction holding {@code pg_try_advisory_xact_lock}
 * so only one instance per service relays at a time and record order (by seq) is kept per loan. A duplicate send
 * after a crash is absorbed by consumers' inbox.
 */
@Component
@ConditionalOnProperty(name = "lo.outbox.enabled", havingValue = "true", matchIfMissing = true)
public class OutboxRelay {

  private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
  private static final int BATCH = 100;

  private final JdbcClient jdbc;
  private final TransactionTemplate tx;
  private final KafkaTemplate<String, String> kafka;
  private final EnvelopeTraceContext trace;
  private final EnvelopeCodec codec;
  private final List<OutboxPublishListener> listeners;
  private final String lockName;

  public OutboxRelay(
      JdbcClient jdbc,
      PlatformTransactionManager txm,
      KafkaTemplate<String, String> kafka,
      EnvelopeTraceContext trace,
      EnvelopeCodec codec,
      ObjectProvider<OutboxPublishListener> listeners,
      @Value("${spring.application.name}") String lockName) {
    this.jdbc = jdbc;
    this.tx = new TransactionTemplate(txm);
    this.kafka = kafka;
    this.trace = trace;
    this.codec = codec;
    this.listeners = listeners.orderedStream().toList();
    this.lockName = lockName;
  }

  @Scheduled(fixedDelayString = "${lo.outbox.poll-ms:300}")
  public void relay() {
    try {
      tx.executeWithoutResult(status -> relayBatch());
    } catch (RuntimeException e) {
      log.warn("outbox relay will retry: {}", e.toString());
    }
  }

  void relayBatch() {
    Boolean leader = jdbc.sql("SELECT pg_try_advisory_xact_lock(hashtext(:n))").param("n", lockName)
        .query(Boolean.class).single();
    if (!Boolean.TRUE.equals(leader)) {
      return;
    }
    List<OutboxPublishListener.OutboxRecord> rows = jdbc.sql(
            "SELECT seq, event_id::text AS event_id, message_key, topic, event_type, payload, headers, trace_id "
                + "FROM outbox_event WHERE sent_at IS NULL ORDER BY seq LIMIT " + BATCH)
        .query((rs, i) -> new Row(rs.getLong("seq"), rs.getString("event_id"), rs.getString("message_key"),
            rs.getString("topic"), rs.getString("event_type"), rs.getString("payload"), rs.getString("headers"),
            rs.getString("trace_id")))
        .list().stream().map(r -> {
          send(r);
          return r.toRecord();
        }).toList();
    for (OutboxPublishListener.OutboxRecord r : rows) {
      jdbc.sql("UPDATE outbox_event SET sent_at = now() WHERE seq = :s AND sent_at IS NULL").param("s", r.seq()).update();
      for (OutboxPublishListener l : listeners) {
        l.afterPublished(r);
      }
    }
  }

  private void send(Row r) {
    ProducerRecord<String, String> record = new ProducerRecord<>(r.topic(), r.key(), r.payload());
    if (r.headers() != null) {
      try {
        Map<String, String> h = codec.mapper().readValue(r.headers(), new TypeReference<>() {});
        h.forEach((k, v) -> record.headers().add(k, v.getBytes(StandardCharsets.UTF_8)));
      } catch (Exception e) {
        throw new IllegalStateException("bad outbox headers for seq " + r.seq(), e);
      }
    }
    trace.callWithTrace(r.traceId(), () -> {
      try {
        return kafka.send(record).get(10, TimeUnit.SECONDS);
      } catch (Exception e) {
        throw new IllegalStateException("kafka send failed for seq " + r.seq(), e);
      }
    });
  }

  private record Row(long seq, String eventId, String key, String topic, String eventType, String payload,
                     String headers, String traceId) {
    OutboxPublishListener.OutboxRecord toRecord() {
      return new OutboxPublishListener.OutboxRecord(seq, eventId, key, topic, eventType, payload);
    }
  }
}
