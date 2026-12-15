package vn.abbank.lo.e2e.steps;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.restassured.response.Response;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.awaitility.Awaitility;
import vn.abbank.lo.e2e.pages.AdminLoansPage;
import vn.abbank.lo.e2e.support.E2eEnv;
import vn.abbank.lo.e2e.support.KeycloakUserFactory;
import vn.abbank.lo.e2e.support.KeycloakUserFactory.TestUser;
import vn.abbank.lo.e2e.support.OpsApi;
import vn.abbank.lo.e2e.support.PlaywrightSession;
import vn.abbank.lo.e2e.support.Tokens;

public class AdminSteps {

  private static final String ADMIN = "/api/v1/admin";

  private String adminToken;
  private String newUsername;
  private String newPassword;
  private String newSubject;
  private Response last;
  private TestUser customer;
  private TestUser officer;
  private String loanId;
  private Long failedEventId;

  private String url(String path) {
    return E2eEnv.serviceUrl("admin") + ADMIN + path;
  }

  private Response get(String path) {
    Response r = given().auth().oauth2(adminToken).get(url(path));
    OpsApi.log("GET " + ADMIN + path, r);
    return r;
  }

  private Response post(String path, Object body) {
    var spec = given().auth().oauth2(adminToken).contentType("application/json");
    Response r = (body == null ? spec : spec.body(body)).post(url(path));
    OpsApi.log("POST " + ADMIN + path, r);
    return r;
  }

  @Given("the seeded Admin is signed in to the Admin Service API")
  public void adminToken() {
    adminToken = Tokens.seededAdmin();
  }

  @When("the Admin creates an account with role {word} through the Admin Service")
  public void createAccount(String role) {
    String id = UUID.randomUUID().toString().substring(0, 8);
    newUsername = "adm-" + role.toLowerCase() + "-" + id;
    newPassword = "Pw-" + UUID.randomUUID();
    last = post("/accounts", Map.of("username", newUsername, "email", newUsername + "@example.test",
        "fullName", "E2E Admin Made", "password", newPassword, "temporary", false, "role", role));
    assertThat(last.statusCode()).isIn(200, 201);
    newSubject = last.path("subject");
    assertThat(newSubject).isNotBlank();
  }

  @Then("the new account can sign in with its password")
  public void newAccountSignsIn() {
    assertThat(Tokens.user(newUsername, newPassword)).isNotBlank();
  }

  @When("the Admin grants the role {word} to that account")
  public void grant(String role) {
    last = post("/accounts/" + newSubject + "/roles", Map.of("role", role));
  }

  @Then("the grant is accepted")
  public void grantAccepted() {
    assertThat(last.statusCode()).isIn(200, 201, 204);
  }

  @Then("the grant is refused with 409 ROLE_CONFLICT")
  public void grantRefused() {
    assertThat(last.statusCode()).isEqualTo(409);
    assertThat(last.<String>path("code")).isEqualTo("ROLE_CONFLICT");
  }

  @Then("the permission-log lists the {word} of {word} to that account as {word}")
  public void permissionLogHas(String action, String role, String result) {
    Awaitility.await("permission-log entry").atMost(OpsApi.CAP).pollInterval(Duration.ofSeconds(1)).untilAsserted(() -> {
      List<Map<String, Object>> log = get("/permission-log").then().statusCode(200).extract().as(
          new io.restassured.common.mapper.TypeRef<List<Map<String, Object>>>() {});
      assertThat(log).anyMatch(e -> newSubject.equals(e.get("targetSubject")) && action.equals(e.get("action"))
          && role.equals(String.valueOf(e.get("role"))) && result.equals(e.get("result")));
    });
  }

  @Then("the permission-log lists the creation of that account")
  public void permissionLogCreate() {
    Awaitility.await("permission-log CREATE").atMost(OpsApi.CAP).pollInterval(Duration.ofSeconds(1)).untilAsserted(() -> {
      List<Map<String, Object>> log = get("/permission-log").then().statusCode(200).extract().as(
          new io.restassured.common.mapper.TypeRef<List<Map<String, Object>>>() {});
      assertThat(log).anyMatch(e -> newSubject.equals(e.get("targetSubject")) && "CREATE".equals(e.get("action")));
    });
  }

  // ---- Admin cannot decide ----

  @Given("a customer has a loan waiting for approval for the Admin check")
  public void waitingLoan() {
    customer = KeycloakUserFactory.createCustomer();
    var r = OpsApi.submit(customer.token(), 100000000L);
    assertThat(r.statusCode()).isEqualTo(201);
    loanId = r.path("id");
    OpsApi.awaitStatus(customer.token(), loanId, "WAITING_APPROVAL");
  }

