package vn.abbank.lo.approval.model;

import java.time.Instant;
import java.util.UUID;

/** Queue row as shown to officers; score and band are visible to staff only (BR-09). */
public record QueueEntry(
    UUID loanId,
    UUID customerId,
    long amount,
    int termMonths,
    String purpose,
    long declaredMonthlyIncome,
    int score,
    String band,
    Instant queuedAt) {}
