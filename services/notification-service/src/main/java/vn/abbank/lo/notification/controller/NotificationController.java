package vn.abbank.lo.notification.controller;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.abbank.lo.common.error.ApiException;

/** Customers read their own notifications (BR-08); the internal list serves BR-11 verification. */
@RestController
public class NotificationController {

  public record NotificationView(
      UUID id, UUID loanId, String type, String content, boolean simulated, Instant createdAt, Instant readAt) {}

  public record NotificationList(long unreadCount, List<NotificationView> items) {}

  private static final String COLUMNS = "id, loan_id, type, content, simulated, created_at, read_at";

  private final JdbcClient jdbc;

  public NotificationController(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @GetMapping("/api/v1/notifications")
  @PreAuthorize("hasRole('CUSTOMER')")
  public NotificationList mine(@AuthenticationPrincipal Jwt jwt) {
    UUID me = UUID.fromString(jwt.getSubject());
    List<NotificationView> items = jdbc.sql("SELECT " + COLUMNS
            + " FROM notification WHERE customer_id = :c ORDER BY created_at DESC, id")
        .param("c", me).query(NotificationController::view).list();
    long unread = jdbc.sql("SELECT count(*) FROM notification WHERE customer_id = :c AND read_at IS NULL")
        .param("c", me).query(Long.class).single();
    return new NotificationList(unread, items);
  }

  /** 404 (not 403) for someone else's notification so its existence is not leaked; repeating keeps the first read time. */
  @PostMapping("/api/v1/notifications/{id}/read")
  @PreAuthorize("hasRole('CUSTOMER')")
  public NotificationView read(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
    UUID me = UUID.fromString(jwt.getSubject());
    return jdbc.sql("UPDATE notification SET read_at = COALESCE(read_at, now()) WHERE id = :id AND customer_id = :c "
            + "RETURNING " + COLUMNS)
        .param("id", id).param("c", me).query(NotificationController::view).optional()
        .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy thông báo"));
  }

  @GetMapping("/internal/notifications")
  public List<NotificationView> byLoan(@RequestParam UUID loanId) {
    return jdbc.sql("SELECT " + COLUMNS + " FROM notification WHERE loan_id = :l ORDER BY created_at, id")
        .param("l", loanId).query(NotificationController::view).list();
  }

  private static NotificationView view(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
    OffsetDateTime read = rs.getObject("read_at", OffsetDateTime.class);
    return new NotificationView(rs.getObject("id", UUID.class), rs.getObject("loan_id", UUID.class),
        rs.getString("type"), rs.getString("content"), rs.getBoolean("simulated"),
        rs.getObject("created_at", OffsetDateTime.class).toInstant(), read == null ? null : read.toInstant());
  }
}
