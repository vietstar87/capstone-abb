package vn.abbank.lo.customer.repository;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Plain SQL: the JIT upsert is {@code INSERT ... ON CONFLICT}, which has no JPA equivalent (data-model.md customer.id). */
@Repository
public class CustomerRepository {

  public record CustomerRow(UUID id, String fullName, String email, String phone, boolean active) {}

  private final JdbcClient jdbc;

  public CustomerRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /** Creates the row on first sight, otherwise refreshes name/email/phone and {@code active} from Keycloak. */
  public CustomerRow upsert(UUID id, String fullName, String email, String phone, boolean active) {
    return jdbc.sql("""
            INSERT INTO customer (id, full_name, email, phone, active)
            VALUES (:id, :fullName, :email, :phone, :active)
            ON CONFLICT (id) DO UPDATE SET
              full_name = EXCLUDED.full_name, email = EXCLUDED.email, phone = EXCLUDED.phone,
              active = EXCLUDED.active, updated_at = now()
            RETURNING id, full_name, email, phone, active
            """)
        .param("id", id).param("fullName", fullName).param("email", email)
        .param("phone", phone).param("active", active)
        .query((rs, i) -> new CustomerRow(rs.getObject("id", UUID.class), rs.getString("full_name"),
            rs.getString("email"), rs.getString("phone"), rs.getBoolean("active")))
        .single();
  }
}
