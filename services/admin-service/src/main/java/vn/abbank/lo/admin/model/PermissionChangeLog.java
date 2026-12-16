package vn.abbank.lo.admin.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Append-only row of {@code permission_change_log}: never updatable (the database refuses UPDATE/DELETE too). */
@Entity
@Table(name = "permission_change_log")
public class PermissionChangeLog {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(nullable = false, updatable = false)
  private String actor;

  @Column(name = "target_subject", nullable = false, updatable = false)
  private String targetSubject;

  @Column(nullable = false, updatable = false)
  private String action;

  @Column(updatable = false)
  private String role;

  @Column(nullable = false, updatable = false)
  private String result;

  @Column(updatable = false)
  private String reason;

  /** Set by the database default. */
  @Column(insertable = false, updatable = false)
  private Instant at;

  protected PermissionChangeLog() {}

  public PermissionChangeLog(
      String actor, String targetSubject, String action, String role, String result, String reason) {
    this.actor = actor;
    this.targetSubject = targetSubject;
    this.action = action;
    this.role = role;
    this.result = result;
    this.reason = reason;
  }

  public Long getId() { return id; }

  public String getActor() { return actor; }

  public String getTargetSubject() { return targetSubject; }

  public String getAction() { return action; }

  public String getRole() { return role; }

  public String getResult() { return result; }

  public String getReason() { return reason; }

  public Instant getAt() { return at; }
}
