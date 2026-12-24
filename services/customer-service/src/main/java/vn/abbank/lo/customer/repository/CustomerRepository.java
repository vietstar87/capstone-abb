package vn.abbank.lo.customer.repository;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import vn.abbank.lo.customer.model.Customer;

public interface CustomerRepository extends JpaRepository<Customer, UUID> {

  /**
   * Creates the row on first sight, otherwise refreshes name/email/phone and {@code active} from Keycloak.
   * Native because the JIT upsert is {@code INSERT ... ON CONFLICT ... RETURNING}, which JPQL cannot express.
   */
  @Transactional
  @Query(value = """
      INSERT INTO customer (id, full_name, email, phone, active)
      VALUES (:id, :fullName, :email, :phone, :active)
      ON CONFLICT (id) DO UPDATE SET
        full_name = EXCLUDED.full_name, email = EXCLUDED.email, phone = EXCLUDED.phone,
        active = EXCLUDED.active, updated_at = now()
      RETURNING id, full_name, email, phone, active, created_at, updated_at
      """, nativeQuery = true)
  Customer upsert(@Param("id") UUID id, @Param("fullName") String fullName, @Param("email") String email,
      @Param("phone") String phone, @Param("active") boolean active);
}
