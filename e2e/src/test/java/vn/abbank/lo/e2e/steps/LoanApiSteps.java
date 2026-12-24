package vn.abbank.lo.e2e.steps;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.restassured.response.Response;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import vn.abbank.lo.e2e.support.KeycloakUserFactory;
import vn.abbank.lo.e2e.support.LoanWorld;
import vn.abbank.lo.e2e.support.LoanWorld.Actor;
import vn.abbank.lo.e2e.support.TopicScan;

/** US1 REST steps (submit, validation, isolation, inactive customer); also the shared actor/loan vocabulary of US2..US5. */
public class LoanApiSteps {

  private static final Pattern UUID_RE =
      Pattern.compile("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$");

  // ------------------------------------------------------------ actors

  @Given("customer {string} owns a fresh Keycloak account")
  public void customerOwnsAccount(String alias) {
    LoanWorld.register(alias, "CUSTOMER");
  }

  @Given("officer {string} owns a fresh Keycloak account")
  public void officerOwnsAccount(String alias) {
    LoanWorld.register(alias, "OFFICER");
  }

  @Given("customer {string} was disabled in Keycloak after logging in")
  public void customerDisabledAfterLogin(String alias) {
    Actor a = LoanWorld.register(alias, "CUSTOMER");
    KeycloakUserFactory.disable(a.user);
  }

  // ------------------------------------------------------------ submit

  @When("{string} submits a valid loan application")
  public void submitsValid(String alias) {
    Actor a = LoanWorld.actor(alias);
    LoanWorld.submit(a, LoanWorld.validBody(), LoanWorld.newKey());
  }

  @When("{string} submits a loan application of {long} VND over {int} months with monthly income {long} VND")
  public void submitsAmounts(String alias, long amount, int term, long income) {
    LoanWorld.submit(LoanWorld.actor(alias), LoanWorld.loanBody(amount, term, income), LoanWorld.newKey());
  }

  @When("{string} submits a loan application with amount {long}, term {int}, purpose {string}, income {long} and currency {string}")
  public void submitsRawFields(String alias, long amount, int term, String purpose, long income, String currency) {
    LoanWorld.submit(LoanWorld.actor(alias), LoanWorld.loanBody(amount, term, purpose, income, currency), LoanWorld.newKey());
  }

  @When("{string} submits a valid loan application without an Idempotency-Key header")
  public void submitsWithoutKey(String alias) {
    LoanWorld.submit(LoanWorld.actor(alias), LoanWorld.validBody(), null);
  }

  // ------------------------------------------------------------ generic assertions on the last call

  @Then("the last call of {string} answers {int}")
  public void lastCallAnswers(String alias, int status) {
    Response r = LoanWorld.actor(alias).last;
    assertThat(r).as("a call was made by " + alias).isNotNull();
    assertThat(r.statusCode()).as(r.asString()).isEqualTo(status);
  }

  @Then("the last call of {string} fails with code {string}")
  public void lastCallFailsWith(String alias, String code) {
    Response r = LoanWorld.actor(alias).last;
    assertThat(r.<String>path("code")).as(r.asString()).isEqualTo(code);
    assertThat(r.<String>path("traceId")).as("error envelope carries a trace id").isNotBlank();
    assertThat(r.asString()).as("no stack trace in the error body").doesNotContain("Exception").doesNotContain("at vn.abbank");
  }

  @Then("the last call of {string} reports invalid field {string}")
  public void lastCallReportsField(String alias, String field) {
    Response r = LoanWorld.actor(alias).last;
    assertThat(r.<String>path("code")).as(r.asString()).isEqualTo("VALIDATION_FAILED");
    assertThat(r.<List<String>>path("fieldErrors.field")).as(r.asString()).contains(field);
  }

  // ------------------------------------------------------------ US1 outcomes

  @Then("the new loan of {string} is PENDING with a time-sortable UUID id")
  public void newLoanPending(String alias) {
    Actor a = LoanWorld.actor(alias);
    assertThat(a.last.statusCode()).as(a.last.asString()).isEqualTo(201);
    assertThat(a.last.<String>path("status")).isEqualTo("PENDING");
    assertThat(a.last.<String>path("id")).matches(UUID_RE);
    assertThat(a.last.<String>path("customerId")).isEqualTo(a.sub());
  }

