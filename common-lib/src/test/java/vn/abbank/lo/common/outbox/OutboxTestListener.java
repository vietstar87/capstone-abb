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
  public static final Set<UUID> FAIL_FOR = ConcurrentHashMap.newKeySet();

  private final EnvelopeProcessor processor;

  public OutboxTestListener(EnvelopeProcessor processor) {
    this.processor = processor;
  }

  @KafkaListener(id = "common-test-listener", topics = "loan-applications")
  public void on(ConsumerRecord<String, String> record, Acknowledgment ack) {
    processor.process(record, ack, "common-test", Set.of("LoanSubmitted"), (EventEnvelope e) -> {
      ATTEMPTS.incrementAndGet();
      if (FAIL_FOR.contains(e.aggregateId())) {
        throw new IllegalStateException("boom");
      }
      EFFECTS.incrementAndGet();
    });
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
  }
}
