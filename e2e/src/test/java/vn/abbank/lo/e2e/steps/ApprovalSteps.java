package vn.abbank.lo.e2e.steps;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.restassured.response.Response;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import org.awaitility.Awaitility;
import vn.abbank.lo.e2e.pages.ApprovalQueuePage;
import vn.abbank.lo.e2e.support.LoanWorld;
import vn.abbank.lo.e2e.support.LoanWorld.Actor;
import vn.abbank.lo.e2e.support.PlaywrightSession;

/** US2: officer queue and decisions (API and SPA). */
public class ApprovalSteps {

  @Given("the seeded admin account is known as {string}")
  public void seededAdmin(String alias) {
    LoanWorld.registerSeededAdmin(alias);
  }

  @Given("{string} additionally holds the realm role {word} assigned directly in Keycloak")
  public void additionalRole(String alias, String role) {
    LoanWorld.grantRealmRole(LoanWorld.actor(alias), role);
  }

  // ------------------------------------------------------------ queue

  @Then("officer {string} sees the loan of {string} in the approval queue with band {string} and a consistent score")
  public void queueBand(String officer, String owner, String band) {
    Map<String, Object> e = LoanWorld.awaitQueueEntry(LoanWorld.actor(officer).token, LoanWorld.actor(owner).loanId);
    int score = ((Number) e.get("score")).intValue();
    assertThat(e.get("band")).as("band of " + e).isEqualTo(band);
    switch (band) {
      case "ELIGIBLE" -> assertThat(score).isGreaterThanOrEqualTo(700);
      case "MANUAL_REVIEW" -> assertThat(score).isBetween(500, 699);
      case "NOT_ELIGIBLE" -> assertThat(score).isLessThan(500);
      default -> throw new IllegalArgumentException(band);
    }
    assertThat(((Number) e.get("amount")).longValue()).as("queue carries the loan snapshot").isPositive();
  }

  @Then("the loan of {string} is no longer in the approval queue of officer {string}")
  public void notInQueue(String owner, String officer) {
    String id = LoanWorld.actor(owner).loanId;
    String token = LoanWorld.actor(officer).token;
    Awaitility.await("loan " + id + " left the queue").atMost(LoanWorld.CAP).pollInterval(Duration.ofMillis(300))
        .until(() -> LoanWorld.queueOccurrences(token, id) == 0);
  }

  // ------------------------------------------------------------ decisions

  @When("officer {string} approves the loan of {string}")
  public void approve(String officer, String owner) {
    Actor o = LoanWorld.actor(officer);
    LoanWorld.awaitDecidable(LoanWorld.actor(owner));
    o.last = LoanWorld.decide(o.token, LoanWorld.actor(owner).loanId, Map.of("outcome", "APPROVED"));
  }

  @When("officer {string} rejects the loan of {string} with reason {string} and an internal note")
  public void rejectWithReason(String officer, String owner, String reason) {
    Actor o = LoanWorld.actor(officer);
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("outcome", "REJECTED");
    body.put("reasonCode", reason);
    body.put("note", "internal-only-note-" + owner);
    LoanWorld.awaitDecidable(LoanWorld.actor(owner));
    o.last = LoanWorld.decide(o.token, LoanWorld.actor(owner).loanId, body);
  }

  @When("officer {string} rejects the loan of {string} without a reason")
  public void rejectWithoutReason(String officer, String owner) {
    Actor o = LoanWorld.actor(officer);
    LoanWorld.awaitDecidable(LoanWorld.actor(owner));
    o.last = LoanWorld.decide(o.token, LoanWorld.actor(owner).loanId, Map.of("outcome", "REJECTED"));
  }

  @When("{string} tries to approve the loan of {string}")
  public void triesToApprove(String who, String owner) {
    approve(who, owner);
  }

  @Then("the decision recorded for the loan of {string} is {string} by officer {string}")
  public void recordedDecision(String owner, String outcome, String officer) {
    Response r = LoanWorld.decisionRecord(LoanWorld.actor(owner).loanId);
    assertThat(r.statusCode()).as(r.asString()).isEqualTo(200);
    assertThat(r.<String>path("outcome")).isEqualTo(outcome);
    assertThat(r.<String>path("decidedBy")).isEqualTo(LoanWorld.actor(officer).sub());
  }

