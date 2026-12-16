package vn.abbank.lo.scoring.model;

import java.time.Instant;
import java.util.UUID;

public record Assessment(UUID loanId, UUID customerId, int score, String band, int rulesetVersion,
                         Instant assessedAt, boolean simulated) {}