  @When("the Admin tries to approve that loan")
  public void adminDecides() {
    last = OpsApi.decide(adminToken, loanId, "APPROVED");
  }

  @Then("the decision is refused with 403")
  public void refused403() {
    assertThat(last.statusCode()).isEqualTo(403);
  }

  @Then("the loan is still WAITING_APPROVAL")
  public void stillWaiting() {
    assertThat(OpsApi.loanStatus(customer.token(), loanId)).isEqualTo("WAITING_APPROVAL");
  }

  @Given("an officer account that was also given the ADMIN role directly in Keycloak")
  public void conflictedOfficer() {
    officer = KeycloakUserFactory.createOfficer();
    OpsApi.grantRealmRole(officer.id(), "ADMIN");
  }

  @When("that account tries to approve the waiting loan")
  public void conflictedDecides() {
    last = OpsApi.decide(officer.token(), loanId, "APPROVED");
  }

  @Then("the decision is refused with 403 ROLE_CONFLICT")
  public void refusedRoleConflict() {
    assertThat(last.statusCode()).isEqualTo(403);
    assertThat(last.<String>path("code")).isEqualTo("ROLE_CONFLICT");
  }

  // ---- failed events and replay ----

  @Given("a loan failed permanently through the forced scoring failure")
  public void forcedFailure() {
    customer = KeycloakUserFactory.createCustomer();
    var r = OpsApi.submit(customer.token(), 50000999L);
    assertThat(r.statusCode()).isEqualTo(201);
    loanId = r.path("id");
    OpsApi.awaitStatus(customer.token(), loanId, "FAILED");
  }

  @Then("the Admin failed-events list shows an event of that loan")
  public void failedEventShown() {
    Awaitility.await("failed event of " + loanId).atMost(OpsApi.CAP).pollInterval(Duration.ofSeconds(2)).until(() -> {
      Response r = get("/failed-events");
      if (r.statusCode() != 200) {
        return false;
      }
      List<Map<String, Object>> events = r.as(new io.restassured.common.mapper.TypeRef<List<Map<String, Object>>>() {});
      for (Map<String, Object> e : events) {
        if (loanId.equals(e.get("loanId"))) {
          failedEventId = ((Number) e.get("id")).longValue();
          assertThat(String.valueOf(e.get("topic"))).endsWith(".DLT");
          return true;
        }
      }
      return false;
    });
  }

  @When("the Admin replays that failed event")
  public void replay() {
    last = post("/failed-events/" + failedEventId + "/replay", null);
  }

  @Then("the replay is refused with 409 REPLAY_NOT_ALLOWED")
  public void replayRefused() {
    assertThat(last.statusCode()).isEqualTo(409);
    assertThat(last.<String>path("code")).isEqualTo("REPLAY_NOT_ALLOWED");
  }

  @Then("the loan is still FAILED")
  public void stillFailed() {
    assertThat(OpsApi.loanStatus(customer.token(), loanId)).isEqualTo("FAILED");
  }

  @Then("the replay-log lists that refused replay attempt")
  public void replayLogHas() {
    Awaitility.await("replay-log entry").atMost(OpsApi.CAP).pollInterval(Duration.ofSeconds(1)).untilAsserted(() -> {
      List<Map<String, Object>> log = get("/replay-log").then().statusCode(200).extract().as(
          new io.restassured.common.mapper.TypeRef<List<Map<String, Object>>>() {});
      assertThat(log).anyMatch(e -> failedEventId.equals(((Number) e.get("failedEventId")).longValue())
          && loanId.equals(e.get("loanId")) && "REFUSED".equals(e.get("result")));
    });
  }

  // ---- UI ----

  @When("the seeded Admin opens the Admin loans page in the browser")
  public void adminLoansUi() {
    page = new AdminLoansPage(PlaywrightSession.page()).signIn(E2eEnv.get("SEED_ADMIN_USERNAME"), E2eEnv.get("SEED_ADMIN_PASSWORD"));
    page.openLoans();
  }

  private AdminLoansPage page;

  @Then("the Admin loans page lists that loan as failed")
  public void uiLoanFailed() {
    Awaitility.await("admin loans page shows FAILED").atMost(OpsApi.CAP).pollInterval(Duration.ofSeconds(2)).until(() -> {
      page.refreshLoans();
      return page.hasLoanRow(loanId) && page.statusOf(loanId).contains("Xử lý lỗi");
    });
  }

  @Then("the Admin failed-events page lists that loan")
  public void uiFailedEvent() {
    page.openFailedEvents();
    Awaitility.await("failed events page lists loan").atMost(OpsApi.CAP).pollInterval(Duration.ofSeconds(2)).until(() -> {
      page.refreshFailedEvents();
      return page.failedEventListed(loanId);
    });
  }
}
