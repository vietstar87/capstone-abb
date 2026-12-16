package vn.abbank.lo.disbursement.controller;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.abbank.lo.common.error.ApiException;

/** Reads only. Disbursement is SIMULATED; every view says so. */
@RestController
public class DisbursementController {

  public record DisbursementView(
      UUID id, UUID loanId, UUID customerId, long amount, String status, String failureReason, boolean simulated,
      String label, Instant compensatedAt, Instant createdAt, Instant updatedAt) {}

  static final String LABEL = "Giải ngân giả lập (SIMULATED), không có chuyển tiền thật";

  private final JdbcClient jdbc;

  public DisbursementController(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /** 404 (not 403) when the loan is not the caller's, so existence is not leaked (BR-08). */
  @GetMapping("/api/v1/disbursements")
  @PreAuthorize("hasRole('CUSTOMER')")
  public DisbursementView mine(@AuthenticationPrincipal Jwt jwt, @RequestParam UUID loanId) {
    UUID me = UUID.fromString(jwt.getSubject());
    return find(loanId).filter(v -> v.customerId().equals(me)).orElseThrow(DisbursementController::notFound);
  }

  @GetMapping("/internal/disbursements/{loanId}")
  public DisbursementView internal(@PathVariable UUID loanId) {
    return find(loanId).orElseThrow(DisbursementController::notFound);
  }

  private Optional<DisbursementView> find(UUID loanId) {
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

  private static ApiException notFound() {
    return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy bản ghi giải ngân");
  }
}
