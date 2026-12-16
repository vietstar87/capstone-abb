package vn.abbank.lo.admin.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.ColumnTransformer;

/**
 * Row of {@code failed_event}: one record of a {@code .DLT} topic. Written only by the idempotent native insert of
 * {@code FailedEventRepository}; read here.
 */
@Entity
@Table(name = "failed_event")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class FailedEvent {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(nullable = false, updatable = false)
  private String topic;

  @Column(name = "partition", nullable = false, updatable = false)
  private int kafkaPartition;

  @Column(name = "kafka_offset", nullable = false, updatable = false)
  private long kafkaOffset;

  @Column(name = "event_id", updatable = false)
  private UUID eventId;

  @Column(name = "loan_id", updatable = false)
  private UUID loanId;

  @Column(name = "event_type", updatable = false)
  private String eventType;

  @Column(name = "consumer_group", nullable = false, updatable = false)
  private String consumerGroup;

  /** jsonb, handled as its text form. */
  @Column(nullable = false, updatable = false, columnDefinition = "jsonb")
  @ColumnTransformer(read = "payload::text", write = "CAST(? AS jsonb)")
  private String payload;

  @Column(name = "raw_value", nullable = false, updatable = false, columnDefinition = "text")
  private String rawValue;

  @Column(name = "message_key", updatable = false)
  private String messageKey;

  @Column(updatable = false, columnDefinition = "text")
  private String headers;

  @Column(nullable = false, updatable = false, columnDefinition = "text")
  private String exception;

  /** Set by the database default. */
  @Column(name = "seen_at", insertable = false, updatable = false)
  private Instant seenAt;

}
