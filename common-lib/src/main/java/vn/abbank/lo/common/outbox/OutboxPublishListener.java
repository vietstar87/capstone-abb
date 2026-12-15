package vn.abbank.lo.common.outbox;

/** Hook run inside the relay transaction after a record was acknowledged by Kafka (e.g. Loan PENDING to SCORING). */
public interface OutboxPublishListener {
  void afterPublished(OutboxRecord record);

  record OutboxRecord(long seq, String eventId, String key, String topic, String eventType, String payload) {}
}
