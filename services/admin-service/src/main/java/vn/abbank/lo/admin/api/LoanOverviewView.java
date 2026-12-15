package vn.abbank.lo.admin.api;

import java.time.Instant;
import java.util.UUID;

/** One row of {@code GET /api/v1/admin/loans} (contracts/openapi/admin-service.yaml, LoanOverview). */
public record LoanOverviewView(
    UUID loanId, UUID customerId, Long amount, Integer termMonths, String status, Integer score, String band,
    String decidedBy, String failureClaim, Instant createdAt, Instant updatedAt) {}
