package vn.abbank.lo.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import vn.abbank.lo.common.CommonTestApplication;
import vn.abbank.lo.common.test.InfraTestBase;
import vn.abbank.lo.common.test.TokenFactory;

/** Real Keycloak, real JWKS validation (T-01: no mocked decoder). Service audience under test: loan-service. */
@SpringBootTest(classes = CommonTestApplication.class, webEnvironment = WebEnvironment.RANDOM_PORT)
@Tag("BR-06")
@Tag("T-01")
class SecurityChainsIT {

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    InfraTestBase.registerDatabaseAndKafka(r, "public");
    InfraTestBase.registerKeycloak(r, "loan-service");
    r.add("lo.outbox.enabled", () -> "false");
  }

  @Value("${local.server.port}") int port;

  private static final HttpClient HTTP = HttpClient.newHttpClient();
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private int get(String path, String token) throws Exception {
    HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
    if (token != null) {
      b.header("Authorization", "Bearer " + token);
    }
    return HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString()).statusCode();
  }

  private static String approvalService() {
    return TokenFactory.service("approval-service-client", "test-approval-service-secret");
  }

  private static String officer() {
    return TokenFactory.user("officer1", "Officer-pass-1");
  }

  @Test
  void userAndServiceTokensBothPassTheSameIssuerValidator() throws Exception {
    assertThat(get("/api/v1/ping", officer())).isEqualTo(200);
    assertThat(get("/internal/ping", approvalService())).isEqualTo(200);
  }

  @Test
  void noTokenOrGarbageTokenIsUnauthorized() throws Exception {
    assertThat(get("/api/v1/ping", null)).isEqualTo(401);
    assertThat(get("/internal/ping", "not-a-jwt")).isEqualTo(401);
  }

  @Test
  void userTokenIsRejectedOnInternal() throws Exception {
    assertThat(get("/internal/ping", officer())).isIn(401, 403);
  }

  @Test
  void serviceTokenIsRejectedOnPublicApi() throws Exception {
    assertThat(get("/api/v1/ping", approvalService())).isIn(401, 403);
  }

  @Test
  void tokenForAnotherAudienceIsRejected() throws Exception {
    // loan-service-client is allowed to call customer-service only: its aud is customer-service
    String t = TokenFactory.service("loan-service-client", "test-loan-service-secret");
    assertThat(get("/internal/ping", t)).isEqualTo(401);
  }

  @Test
  void serviceTokenOfAnotherClientFailsTheAzpAllowlist() throws Exception {
    // e2e-verifier may not call this endpoint (allowlist is approval-service-client only)
    String t = TokenFactory.service("e2e-verifier", "test-e2e-verifier-secret");
    assertThat(get("/internal/ping", t)).isIn(401, 403);
  }

  @Test
  void aUserWhoWasGrantedServiceRoleStillCannotUseInternal() throws Exception {
    // Grant realm role SERVICE to officer1 directly in Keycloak, as an attacker with IdP access could.
    String admin = masterAdminToken();
    String base = InfraTestBase.authServerUrl() + "/admin/realms/loan";
    JsonNode users = MAPPER.readTree(send(HttpRequest.newBuilder(URI.create(base + "/users?username=officer1&exact=true"))
        .header("Authorization", "Bearer " + admin).GET().build()));
    String id = users.get(0).get("id").asText();
    JsonNode role = MAPPER.readTree(send(HttpRequest.newBuilder(URI.create(base + "/roles/SERVICE"))
        .header("Authorization", "Bearer " + admin).GET().build()));
    ObjectNode body = role.deepCopy();
    HttpResponse<String> granted = HTTP.send(HttpRequest.newBuilder(URI.create(base + "/users/" + id + "/role-mappings/realm"))
        .header("Authorization", "Bearer " + admin).header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(MAPPER.writeValueAsString(List.of(body)))).build(),
        HttpResponse.BodyHandlers.ofString());
    assertThat(granted.statusCode()).as(granted.body()).isEqualTo(204);
    String token = officer();
    String payload = new String(Base64.getUrlDecoder().decode(token.split("\\.")[1]));
    assertThat(payload).contains("SERVICE");
    assertThat(get("/internal/ping", token)).as("user session (sid) + wrong azp").isIn(401, 403);
    assertThat(get("/api/v1/ping", token)).as("SERVICE role is refused on the public API").isIn(401, 403);
    HTTP.send(HttpRequest.newBuilder(URI.create(base + "/users/" + id + "/role-mappings/realm"))
        .header("Authorization", "Bearer " + admin).header("Content-Type", "application/json")
        .method("DELETE", HttpRequest.BodyPublishers.ofString(MAPPER.writeValueAsString(List.of(body)))).build(),
        HttpResponse.BodyHandlers.ofString());
  }

  private static String masterAdminToken() throws Exception {
    String form = "grant_type=password&client_id=admin-cli&username=admin&password=admin";
    HttpResponse<String> res = HTTP.send(HttpRequest.newBuilder(
            URI.create(InfraTestBase.authServerUrl() + "/realms/master/protocol/openid-connect/token"))
        .header("Content-Type", "application/x-www-form-urlencoded")
        .POST(HttpRequest.BodyPublishers.ofString(form)).build(), HttpResponse.BodyHandlers.ofString());
    return MAPPER.readTree(res.body()).get("access_token").asText();
  }

  private static String send(HttpRequest r) throws Exception {
    return HTTP.send(r, HttpResponse.BodyHandlers.ofString()).body();
  }
}
