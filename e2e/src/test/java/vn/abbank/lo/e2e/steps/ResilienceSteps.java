package vn.abbank.lo.e2e.steps;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.After;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.restassured.response.Response;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.awaitility.Awaitility;
import vn.abbank.lo.e2e.support.ComposeControl;
import vn.abbank.lo.e2e.support.E2eEnv;
import vn.abbank.lo.e2e.support.KafkaTestProducer;
import vn.abbank.lo.e2e.support.KeycloakUserFactory;
import vn.abbank.lo.e2e.support.KeycloakUserFactory.TestUser;
import vn.abbank.lo.e2e.support.OpsApi;
import vn.abbank.lo.e2e.support.Tokens;

/** @serial scenarios: they stop and start containers, so they run alone in the second pass. */
public class ResilienceSteps {

  private TestUser customer;
  private TestUser officer;
  private String loanId;
  private final List<String> stopped = new ArrayList<>();

  /** Never leave the shared stack degraded, even when a step failed halfway. */
  @After("@serial")
  public void restartWhatWeStopped() {
    for (String svc : stopped) {
      ComposeControl.start(svc);
    }
    stopped.clear();
    List<String> bad = ComposeControl.unhealthy();
    if (!bad.isEmpty()) {
      ComposeControl.upAndWait();
    }
  }

  @Given("a resilience-test customer and officer exist")
  public void users() {
    customer = KeycloakUserFactory.createCustomer();
    officer = KeycloakUserFactory.createOfficer();
  }

  private void stopService(String svc) {
    ComposeControl.stop(svc);
    stopped.add(svc);
  }

  private void startService(String svc) {
    ComposeControl.start(svc);
    stopped.remove(svc);
  }

  @When("a loan travels the whole approve flow while {string} is stopped at its hop and started again")
  public void flowWithOutage(String svc) {
    boolean beforeSubmit = svc.equals("scoring-service") || svc.equals("approval-service");
    boolean beforeDecision = svc.equals("disbursement-service") || svc.equals("notification-service");
    if (beforeSubmit) {
      stopService(svc);
    }
    Response r = OpsApi.submit(customer.token(), 100000000L);
    assertThat(r.statusCode()).isEqualTo(201);
    loanId = r.path("id");
    if (svc.equals("loan-service")) {
      stopService(svc); // the pipeline is in flight while Loan is down
    }
    if (svc.equals("scoring-service") || svc.equals("loan-service")) {
      startService(svc);
    }
    if (svc.equals("approval-service")) {
      startService(svc);
    }
    OpsApi.awaitStatus(customer.token(), loanId, "WAITING_APPROVAL");
    if (beforeDecision) {
      stopService(svc);
    }
    Response d = OpsApi.awaitAndDecide(officer.token(), customer.token(), loanId, "APPROVED");
    assertThat(d.statusCode()).isIn(200, 201);
    if (beforeDecision) {
      startService(svc);
    }
  }

  @Then("the loan ends APPROVED with a SUCCEEDED disbursement and exactly one APPROVED and one DISBURSED notification")
  public void endsApproved() {
    OpsApi.awaitStatus(customer.token(), loanId, "APPROVED");
    Awaitility.await("disbursement SUCCEEDED").atMost(OpsApi.CAP).pollInterval(Duration.ofSeconds(1)).until(() -> {
      Response r = io.restassured.RestAssured.given().auth().oauth2(customer.token())
          .get(E2eEnv.serviceUrl("disbursement") + "/api/v1/disbursements?loanId=" + loanId);
      return r.statusCode() == 200 && r.asString().contains("SUCCEEDED");
    });
    Awaitility.await("notifications").atMost(OpsApi.CAP).pollInterval(Duration.ofSeconds(1)).until(() -> {
      List<Map<String, Object>> n = OpsApi.notifications(loanId);
      return count(n, "APPROVED") >= 1 && count(n, "DISBURSED") >= 1;
    });
    List<Map<String, Object>> n = OpsApi.notifications(loanId);
    assertThat(count(n, "APPROVED")).isEqualTo(1);
    assertThat(count(n, "DISBURSED")).isEqualTo(1);
  }

  private static long count(List<Map<String, Object>> n, String type) {
    return n.stream().filter(m -> type.equals(m.get("type"))).count();
  }

  // ---- forced permanent failure ----

