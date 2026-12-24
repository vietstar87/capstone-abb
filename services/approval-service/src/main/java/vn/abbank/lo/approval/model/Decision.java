package vn.abbank.lo.approval.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.UUID;

/** A recorded decision; {@code internal_note} never appears here. */
public record Decision(
    UUID loanId,
    String outcome,
    @JsonInclude(JsonInclude.Include.ALWAYS) String reasonCode,
    UUID decidedBy,
    Instant decidedAt) {}
