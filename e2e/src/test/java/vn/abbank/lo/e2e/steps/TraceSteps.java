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
import vn.abbank.lo.e2e.support.ComposeControl;
import vn.abbank.lo.e2e.support.EvidenceHooks;
import vn.abbank.lo.e2e.support.KeycloakUserFactory;
import vn.abbank.lo.e2e.support.KeycloakUserFactory.TestUser;
import vn.abbank.lo.e2e.support.OpsApi;

public class TraceSteps {

  private TestUser customer;
  private TestUser officer;
  private String loanId;
  private String traceId;

  @Then("every compose service is running and healthy and every init job exited 0")
  public void allHealthy() {
    List<String> bad = ComposeControl.unhealthy();
    EvidenceHooks.note("compose status: " + ComposeControl.status());
    assertThat(ComposeControl.status()).containsKeys("postgres", "kafka", "redis", "keycloak", "customer-service",
        "loan-service", "scoring-service", "approval-service", "disbursement-service", "notification-service",
        "admin-service", "frontend");
    assertThat(bad).as("services not healthy").isEmpty();
  }

  @Given("a trace-test customer and officer exist")
  public void traceUsers() {
    customer = KeycloakUserFactory.createCustomer();
    officer = KeycloakUserFactory.createOfficer();
  }

  @When("the customer submits a valid loan and the response X-Trace-Id is kept")
  public void submitKeepTrace() {
    Response r = OpsApi.submit(customer.token(), 100000000L);
    assertThat(r.statusCode()).isEqualTo(201);
    loanId = r.path("id");
    traceId = r.getHeader("X-Trace-Id");
    assertThat(traceId).isNotBlank();
  }

  @When("the officer {word} the loan once it waits for approval")
  public void officerDecides(String verb) {
    String outcome = "approves".equals(verb) ? "APPROVED" : "REJECTED";
    Response r = OpsApi.awaitAndDecide(officer.token(), customer.token(), loanId, outcome);
    assertThat(r.statusCode()).isIn(200, 201);
    OpsApi.awaitStatus(customer.token(), loanId, outcome);
  }

  @When("the disbursement and the notification of the approved loan are recorded")
  public void awaitDownstream() {
    Awaitility.await("notification DISBURSED").atMost(OpsApi.CAP).pollInterval(Duration.ofMillis(500)).until(() -> {
      List<Map<String, Object>> n = OpsApi.notifications(loanId);
      return n.stream().anyMatch(m -> "DISBURSED".equals(m.get("type")));
    });
  }

  @Then("the logs of {string} mention that trace id")
  public void logsMention(String service) {
    Awaitility.await("trace " + traceId + " in " + service + " logs").atMost(OpsApi.CAP)
        .pollInterval(Duration.ofSeconds(2))
        .until(() -> ComposeControl.logs(service).contains(traceId));
    assertThat(ComposeControl.logs(service)).contains(traceId);
  }

  @Then("the logs of {string} do not mention that trace id")
  public void logsDoNotMention(String service) {
    assertThat(ComposeControl.logs(service)).doesNotContain(traceId);
  }
}
