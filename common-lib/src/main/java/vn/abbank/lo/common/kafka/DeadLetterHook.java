package vn.abbank.lo.common.kafka;

import java.util.Optional;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import vn.abbank.lo.common.event.EventEnvelope;

/**
 * Service-specific step of the atomic dead-letter recoverer. Runs inside the recoverer's single DB transaction
 * (research B3b): e.g. Credit Scoring writes {@code scoring_failure} and outbox {@code ScoringFailed}.
 */
public interface DeadLetterHook {
  /** @param envelope empty when the record could not be parsed; the loan id is always the record key. */
  void onDeadLetter(ConsumerRecord<String, String> record, Optional<EventEnvelope> envelope, Throwable error);
}
