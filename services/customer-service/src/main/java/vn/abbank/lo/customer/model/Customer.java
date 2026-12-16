package vn.abbank.lo.customer.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Just-in-time copy of a Keycloak user; {@code id} is the Keycloak {@code sub} (data-model.md customer.id). */
@Entity
@Table(name = "customer")
public class Customer {

  @Id
  private UUID id;

  @Column(name = "full_name", nullable = false)
  private String fullName;

  private String email;

  private String phone;

  @Column(nullable = false)
  private boolean active;

  @Column(name = "created_at", insertable = false, updatable = false)
  private Instant createdAt;

  @Column(name = "updated_at", insertable = false, updatable = false)
  private Instant updatedAt;

  protected Customer() {}

  public UUID getId() { return id; }

  public String getFullName() { return fullName; }

  public String getEmail() { return email; }

  public String getPhone() { return phone; }

  public boolean isActive() { return active; }
}
