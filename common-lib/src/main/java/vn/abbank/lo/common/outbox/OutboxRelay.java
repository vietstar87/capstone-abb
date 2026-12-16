package vn.abbank.lo.common.outbox;

import com.fasterxml.jackson.core.type.TypeReference;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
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

  private final OutboxEventRepository repository;
  private final TransactionTemplate tx;
  private final KafkaTemplate<String, String> kafka;
  private final EnvelopeTraceContext trace;
  private final EnvelopeCodec codec;
  private final List<OutboxPublishListener> listeners;
  private final String lockName;

  public OutboxRelay(
      OutboxEventRepository repository,
      PlatformTransactionManager txm,
      KafkaTemplate<String, String> kafka,
      EnvelopeTraceContext trace,
      EnvelopeCodec codec,
      ObjectProvider<OutboxPublishListener> listeners,
      @Value("${spring.application.name}") String lockName) {
    this.repository = repository;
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
    if (!repository.tryAdvisoryXactLock(lockName)) {
      return;
    }
    List<OutboxEvent> rows = repository.findTop100BySentAtIsNullOrderBySeqAsc();
    for (OutboxEvent e : rows) {
      send(e);
    }
    Instant now = Instant.now();
    for (OutboxEvent e : rows) {
      e.markSent(now);
      OutboxPublishListener.OutboxRecord r = new OutboxPublishListener.OutboxRecord(e.getSeq(),
          e.getEventId().toString(), e.getMessageKey(), e.getTopic(), e.getEventType(), e.getPayload());
      for (OutboxPublishListener l : listeners) {
        l.afterPublished(r);
      }
    }
  }

  private void send(OutboxEvent r) {
    ProducerRecord<String, String> record = new ProducerRecord<>(r.getTopic(), r.getMessageKey(), r.getPayload());
    if (r.getHeaders() != null) {
      try {
        Map<String, String> h = codec.mapper().readValue(r.getHeaders(), new TypeReference<>() {});
        h.forEach((k, v) -> record.headers().add(k, v.getBytes(StandardCharsets.UTF_8)));
      } catch (Exception e) {
        throw new IllegalStateException("bad outbox headers for seq " + r.getSeq(), e);
      }
    }
    trace.callWithTrace(r.getTraceId(), () -> {
      try {
        return kafka.send(record).get(10, TimeUnit.SECONDS);
      } catch (Exception e) {
        throw new IllegalStateException("kafka send failed for seq " + r.getSeq(), e);
      }
    });
  }
}
