package vn.abbank.lo.admin.dto;

import java.time.Instant;
import java.util.UUID;

public record ReplayLogEntry(
    long id, String actor, long failedEventId, UUID loanId, String result, String reason, Instant at) {}
