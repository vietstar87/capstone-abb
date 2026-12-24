package vn.abbank.lo.e2e.steps;

import static org.assertj.core.api.Assertions.assertThat;

import com.microsoft.playwright.Page;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.restassured.response.Response;
import java.time.Duration;
import java.util.Map;
import org.awaitility.Awaitility;
import vn.abbank.lo.e2e.support.E2eEnv;
import vn.abbank.lo.e2e.support.LoanWorld;
import vn.abbank.lo.e2e.support.LoanWorld.Actor;
import vn.abbank.lo.e2e.support.PlaywrightSession;

/** US4: cancelling a loan before it enters the approval queue. */
public class CancelSteps {

  @When("{string} submits a valid loan application and cancels it straight away")
  public void submitAndCancel(String alias) {
    Actor a = LoanWorld.actor(alias);
    LoanWorld.submit(a, LoanWorld.validBody(), LoanWorld.newKey());
    assertThat(a.last.statusCode()).as(a.last.asString()).isEqualTo(201);
    a.last = LoanWorld.cancel(a.token, a.loanId);
  }

  @When("{string} cancels the loan of {string}")
  public void cancels(String alias, String owner) {
    Actor a = LoanWorld.actor(alias);
    a.last = LoanWorld.cancel(a.token, LoanWorld.actor(owner).loanId);
  }

  @Then("the cancelled loan of {string} is reported as CANCELLED with a closing time")
  public void cancelledView(String alias) {
    Actor a = LoanWorld.actor(alias);
    assertThat(a.last.<String>path("status")).as(a.last.asString()).isEqualTo("CANCELLED");
    Response r = LoanWorld.getLoan(a.token, a.loanId);
    assertThat(r.<String>path("status")).isEqualTo("CANCELLED");
    assertThat(r.<String>path("closedAt")).isNotNull();
  }

  @Then("the loan of {string} never appears in the queue of officer {string} while the pipeline settles")
  public void neverQueued(String owner, String officer) {
    String id = LoanWorld.actor(owner).loanId;
    String token = LoanWorld.actor(officer).token;
    Awaitility.await("cancelled loan stays out of the queue").during(Duration.ofSeconds(5)).atMost(Duration.ofSeconds(20))
        .pollInterval(Duration.ofMillis(500)).until(() -> LoanWorld.queueOccurrences(token, id) == 0);
  }

  @Then("officer {string} cannot decide the cancelled loan of {string}: 409 LOAN_NOT_DECIDABLE")
  public void cannotDecide(String officer, String owner) {
    Actor o = LoanWorld.actor(officer);
    o.last = LoanWorld.decide(o.token, LoanWorld.actor(owner).loanId, Map.of("outcome", "APPROVED"));
    assertThat(o.last.statusCode()).as(o.last.asString()).isEqualTo(409);
    assertThat(o.last.<String>path("code")).isEqualTo("LOAN_NOT_DECIDABLE");
  }

  @Then("no disbursement exists for the loan of {string}")
  public void noDisbursement(String owner) {
    String id = LoanWorld.actor(owner).loanId;
    Awaitility.await("no disbursement is ever created").during(Duration.ofSeconds(3)).atMost(Duration.ofSeconds(15))
        .until(() -> LoanWorld.disbursementRecord(id).statusCode() == 404);
  }

  @Then("the loan of {string} stays {string}")
  public void stays(String owner, String status) {
    Actor a = LoanWorld.actor(owner);
    assertThat(LoanWorld.getLoan(a.token, a.loanId).<String>path("status")).isEqualTo(status);
  }

  // ------------------------------------------------------------ SPA

  @When("the customer opens the detail of the loan of {string} in the SPA")
  public void openDetail(String owner) {
    Page page = PlaywrightSession.page();
    page.navigate(E2eEnv.frontendUrl() + "/customer/loans/" + LoanWorld.actor(owner).loanId);
    page.locator("[data-testid=loan-status]").waitFor();
  }

  @Then("the SPA detail offers neither a cancel nor an edit action")
  public void noCancelNoEdit() {
    Page page = PlaywrightSession.page();
    assertThat(page.locator("[data-testid=loan-cancel-button]").count()).isZero();
    assertThat(page.getByRole(com.microsoft.playwright.options.AriaRole.BUTTON,
        new Page.GetByRoleOptions().setName(java.util.regex.Pattern.compile("hủy|huỷ|sửa|chỉnh|edit|cancel", java.util.regex.Pattern.CASE_INSENSITIVE))).count()).isZero();
    assertThat(page.getByRole(com.microsoft.playwright.options.AriaRole.LINK,
        new Page.GetByRoleOptions().setName(java.util.regex.Pattern.compile("sửa|chỉnh|edit", java.util.regex.Pattern.CASE_INSENSITIVE))).count()).isZero();
  }

  @Then("the SPA detail of the loan of {string} shows the status {string}")
  public void spaStatus(String owner, String label) {
    assertThat(PlaywrightSession.page().locator("[data-testid=loan-status]").innerText().trim()).isEqualTo(label);
  }
}
