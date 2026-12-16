package vn.abbank.lo.scoring.consumer;

import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.stereotype.Component;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.kafka.DeadLetterHook;
import vn.abbank.lo.scoring.service.ScoringFailureService;

/** Runs inside the atomic recoverer transaction; the rules live in {@link ScoringFailureService}. */
@Component
@RequiredArgsConstructor
public class ScoringDeadLetterHook implements DeadLetterHook {

  private final ScoringFailureService failures;

  @Override
  public void onDeadLetter(ConsumerRecord<String, String> record, Optional<EventEnvelope> envelope, Throwable error) {
    failures.record(record, envelope, error);
  }
}
