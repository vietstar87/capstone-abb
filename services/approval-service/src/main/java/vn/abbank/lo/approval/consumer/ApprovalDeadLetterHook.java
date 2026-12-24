package vn.abbank.lo.approval.consumer;

import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.stereotype.Component;
import vn.abbank.lo.approval.service.EnqueueFailureService;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.kafka.DeadLetterHook;

/** Runs inside the atomic recoverer transaction; the rules live in {@link EnqueueFailureService}. */
@Component
@RequiredArgsConstructor
public class ApprovalDeadLetterHook implements DeadLetterHook {

  private final EnqueueFailureService failures;

  @Override
  public void onDeadLetter(ConsumerRecord<String, String> record, Optional<EventEnvelope> envelope, Throwable error) {
    failures.record(record, envelope, error);
  }
}
