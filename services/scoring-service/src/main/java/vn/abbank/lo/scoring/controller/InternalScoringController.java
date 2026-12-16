package vn.abbank.lo.scoring.controller;

import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import vn.abbank.lo.common.error.ApiException;
import vn.abbank.lo.scoring.service.ScoringRules;

/** Internal read-only API (BR-09: there is deliberately no public endpoint, scores never reach customers). */
@RestController
public class InternalScoringController {

  public record Assessment(UUID loanId, UUID customerId, int score, String band, int rulesetVersion,
                           Instant assessedAt, boolean simulated) {}

  public record Ruleset(int version, boolean simulated, String label, String description) {}

  private final JdbcClient jdbc;

  public InternalScoringController(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @GetMapping("/internal/assessments/{loanId}")
  public Assessment assessment(@PathVariable String loanId) {
    UUID id;
    try {
      id = UUID.fromString(loanId);
    } catch (IllegalArgumentException e) {
      throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Mã hồ sơ không hợp lệ");
    }
    return jdbc.sql("SELECT loan_id, customer_id, score, band, ruleset_version, assessed_at FROM credit_assessment WHERE loan_id = :l")
        .param("l", id)
        .query((rs, i) -> new Assessment(rs.getObject("loan_id", UUID.class), rs.getObject("customer_id", UUID.class),
            rs.getInt("score"), rs.getString("band"), rs.getInt("ruleset_version"),
            rs.getTimestamp("assessed_at").toInstant(), true))
        .optional()
        .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Chưa có đánh giá cho hồ sơ này"));
  }

  @GetMapping("/internal/ruleset")
  public Ruleset ruleset() {
    return new Ruleset(ScoringRules.RULESET_VERSION, true, ScoringRules.LABEL, ScoringRules.DESCRIPTION);
  }
}
