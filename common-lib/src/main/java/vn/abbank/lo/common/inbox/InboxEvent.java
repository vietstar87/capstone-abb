package vn.abbank.lo.common.inbox;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;

/** Row of the idempotent-consumer inbox ({@code inbox_event}); key = (event id, consumer name). */
@Entity
@Table(name = "inbox_event")
@IdClass(InboxEvent.Key.class)
public class InboxEvent {

  @Id
  @Column(name = "event_id")
  private String eventId;

  @Id
  private String consumer;

  @Column(nullable = false)
  private String outcome;

  @Column(name = "processed_at", insertable = false, updatable = false)
  private Instant processedAt;

  protected InboxEvent() {}

  public String getEventId() { return eventId; }
  public String getConsumer() { return consumer; }
  public String getOutcome() { return outcome; }
  public Instant getProcessedAt() { return processedAt; }

  public static class Key implements Serializable {
    private String eventId;
    private String consumer;

    public Key() {}

    public Key(String eventId, String consumer) {
      this.eventId = eventId;
      this.consumer = consumer;
    }

    @Override
    public boolean equals(Object o) {
      return o instanceof Key k && Objects.equals(eventId, k.eventId) && Objects.equals(consumer, k.consumer);
    }

    @Override
    public int hashCode() {
      return Objects.hash(eventId, consumer);
    }
  }
}
