package vn.abbank.lo.common.outbox;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.kafka.DeadLetterHook;
import vn.abbank.lo.common.kafka.EnvelopeProcessor;
import java.util.Optional;

/** Test consumer: counts effects, can be told to fail for chosen loans, records dead-letter hook calls. */
@Component
public class OutboxTestListener implements DeadLetterHook {

  public static final AtomicInteger EFFECTS = new AtomicInteger();
  public static final AtomicInteger ATTEMPTS = new AtomicInteger();
  public static final AtomicInteger HOOK_CALLS = new AtomicInteger();
  /** Records seen per Kafka record key (counted before any parsing), to assert on one specific message. */
  public static final java.util.Map<String, AtomicInteger> RECORDS_BY_KEY = new ConcurrentHashMap<>();
  /** Handler invocations per consumer group and Kafka record key (cached Spring contexts of other ITs share this JVM). */
  public static final java.util.Map<String, AtomicInteger> HANDLED_BY_KEY = new ConcurrentHashMap<>();
  /** Business effects per consumer group and Kafka record key (same reason as {@link #HANDLED_BY_KEY}). */
  public static final java.util.Map<String, AtomicInteger> EFFECTS_BY_KEY = new ConcurrentHashMap<>();
  public static final Set<UUID> FAIL_FOR = ConcurrentHashMap.newKeySet();

  /** Artificial handler duration, to hold a message in flight (graceful shutdown test). */
  public static volatile long DELAY_MS = 0;
  /** When set, the delay applies only to this aggregate id (replayed older records drain instantly). */
  public static volatile UUID DELAY_ONLY_FOR = null;

  private final EnvelopeProcessor processor;
  private final String group;

  public OutboxTestListener(EnvelopeProcessor processor,
      @org.springframework.beans.factory.annotation.Value("${spring.kafka.consumer.group-id}") String group) {
    this.processor = processor;
    this.group = group;
  }

  @KafkaListener(id = "common-test-listener", groupId = "${spring.kafka.consumer.group-id}", idIsGroup = false, topics = "loan-applications")
  public void on(ConsumerRecord<String, String> record, Acknowledgment ack) {
    RECORDS_BY_KEY.computeIfAbsent(String.valueOf(record.key()), k -> new AtomicInteger()).incrementAndGet();
    processor.process(record, ack, group, Set.of("LoanSubmitted"), (EventEnvelope e) -> {
      ATTEMPTS.incrementAndGet();
      HANDLED_BY_KEY.computeIfAbsent(group + "|" + record.key(), k -> new AtomicInteger()).incrementAndGet();
      if (DELAY_MS > 0 && (DELAY_ONLY_FOR == null || DELAY_ONLY_FOR.equals(e.aggregateId()))) {
        try {
          Thread.sleep(DELAY_MS);
        } catch (InterruptedException ie) {
          Thread.currentThread().interrupt();
        }
      }
      if (FAIL_FOR.contains(e.aggregateId())) {
        throw new IllegalStateException("boom");
      }
      EFFECTS.incrementAndGet();
      EFFECTS_BY_KEY.computeIfAbsent(group + "|" + record.key(), k -> new AtomicInteger()).incrementAndGet();
    });
  }

  /** Effects produced by this context's own consumer group for one record key. */
  public int effectsFor(String key) {
    AtomicInteger n = EFFECTS_BY_KEY.get(group + "|" + key);
    return n == null ? 0 : n.get();
  }

  @Override
  public void onDeadLetter(ConsumerRecord<String, String> record, Optional<EventEnvelope> envelope, Throwable error) {
    HOOK_CALLS.incrementAndGet();
  }

  public static void reset() {
    EFFECTS.set(0);
    ATTEMPTS.set(0);
    HOOK_CALLS.set(0);
    FAIL_FOR.clear();
    RECORDS_BY_KEY.clear();
    HANDLED_BY_KEY.clear();
    EFFECTS_BY_KEY.clear();
    DELAY_MS = 0;
    DELAY_ONLY_FOR = null;
  }
}
