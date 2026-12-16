package vn.abbank.lo.scoring.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import vn.abbank.lo.scoring.model.Assessment;
import vn.abbank.lo.scoring.service.AssessmentQueryService;
import vn.abbank.lo.scoring.service.ScoringRules;

/** Internal read-only API (BR-09: there is deliberately no public endpoint, scores never reach customers). */
@RestController
public class InternalScoringController {

  public record Ruleset(int version, boolean simulated, String label, String description) {}

  private final AssessmentQueryService assessments;

  public InternalScoringController(AssessmentQueryService assessments) {
    this.assessments = assessments;
  }

  @GetMapping("/internal/assessments/{loanId}")
  public Assessment assessment(@PathVariable String loanId) {
    return assessments.assessment(loanId);
  }

  @GetMapping("/internal/ruleset")
  public Ruleset ruleset() {
    return new Ruleset(ScoringRules.RULESET_VERSION, true, ScoringRules.LABEL, ScoringRules.DESCRIPTION);
  }
}
