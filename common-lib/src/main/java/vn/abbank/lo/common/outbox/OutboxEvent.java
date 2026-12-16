package vn.abbank.lo.common.outbox;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Row of the transactional outbox ({@code outbox_event}); written with the business change, sent by {@link OutboxRelay}. */
@Entity
@Table(name = "outbox_event")
public class OutboxEvent {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long seq;

  @Column(name = "event_id", nullable = false, updatable = false)
  private UUID eventId;

  @Column(name = "message_key", nullable = false, updatable = false)
  private String messageKey;

  @Column(nullable = false, updatable = false)
  private String topic;

  @Column(name = "event_type", updatable = false)
  private String eventType;

  @Column(nullable = false, updatable = false, columnDefinition = "text")
  private String payload;

  @Column(updatable = false, columnDefinition = "text")
  private String headers;

  @Column(name = "trace_id", updatable = false)
  private String traceId;

  /** Set by the database default. */
  @Column(name = "created_at", insertable = false, updatable = false)
  private Instant createdAt;

  @Column(name = "sent_at")
  private Instant sentAt;

  protected OutboxEvent() {}

  OutboxEvent(UUID eventId, String messageKey, String topic, String eventType, String payload, String headers,
      String traceId) {
    this.eventId = eventId;
    this.messageKey = messageKey;
    this.topic = topic;
    this.eventType = eventType;
    this.payload = payload;
    this.headers = headers;
    this.traceId = traceId;
  }

  public Long getSeq() { return seq; }
  public UUID getEventId() { return eventId; }
  public String getMessageKey() { return messageKey; }
  public String getTopic() { return topic; }
  public String getEventType() { return eventType; }
  public String getPayload() { return payload; }
  public String getHeaders() { return headers; }
  public String getTraceId() { return traceId; }
  public Instant getCreatedAt() { return createdAt; }
  public Instant getSentAt() { return sentAt; }

  void markSent(Instant at) { this.sentAt = at; }
}
