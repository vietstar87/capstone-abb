package vn.abbank.lo.customer.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Just-in-time copy of a Keycloak user; {@code id} is the Keycloak {@code sub} (data-model.md customer.id). */
@Entity
@Table(name = "customer")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Customer {

  @Id
  @Getter
  private UUID id;

  @Column(name = "full_name", nullable = false)
  @Getter
  private String fullName;

  @Getter
  private String email;

  @Getter
  private String phone;

  @Column(nullable = false)
  @Getter
  private boolean active;

  @Column(name = "created_at", insertable = false, updatable = false)
  private Instant createdAt;

  @Column(name = "updated_at", insertable = false, updatable = false)
  private Instant updatedAt;

}
