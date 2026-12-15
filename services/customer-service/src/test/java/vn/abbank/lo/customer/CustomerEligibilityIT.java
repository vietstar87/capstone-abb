package vn.abbank.lo.customer;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import vn.abbank.lo.common.test.InfraTestBase;
import vn.abbank.lo.common.test.TokenFactory;

/** Real PostgreSQL (Liquibase) + real Keycloak: JIT provisioning, eligibility and the internal allowlist. */
@SpringBootTest(classes = CustomerApplication.class, webEnvironment = WebEnvironment.RANDOM_PORT)
@Tag("BR-06")
class CustomerEligibilityIT {

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    PostgreSQLContainer<?> pg = InfraTestBase.postgres();
    r.add("DB_URL", pg::getJdbcUrl);
    r.add("DB_SCHEMA", () -> "public");
    r.add("DB_MIGRATOR_USER", pg::getUsername);
    r.add("DB_MIGRATOR_PASSWORD", pg::getPassword);
    r.add("DB_APP_USER", pg::getUsername);
    r.add("DB_APP_PASSWORD", pg::getPassword);
    InfraTestBase.registerKeycloak(r, "customer-service");
    r.add("lo.keycloak.base-url", InfraTestBase::authServerUrl);
    r.add("lo.service-auth.token-uri", () -> InfraTestBase.issuer() + "/protocol/openid-connect/token");
    r.add("lo.service-auth.client-secret", () -> "test-customer-service-secret");
  }

  @Value("${local.server.port}") int port;
  @Autowired JdbcClient jdbc;

  private static final HttpClient HTTP = HttpClient.newHttpClient();

  private HttpResponse<String> get(String path, String token) throws Exception {
    HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
    if (token != null) {
      b.header("Authorization", "Bearer " + token);
    }
    return HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString());
  }

  private static String loanService() {
    return TokenFactory.service("loan-service-client", "test-loan-service-secret");
  }

  @Test
  void healthIsUpAfterLiquibase() throws Exception {
    assertThat(get("/actuator/health", null).statusCode()).isEqualTo(200);
    assertThat(jdbc.sql("SELECT count(*) FROM customer").query(Long.class).single()).isNotNull();
  }

  @Test
  void enabledUserIsEligibleAndRowIsCreatedWithSubAsId() throws Exception {
    String name = KcAdmin.uniqueName();
    String sub = KcAdmin.createUser(name, "Pass-word-1");
    assertThat(jdbc.sql("SELECT count(*) FROM customer WHERE id = :i").param("i", UUID.fromString(sub))
        .query(Long.class).single()).isZero();

    HttpResponse<String> res = get("/internal/customers/" + sub + "/eligibility", loanService());
    assertThat(res.statusCode()).as(res.body()).isEqualTo(200);
    JsonNode body = KcAdmin.json(res.body());
    assertThat(body.get("exists").asBoolean()).isTrue();
    assertThat(body.get("active").asBoolean()).isTrue();
    assertThat(body.get("customerId").asText()).isEqualTo(sub);

    var row = jdbc.sql("SELECT full_name, email, phone, active FROM customer WHERE id = :i")
        .param("i", UUID.fromString(sub)).query().singleRow();
    assertThat(row.get("full_name")).isEqualTo("Nguyen Test " + name);
    assertThat(row.get("email")).isEqualTo(name + "@loan.example.test");
    assertThat(row.get("phone")).as("Keycloak user profile keeps no phone here").isNull();
    assertThat(row.get("active")).isEqualTo(true);
  }

  @Test
  void disabledUserIsInactiveImmediatelyAndRowFollowsKeycloak() throws Exception {
    String name = KcAdmin.uniqueName();
    String sub = KcAdmin.createUser(name, "Pass-word-1");
    String userToken = TokenFactory.user(name, "Pass-word-1");
    String svc = loanService();
    assertThat(KcAdmin.json(get("/internal/customers/" + sub + "/eligibility", svc).body()).get("active").asBoolean())
        .isTrue();

    KcAdmin.setEnabled(sub, false);
    JsonNode body = KcAdmin.json(get("/internal/customers/" + sub + "/eligibility", svc).body());
    assertThat(body.get("exists").asBoolean()).isTrue();
    assertThat(body.get("active").asBoolean()).as("no cache: disable takes effect at once").isFalse();
    assertThat(jdbc.sql("SELECT active FROM customer WHERE id = :i").param("i", UUID.fromString(sub))
        .query(Boolean.class).single()).isFalse();

    // /me with the still-valid token shows the refreshed state, and re-enabling flips it back
    assertThat(KcAdmin.json(get("/api/v1/customers/me", userToken).body()).get("active").asBoolean()).isFalse();
    KcAdmin.setEnabled(sub, true);
    assertThat(KcAdmin.json(get("/internal/customers/" + sub + "/eligibility", svc).body()).get("active").asBoolean())
        .isTrue();
  }

  @Test
  void unknownCustomerDoesNotExistAndGetsNoRow() throws Exception {
    UUID unknown = UUID.randomUUID();
    HttpResponse<String> res = get("/internal/customers/" + unknown + "/eligibility", loanService());
    assertThat(res.statusCode()).isEqualTo(200);
    JsonNode body = KcAdmin.json(res.body());
    assertThat(body.get("exists").asBoolean()).isFalse();
    assertThat(body.get("active").asBoolean()).isFalse();
    assertThat(jdbc.sql("SELECT count(*) FROM customer WHERE id = :i").param("i", unknown).query(Long.class).single())
        .isZero();
    assertThat(get("/internal/customers/not-a-uuid/eligibility", loanService()).statusCode()).isEqualTo(400);
  }

  @Test
  void meCreatesTheRowForTheCallerAndReturnsTheProfile() throws Exception {
    String token = TokenFactory.user("customer1", "Customer-pass-1");
    String sub = KcAdmin.subOf(token);
    HttpResponse<String> res = get("/api/v1/customers/me", token);
    assertThat(res.statusCode()).as(res.body()).isEqualTo(200);
    JsonNode body = KcAdmin.json(res.body());
    assertThat(body.get("id").asText()).isEqualTo(sub);
    assertThat(body.get("active").asBoolean()).isTrue();
    assertThat(body.get("fullName").asText()).isEqualTo("Customer Seed");
    assertThat(jdbc.sql("SELECT count(*) FROM customer WHERE id = :i").param("i", UUID.fromString(sub))
        .query(Long.class).single()).isEqualTo(1L);
    // repeated calls keep exactly one row
    get("/api/v1/customers/me", token);
    assertThat(jdbc.sql("SELECT count(*) FROM customer WHERE id = :i").param("i", UUID.fromString(sub))
        .query(Long.class).single()).isEqualTo(1L);
    assertThat(get("/api/v1/customers/me", TokenFactory.user("officer1", "Officer-pass-1")).statusCode())
        .as("OFFICER is not a CUSTOMER").isEqualTo(403);
  }

  @Test
  void internalEndpointRejectsUserTokensWrongAzpAndNoToken() throws Exception {
    String sub = KcAdmin.subOf(TokenFactory.user("customer1", "Customer-pass-1"));
    String path = "/internal/customers/" + sub + "/eligibility";
    assertThat(get(path, null).statusCode()).isEqualTo(401);
    assertThat(get(path, TokenFactory.user("customer1", "Customer-pass-1")).statusCode()).isIn(401, 403);
    // e2e-verifier is a SERVICE with audience customer-service but not on the azp allowlist
    String verifier = TokenFactory.service("e2e-verifier", "test-e2e-verifier-secret");
    assertThat(get(path, verifier).statusCode()).isEqualTo(403);
    assertThat(get(path, loanService()).statusCode()).isEqualTo(200);
  }
}
