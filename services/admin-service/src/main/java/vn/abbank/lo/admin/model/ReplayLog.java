package vn.abbank.lo.admin.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

/** Append-only row of {@code replay_log}. */
@Entity
@Table(name = "replay_log")
public class ReplayLog {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(nullable = false, updatable = false)
  private String actor;

  @Column(name = "failed_event_id", nullable = false, updatable = false)
  private long failedEventId;

  @Column(name = "loan_id", updatable = false)
  private UUID loanId;

  @Column(nullable = false, updatable = false)
  private String result;

  @Column(updatable = false)
  private String reason;

  /** Set by the database default; read back right after the insert. */
  @Generated(event = EventType.INSERT)
  @Column(insertable = false, updatable = false)
  private Instant at;

  protected ReplayLog() {}

  public ReplayLog(String actor, long failedEventId, UUID loanId, String result, String reason) {
    this.actor = actor;
    this.failedEventId = failedEventId;
    this.loanId = loanId;
    this.result = result;
    this.reason = reason;
  }

  public Long getId() { return id; }

  public String getActor() { return actor; }

  public long getFailedEventId() { return failedEventId; }

  public UUID getLoanId() { return loanId; }

  public String getResult() { return result; }

  public String getReason() { return reason; }

  public Instant getAt() { return at; }
}
