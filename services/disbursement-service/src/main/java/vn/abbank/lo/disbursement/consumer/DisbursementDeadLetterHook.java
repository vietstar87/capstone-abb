package vn.abbank.lo.disbursement.consumer;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.stereotype.Component;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.kafka.DeadLetterHook;
import vn.abbank.lo.disbursement.service.CompensationService;

/**
 * An ApprovalApproved that exhausted its retries ends as FAILED -> COMPENSATED in the recoverer's own transaction
 * (research B3b), so a disbursement that could not run never stays PROCESSING and the customer hears about it.
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class DisbursementDeadLetterHook implements DeadLetterHook {

  private final CompensationService compensation;

  @Override
  public void onDeadLetter(ConsumerRecord<String, String> record, Optional<EventEnvelope> envelope, Throwable error) {
    if (!"approval-decisions".equals(record.topic())) {
      return;
    }
    if (envelope.isEmpty()) {
      log.error("dead-lettered unparseable record {}-{}@{}: no customer or amount, cannot compensate",
          record.topic(), record.partition(), record.offset());
      return;
    }
    EventEnvelope e = envelope.get();
    if (!"ApprovalApproved".equals(e.eventType())) {
      return;
    }
    JsonNode p = e.payload();
    String reason = "Dead-lettered after retries: " + error.getClass().getSimpleName();
    compensation.compensate(UUID.fromString(p.get("loanId").asText()), UUID.fromString(p.get("customerId").asText()),
        p.get("amount").asLong(), reason, e.traceId());
  }
}
