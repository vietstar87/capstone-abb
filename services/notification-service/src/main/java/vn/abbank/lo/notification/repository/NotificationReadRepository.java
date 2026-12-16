package vn.abbank.lo.notification.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import vn.abbank.lo.notification.model.NotificationView;

@Repository
public class NotificationReadRepository {

  private static final String COLUMNS = "id, loan_id, type, content, simulated, created_at, read_at";

  private final JdbcClient jdbc;

  public NotificationReadRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  public List<NotificationView> byCustomer(UUID customerId) {
    return jdbc.sql("SELECT " + COLUMNS + " FROM notification WHERE customer_id = :c ORDER BY created_at DESC, id")
        .param("c", customerId).query(NotificationReadRepository::view).list();
  }

  public long unreadCount(UUID customerId) {
    return jdbc.sql("SELECT count(*) FROM notification WHERE customer_id = :c AND read_at IS NULL")
        .param("c", customerId).query(Long.class).single();
  }

  /** Repeating keeps the first read time. Empty when the notification is not the customer's. */
  public Optional<NotificationView> markRead(UUID id, UUID customerId) {
    return jdbc.sql("UPDATE notification SET read_at = COALESCE(read_at, now()) WHERE id = :id AND customer_id = :c "
            + "RETURNING " + COLUMNS)
        .param("id", id).param("c", customerId).query(NotificationReadRepository::view).optional();
  }

  public List<NotificationView> byLoan(UUID loanId) {
    return jdbc.sql("SELECT " + COLUMNS + " FROM notification WHERE loan_id = :l ORDER BY created_at, id")
        .param("l", loanId).query(NotificationReadRepository::view).list();
  }

  private static NotificationView view(ResultSet rs, int n) throws SQLException {
    OffsetDateTime read = rs.getObject("read_at", OffsetDateTime.class);
    return new NotificationView(rs.getObject("id", UUID.class), rs.getObject("loan_id", UUID.class),
        rs.getString("type"), rs.getString("content"), rs.getBoolean("simulated"),
        rs.getObject("created_at", OffsetDateTime.class).toInstant(), read == null ? null : read.toInstant());
  }
}