  @Then("the decision recorded for the loan of {string} keeps reason code {string}")
  public void recordedReason(String owner, String reason) {
    assertThat(LoanWorld.decisionRecord(LoanWorld.actor(owner).loanId).<String>path("reasonCode")).isEqualTo(reason);
  }

  @Then("no decision is recorded for the loan of {string}")
  public void noDecision(String owner) {
    assertThat(LoanWorld.decisionRecord(LoanWorld.actor(owner).loanId).statusCode()).isEqualTo(404);
  }

  @Then("the customer view of the loan of {string} shows neither the internal note nor a score")
  public void customerViewHidesNote(String owner) {
    Actor a = LoanWorld.actor(owner);
    String body = LoanWorld.getLoan(a.token, a.loanId).asString() + LoanWorld.notifications(a.token).asString();
    assertThat(body).doesNotContain("internal-only-note").doesNotContainIgnoringCase("score");
  }

  // ------------------------------------------------------------ SPA

  /** The queue screen loads once; make sure the API queued the loan, then refresh the screen and wait for its row. */
  private static ApprovalQueuePage queueWithRow(String owner) {
    LoanWorld.awaitDecidable(LoanWorld.actor(owner));
    ApprovalQueuePage q = new ApprovalQueuePage(PlaywrightSession.page());
    q.refresh();
    q.awaitRow(LoanWorld.actor(owner).loanId);
    return q;
  }

  @When("officer {string} opens the approval queue page in the SPA")
  public void openQueue(String officer) {
    new ApprovalQueuePage(PlaywrightSession.page()).open();
  }

  @Then("the SPA queue row of the loan of {string} shows the score that officer {string} reads from the API and the label {string}")
  public void rowShowsScore(String owner, String officerAlias, String bandLabel) {
    Actor a = LoanWorld.actor(owner);
    Actor officer = LoanWorld.actor(officerAlias);
    Map<String, Object> e = LoanWorld.awaitQueueEntry(officer.token, a.loanId);
    ApprovalQueuePage q = new ApprovalQueuePage(PlaywrightSession.page());
    q.refresh();
    q.awaitRow(a.loanId);
    assertThat(q.scoreOf(a.loanId)).isEqualTo(String.valueOf(((Number) e.get("score")).intValue()));
    assertThat(q.bandOf(a.loanId)).isEqualTo(bandLabel);
  }

  @When("the officer approves the loan of {string} from the SPA queue")
  public void approveInSpa(String owner) {
    ApprovalQueuePage q = queueWithRow(owner);
    q.approve(LoanWorld.actor(owner).loanId);
  }

  @Then("the SPA confirms the decision with {string} and the row disappears for the loan of {string}")
  public void spaConfirms(String notice, String owner) {
    ApprovalQueuePage q = new ApprovalQueuePage(PlaywrightSession.page());
    assertThat(q.notice()).contains(notice);
    q.awaitRowGone(LoanWorld.actor(owner).loanId);
  }

  @When("the officer tries to reject the loan of {string} from the SPA queue without choosing a reason")
  public void rejectWithoutReasonInSpa(String owner) {
    ApprovalQueuePage q = queueWithRow(owner);
    q.openDecision(LoanWorld.actor(owner).loanId);
    q.chooseReject();
    q.confirm();
  }

  @Then("the SPA dialog asks for a rejection reason and stays open")
  public void dialogAsksReason() {
    ApprovalQueuePage q = new ApprovalQueuePage(PlaywrightSession.page());
    assertThat(q.reasonErrorVisible()).isTrue();
    assertThat(q.dialogVisible()).isTrue();
  }

  @When("the officer chooses reason {string} and confirms the rejection in the SPA dialog")
  public void rejectWithReasonInSpa(String reasonLabel) {
    ApprovalQueuePage q = new ApprovalQueuePage(PlaywrightSession.page());
    q.chooseReason(reasonLabel);
    q.confirm();
  }
}
