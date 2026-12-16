package vn.abbank.lo.disbursement.repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import vn.abbank.lo.disbursement.model.DisbursementView;

@Repository
public class DisbursementReadRepository {

  public static final String LABEL = "Giải ngân giả lập (SIMULATED), không có chuyển tiền thật";

  private final JdbcClient jdbc;

  public DisbursementReadRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  public Optional<DisbursementView> find(UUID loanId) {
    return jdbc.sql("SELECT d.id, d.loan_id, d.customer_id, d.amount, d.status, d.failure_reason, d.simulated, "
            + "c.compensated_at, d.created_at, d.updated_at FROM disbursement d "
            + "LEFT JOIN disbursement_compensation c ON c.loan_id = d.loan_id WHERE d.loan_id = :l")
        .param("l", loanId)
        .query((rs, n) -> new DisbursementView(rs.getObject("id", UUID.class), rs.getObject("loan_id", UUID.class),
            rs.getObject("customer_id", UUID.class), rs.getLong("amount"), rs.getString("status"),
            rs.getString("failure_reason"), rs.getBoolean("simulated"), LABEL,
            instant(rs.getObject("compensated_at", OffsetDateTime.class)),
            instant(rs.getObject("created_at", OffsetDateTime.class)),
            instant(rs.getObject("updated_at", OffsetDateTime.class))))
        .optional();
  }

  private static Instant instant(OffsetDateTime t) {
    return t == null ? null : t.toInstant();
  }
}
