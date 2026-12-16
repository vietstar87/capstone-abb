package vn.abbank.lo.loan.consumer;

import java.util.Set;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.kafka.EnvelopeProcessor;
import vn.abbank.lo.loan.service.LoanTransitions;

/**
 * Disbursement* events become {@code loan_timeline_note} rows only. The loan status is never touched: disbursement
 * is a SIMULATED downstream result shown on the timeline, not a loan state.
 */
@Component
public class DisbursementsConsumer {

  static final Set<String> TYPES = Set.of("DisbursementSucceeded", "DisbursementFailed", "DisbursementCompensated");

  private final EnvelopeProcessor processor;
  private final JdbcClient jdbc;
  private final LoanTransitions transitions;
  private final String consumer;

  public DisbursementsConsumer(EnvelopeProcessor processor, JdbcClient jdbc, LoanTransitions transitions,
                               @Value("${spring.kafka.consumer.group-id}") String consumer) {
    this.processor = processor;
    this.jdbc = jdbc;
    this.transitions = transitions;
    this.consumer = consumer;
  }

  @KafkaListener(id = "loan-disbursements", topics = "disbursements", groupId = "${spring.kafka.consumer.group-id}", idIsGroup = false)
  public void on(ConsumerRecord<String, String> record, Acknowledgment ack) {
    processor.process(record, ack, consumer, TYPES, this::apply);
  }

  private void apply(EventEnvelope e) {
    int n = jdbc.sql("INSERT INTO loan_timeline_note(loan_id, kind) SELECT id, :k FROM loan WHERE id = :l")
        .param("k", e.eventType()).param("l", e.aggregateId()).update();
    if (n == 0) {
      transitions.reject(e.aggregateId(), e.eventId(), e.eventType(), "LOAN_NOT_FOUND");
      return;
    }
    transitions.evictAfterCommit(e.aggregateId());
  }
}
