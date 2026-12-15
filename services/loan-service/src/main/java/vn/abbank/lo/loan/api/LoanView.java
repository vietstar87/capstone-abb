package vn.abbank.lo.loan.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Public loan representation. Deliberately has no score field (BR-09). */
public record LoanView(
    UUID id,
    UUID customerId,
    long amount,
    int termMonths,
    String purpose,
    long declaredMonthlyIncome,
    String currency,
    String status,
    Instant createdAt,
    Instant updatedAt,
    Instant closedAt,
    List<HistoryEntry> history,
    List<TimelineNote> timeline) {

  public record HistoryEntry(String fromStatus, String toStatus, Instant occurredAt) {}

  public record TimelineNote(String kind, Instant occurredAt) {}
}