  @When("the customer submits a loan whose amount ends in 999")
  public void forced999() {
    Response r = OpsApi.submit(customer.token(), 50000999L);
    assertThat(r.statusCode()).isEqualTo(201);
    loanId = r.path("id");
  }

  @Then("the loan becomes FAILED and stays FAILED")
  public void becomesFailed() {
    OpsApi.awaitStatus(customer.token(), loanId, "FAILED");
  }

  @Then("exactly one LOAN_FAILED notification exists for that loan")
  public void oneLoanFailed() {
    Awaitility.await("LOAN_FAILED notification").atMost(OpsApi.CAP).pollInterval(Duration.ofSeconds(1))
        .until(() -> count(OpsApi.notifications(loanId), "LOAN_FAILED") >= 1);
    assertThat(count(OpsApi.notifications(loanId), "LOAN_FAILED")).isEqualTo(1);
  }

  @Then("a test Kafka consumer finds the loan's record on loan-applications.DLT")
  public void dltRecord() {
    List<ConsumerRecord<String, String>> recs = List.of();
    for (int i = 0; i < 6 && recs.isEmpty(); i++) {
      recs = KafkaTestProducer.readByKey("loan-applications.DLT", loanId, Duration.ofSeconds(8));
    }
    assertThat(recs).as("DLT records keyed by the loan id").isNotEmpty();
    assertThat(recs.get(0).value()).contains(loanId);
  }

  @When("scoring-service and notification-service are restarted")
  public void restartScoringAndNotification() {
    for (String svc : List.of("scoring-service", "notification-service")) {
      stopService(svc);
      startService(svc);
    }
  }

  @Then("the loan is still FAILED with exactly one LOAN_FAILED notification")
  public void stillFailedOnce() {
    assertThat(OpsApi.loanStatus(customer.token(), loanId)).isEqualTo("FAILED");
    assertThat(count(OpsApi.notifications(loanId), "LOAN_FAILED")).isEqualTo(1);
  }

  // ---- down / up keeps data ----

  @Given("the customer has a loan that the officer approved and whose disbursement succeeded")
  public void approvedLoan() {
    Response r = OpsApi.submit(customer.token(), 100000000L);
    assertThat(r.statusCode()).isEqualTo(201);
    loanId = r.path("id");
    OpsApi.awaitAndDecide(officer.token(), customer.token(), loanId, "APPROVED");
    endsApproved();
  }

  @When("the whole stack is taken down without removing volumes and brought up again")
  public void downUp() {
    ComposeControl.down();
    stopped.clear();
    ComposeControl.upAndWait();
  }

  @Then("the pre-created customer can still sign in")
  public void canSignIn() {
    assertThat(Tokens.user(customer.username(), customer.password())).isNotBlank();
    assertThat(Tokens.user(officer.username(), officer.password())).isNotBlank();
  }

  @Then("the loan, its assessment, its decision, its disbursement and its notifications are all still there")
  public void dataSurvived() {
    String ct = customer.token();
    assertThat(OpsApi.loanStatus(ct, loanId)).isEqualTo("APPROVED");
    String vt = Tokens.verifier();
    assertThat(io.restassured.RestAssured.given().auth().oauth2(vt)
        .get(E2eEnv.serviceUrl("scoring") + "/internal/assessments/" + loanId).statusCode()).isEqualTo(200);
    assertThat(io.restassured.RestAssured.given().auth().oauth2(vt)
        .get(E2eEnv.serviceUrl("approval") + "/internal/decisions/" + loanId).statusCode()).isEqualTo(200);
    Response d = io.restassured.RestAssured.given().auth().oauth2(vt)
        .get(E2eEnv.serviceUrl("disbursement") + "/internal/disbursements/" + loanId);
    assertThat(d.statusCode()).isEqualTo(200);
    assertThat(d.asString()).contains("SUCCEEDED");
    List<Map<String, Object>> n = OpsApi.notifications(loanId);
    assertThat(count(n, "APPROVED")).isEqualTo(1);
    assertThat(count(n, "DISBURSED")).isEqualTo(1);
    // Kafka's own log must be on the volume too: the records of this loan are still on the topics (NFR-04, NFR-05)
    for (String topic : new String[] {"loan-applications", "scoring-results", "approval-decisions", "disbursements"}) {
      assertThat(vn.abbank.lo.e2e.support.TopicScan.valuesContaining(topic, loanId, java.time.Duration.ofSeconds(15)))
          .as("record of the loan survives on " + topic).isNotEmpty();
    }
  }
}
