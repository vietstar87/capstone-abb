package vn.abbank.lo.e2e.steps;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.restassured.response.Response;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.awaitility.Awaitility;
import vn.abbank.lo.e2e.support.EvidenceHooks;
import vn.abbank.lo.e2e.support.KeycloakUserFactory;
import vn.abbank.lo.e2e.support.KeycloakUserFactory.TestUser;
import vn.abbank.lo.e2e.support.OpsApi;

public class LatencySteps {

  private TestUser customer;
  private TestUser officer;
  private String loanId;
  private Duration toWaiting;
  private Duration decideToVisible;

  @Given("a latency-test customer and officer exist")
  public void users() {
    customer = KeycloakUserFactory.createCustomer();
    officer = KeycloakUserFactory.createOfficer();
  }

  @When("the customer submits a valid loan and the time until WAITING_APPROVAL is measured")
  public void measureSubmit() {
    long t0 = System.nanoTime();
    Response r = OpsApi.submit(customer.token(), 100000000L);
    assertThat(r.statusCode()).isEqualTo(201);
    loanId = r.path("id");
    OpsApi.awaitStatus(customer.token(), loanId, "WAITING_APPROVAL");
    toWaiting = Duration.ofNanos(System.nanoTime() - t0);
    EvidenceHooks.note("submit -> WAITING_APPROVAL: " + toWaiting.toMillis() + " ms");
  }

  @Then("the loan reached WAITING_APPROVAL within 60 seconds")
  public void withinMinute() {
    assertThat(toWaiting).isLessThanOrEqualTo(Duration.ofSeconds(60));
  }

  @When("the officer approves it and the time until the customer sees the result is measured")
  public void measureDecision() {
    Awaitility.await("queue shows " + loanId).atMost(OpsApi.CAP).pollInterval(Duration.ofMillis(500)).until(() ->
        io.restassured.RestAssured.given().auth().oauth2(officer.token())
            .get(vn.abbank.lo.e2e.support.E2eEnv.serviceUrl("approval") + "/api/v1/approvals/queue")
            .asString().contains(loanId));
    long t0 = System.nanoTime();
    Response d = OpsApi.decide(officer.token(), loanId, "APPROVED");
    assertThat(d.statusCode()).isIn(200, 201);
    OpsApi.awaitStatus(customer.token(), loanId, "APPROVED");
    Awaitility.await("customer sees the disbursement result").atMost(OpsApi.CAP).pollInterval(Duration.ofMillis(500))
        .until(() -> {
          Response r = io.restassured.RestAssured.given().auth().oauth2(customer.token())
              .get(vn.abbank.lo.e2e.support.E2eEnv.serviceUrl("disbursement") + "/api/v1/disbursements?loanId=" + loanId);
          return r.statusCode() == 200 && r.asString().contains("SUCCEEDED");
        });
    Awaitility.await("customer sees the notification").atMost(OpsApi.CAP).pollInterval(Duration.ofMillis(500)).until(() -> {
      List<Map<String, Object>> n = OpsApi.notifications(loanId);
      return n.stream().anyMatch(m -> "DISBURSED".equals(m.get("type")));
    });
    decideToVisible = Duration.ofNanos(System.nanoTime() - t0);
    EvidenceHooks.note("decision -> result visible: " + decideToVisible.toMillis() + " ms");
  }

  @Then("the decision result was visible to the customer within 60 seconds")
  public void decisionWithinMinute() {
    assertThat(decideToVisible).isLessThanOrEqualTo(Duration.ofSeconds(60));
  }
}