  @Then("the loan of {string} reaches status {string} within 60 seconds")
  public void loanReaches(String alias, String status) {
    Actor a = LoanWorld.actor(alias);
    LoanWorld.awaitLoanStatus(a, a.loanId, status);
  }

  @Then("the loan ids of {string} and {string} are distinct UUIDs and the later one sorts after the earlier one")
  public void idsDistinctAndSortable(String earlier, String later) {
    String first = LoanWorld.actor(earlier).loanId;
    String second = LoanWorld.actor(later).loanId;
    assertThat(first).matches(UUID_RE);
    assertThat(second).matches(UUID_RE);
    assertThat(second).isNotEqualTo(first);
    assertThat(second.compareTo(first)).as("ids sort by creation time").isPositive();
  }

  @Then("{string} has no loans")
  public void hasNoLoans(String alias) {
    Response r = LoanWorld.listLoans(LoanWorld.actor(alias).token);
    assertThat(r.statusCode()).isEqualTo(200);
    assertThat(r.<List<Object>>path("$")).isEmpty();
  }

  @Then("{string} has exactly {int} loan(s) in the list")
  public void hasLoans(String alias, int count) {
    Response r = LoanWorld.listLoans(LoanWorld.actor(alias).token);
    assertThat(r.statusCode()).isEqualTo(200);
    assertThat(r.<List<Object>>path("$")).hasSize(count);
  }

  @Then("no LoanSubmitted event mentioning the customer {string} is on topic loan-applications")
  public void noEventForCustomer(String alias) {
    String sub = LoanWorld.actor(alias).sub();
    assertThat(TopicScan.valuesContaining("loan-applications", sub, Duration.ofSeconds(6))).isEmpty();
  }

  // ------------------------------------------------------------ isolation (BR-08) and score hiding (BR-09)

  @Then("{string} cannot read the loan of {string} and gets 404 NOT_FOUND")
  public void cannotReadLoan(String intruder, String owner) {
    Response r = LoanWorld.getLoan(LoanWorld.actor(intruder).token, LoanWorld.actor(owner).loanId);
    assertThat(r.statusCode()).as(r.asString()).isEqualTo(404);
    assertThat(r.<String>path("code")).isEqualTo("NOT_FOUND");
  }

  @Then("the loan list of {string} does not contain the loan of {string}")
  public void listLacksLoan(String intruder, String owner) {
    Response r = LoanWorld.listLoans(LoanWorld.actor(intruder).token);
    assertThat(r.<List<String>>path("id")).doesNotContain(LoanWorld.actor(owner).loanId);
  }

  @Then("{string} cannot read the disbursement of the loan of {string}")
  public void cannotReadDisbursement(String intruder, String owner) {
    Response r = LoanWorld.customerDisbursement(LoanWorld.actor(intruder).token, LoanWorld.actor(owner).loanId);
    assertThat(r.statusCode()).as(r.asString()).isIn(403, 404);
  }

  @Then("the notifications of {string} do not mention the loan of {string}")
  public void notificationsLackLoan(String intruder, String owner) {
    Response r = LoanWorld.notifications(LoanWorld.actor(intruder).token);
    assertThat(r.statusCode()).isEqualTo(200);
    assertThat(r.<List<String>>path("items.loanId")).doesNotContain(LoanWorld.actor(owner).loanId);
  }

  @Then("the loan detail, the loan list and the notifications of {string} never expose a credit score")
  public void customerNeverSeesScore(String alias) {
    Actor a = LoanWorld.actor(alias);
    for (String body : List.of(
        LoanWorld.getLoan(a.token, a.loanId).asString(),
        LoanWorld.listLoans(a.token).asString(),
        LoanWorld.notifications(a.token).asString())) {
      assertThat(body).doesNotContainIgnoringCase("score").doesNotContainIgnoringCase("band")
          .doesNotContainIgnoringCase("rulesetVersion").doesNotContainIgnoringCase("assessment");
    }
  }

  @Then("the approval queue shows a score and a band for the loan of {string} to officer {string}")
  public void queueShowsScore(String loanOwner, String officer) {
    Map<String, Object> entry = LoanWorld.awaitQueueEntry(LoanWorld.actor(officer).token, LoanWorld.actor(loanOwner).loanId);
    assertThat(entry.get("score")).isNotNull();
    assertThat(entry.get("band")).isNotNull();
  }
}
