package vn.abbank.lo.disbursement.model;

import java.time.Instant;
import java.util.UUID;

public record DisbursementView(
    UUID id, UUID loanId, UUID customerId, long amount, String status, String failureReason, boolean simulated,
    String label, Instant compensatedAt, Instant createdAt, Instant updatedAt) {}
