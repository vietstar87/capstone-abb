package vn.abbank.lo.e2e.steps;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import com.microsoft.playwright.Page;
import io.cucumber.java.After;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.restassured.response.Response;
import java.util.UUID;
import vn.abbank.lo.e2e.support.ComposeControl;
import vn.abbank.lo.e2e.support.E2eEnv;
import vn.abbank.lo.e2e.support.EvidenceHooks;
import vn.abbank.lo.e2e.support.KeycloakUserFactory;
import vn.abbank.lo.e2e.support.KeycloakUserFactory.TestUser;
import vn.abbank.lo.e2e.support.OpsApi;
import vn.abbank.lo.e2e.support.PlaywrightSession;
import vn.abbank.lo.e2e.support.Tokens;

public class SecuritySteps {

  private TestUser customer;
  private TestUser other;
  private String token;
  private Response response;
  private String loanId;
  private String grantedServiceTo;
  private ComposeControl.Result psql;

  private String eligibilityUrl() {
    return E2eEnv.serviceUrl("customer") + "/internal/customers/" + UUID.randomUUID() + "/eligibility";
  }

  @After
  public void revokeService() {
    if (grantedServiceTo != null) {
      OpsApi.revokeRealmRole(grantedServiceTo, "SERVICE");
      grantedServiceTo = null;
    }
  }

  @Given("a freshly created security-test customer")
  public void freshCustomer() {
    customer = KeycloakUserFactory.createCustomer();
    token = customer.token();
  }

  @Given("the Keycloak admin API grants the realm role SERVICE to that customer")
  public void grantService() {
    OpsApi.grantRealmRole(customer.id(), "SERVICE");
    grantedServiceTo = customer.id();
    token = customer.token(); // new token carries the SERVICE role
    assertThat(new String(java.util.Base64.getUrlDecoder().decode(token.split("\\.")[1])))
        .contains("SERVICE");
  }

  @When("that customer calls the internal customer eligibility endpoint with the user token")
  public void callInternalWithUserToken() {
    response = given().auth().oauth2(token).get(eligibilityUrl());
    OpsApi.log("GET /internal/customers/{sub}/eligibility as user", response);
  }

  @When("a service token issued for a different audience calls the internal customer eligibility endpoint")
  public void callInternalWithWrongAudience() {
    // approval-service-client tokens are audience-scoped to loan-service only
    String t = Tokens.service("approval-service-client", E2eEnv.get("APPROVAL_SERVICE_CLIENT_SECRET"));
    String payload = new String(java.util.Base64.getUrlDecoder().decode(t.split("\\.")[1]));
    assertThat(payload).doesNotContain("customer-service\"").contains("loan-service");
    response = given().auth().oauth2(t).get(eligibilityUrl());
    OpsApi.log("GET /internal/customers/{sub}/eligibility with approval-service token", response);
  }

  @Then("the internal call is rejected as unauthenticated or forbidden")
  public void rejected() {
    assertThat(response.statusCode()).isIn(401, 403);
    assertThat(response.asString()).doesNotContain("\"exists\"").doesNotContain("Exception");
  }

  @Then("the correctly scoped loan-service token is accepted on the same endpoint")
  public void controlAccepted() {
    String t = Tokens.service("loan-service-client", E2eEnv.get("LOAN_SERVICE_CLIENT_SECRET"));
    Response ok = given().auth().oauth2(t).get(eligibilityUrl());
    OpsApi.log("control: GET eligibility with loan-service token", ok);
    assertThat(ok.statusCode()).isEqualTo(200);
  }

  @Given("another security-test customer owns an active loan")
  public void otherOwnsLoan() {
    other = KeycloakUserFactory.createCustomer();
    Response r = OpsApi.submit(other.token(), 100000000L);
    assertThat(r.statusCode()).isEqualTo(201);
    loanId = r.path("id");
  }

  @When("the first customer reads that loan by id")
  public void readOthersLoan() {
    response = OpsApi.loan(token, loanId);
    OpsApi.log("GET /api/v1/loans/{id} as non-owner", response);
  }

  @Then("the response is 404 NOT_FOUND and reveals nothing of the loan")
  public void notFound() {
    assertThat(response.statusCode()).isEqualTo(404);
    assertThat(response.<String>path("code")).isEqualTo("NOT_FOUND");
    assertThat(response.asString()).doesNotContain(loanId).doesNotContain("100000000");
  }

  @Then("the owner can still read that loan")
  public void ownerReads() {
    assertThat(OpsApi.loan(other.token(), loanId).statusCode()).isEqualTo(200);
  }

  @When("the customer signs in through Keycloak in the browser and reloads the page")
  public void browserLoginAndReload() {
    Page page = PlaywrightSession.page();
    page.onConsoleMessage(m -> EvidenceHooks.note("console " + m.type() + ": " + m.text()));
    page.onRequestFailed(r -> EvidenceHooks.note("request failed: " + r.url() + " " + r.failure()));
    page.navigate(E2eEnv.frontendUrl() + "/");
    page.waitForSelector("#username");
    page.fill("#username", customer.username());
    page.fill("#password", customer.password());
    page.click("#kc-login");
    page.waitForSelector("[data-testid=nav-customer]");
    page.reload();
    page.waitForSelector("[data-testid=nav-customer]");
  }

  @Then("the browser localStorage and sessionStorage hold no access, refresh or id token")
  public void noTokensInStorage() {
    Page page = PlaywrightSession.page();
    String dump = (String) page.evaluate("() => JSON.stringify({l: Object.entries(localStorage), s: Object.entries(sessionStorage)})");
    EvidenceHooks.note("storage dump: " + dump);
    assertThat(dump).doesNotContain("access_token").doesNotContain("refresh_token").doesNotContain("id_token")
        .doesNotContain("eyJ"); // no JWT-looking value either
  }

  @When("psql connects as loan_app and reads a table of the customer_svc schema")
  public void psqlDenied() {
    psql = ComposeControl.psql("loan_app", E2eEnv.get("LOAN_APP_PASSWORD"), "loan", "select count(*) from customer_svc.customers");
  }

  @Then("PostgreSQL answers permission denied for schema customer_svc")
  public void psqlDeniedAssert() {
    assertThat(psql.exit()).isNotZero();
    assertThat(psql.output()).contains("permission denied");
    // control: the same role can connect and is not simply locked out
    ComposeControl.Result ok = ComposeControl.psql("loan_app", E2eEnv.get("LOAN_APP_PASSWORD"), "loan", "select current_user");
    assertThat(ok.exit()).isZero();
    assertThat(ok.output().strip()).isEqualTo("loan_app");
  }
}
