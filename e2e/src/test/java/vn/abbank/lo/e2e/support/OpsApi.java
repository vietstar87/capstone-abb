package vn.abbank.lo.e2e.support;

import static io.restassured.RestAssured.given;

import io.restassured.response.Response;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import org.awaitility.Awaitility;

/** REST helpers shared by the operations / security / admin / resilience steps. Every call is logged for evidence. */
public final class OpsApi {

  public static final Duration CAP = Duration.ofSeconds(60);

  private OpsApi() {}

  public static Map<String, Object> loanBody(long amount) {
    return Map.of("amount", amount, "termMonths", 24, "purpose", "Mua xe oto cho gia dinh",
        "declaredMonthlyIncome", 20000000, "currency", "VND");
  }

  public static Response submit(String token, long amount) {
    return submit(token, amount, "e2e-" + UUID.randomUUID());
  }

  public static Response submit(String token, long amount, String idempotencyKey) {
    Response r = given().auth().oauth2(token).contentType("application/json").header("Idempotency-Key", idempotencyKey)
        .body(loanBody(amount)).post(E2eEnv.serviceUrl("loan") + "/api/v1/loans");
    log("POST /api/v1/loans amount=" + amount, r);
    return r;
  }

  public static Response loan(String token, String loanId) {
    return given().auth().oauth2(token).get(E2eEnv.serviceUrl("loan") + "/api/v1/loans/" + loanId);
  }

  public static String loanStatus(String token, String loanId) {
    Response r = loan(token, loanId);
    return r.statusCode() == 200 ? r.path("status") : "HTTP_" + r.statusCode();
  }

  public static void awaitStatus(String token, String loanId, String status) {
    Awaitility.await("loan " + loanId + " -> " + status).atMost(CAP).pollInterval(Duration.ofMillis(500))
        .until(() -> status.equals(loanStatus(token, loanId)));
  }

  public static Response decide(String officerToken, String loanId, String outcome) {
    Map<String, Object> body = "REJECTED".equals(outcome)
        ? Map.of("outcome", outcome, "reasonCode", "POLICY") : Map.of("outcome", outcome);
    Response r = given().auth().oauth2(officerToken).contentType("application/json").body(body)
        .post(E2eEnv.serviceUrl("approval") + "/api/v1/approvals/" + loanId + "/decision");
    log("POST decision " + outcome + " " + loanId, r);
    return r;
  }

  /** Waits until the loan is decidable (WAITING_APPROVAL), then decides with a fresh retry-free call. */
  public static Response awaitAndDecide(String officerToken, String customerToken, String loanId, String outcome) {
    awaitStatus(customerToken, loanId, "WAITING_APPROVAL");
    Awaitility.await("approval queue shows " + loanId).atMost(CAP).pollInterval(Duration.ofMillis(500)).until(() -> {
      Response q = given().auth().oauth2(officerToken).get(E2eEnv.serviceUrl("approval") + "/api/v1/approvals/queue");
      return q.statusCode() == 200 && q.asString().contains(loanId);
    });
    return decide(officerToken, loanId, outcome);
  }

  public static List<Map<String, Object>> notifications(String loanId) {
    return given().auth().oauth2(Tokens.verifier())
        .get(E2eEnv.serviceUrl("notification") + "/internal/notifications?loanId=" + loanId)
        .then().statusCode(200).extract().as(new io.restassured.common.mapper.TypeRef<List<Map<String, Object>>>() {});
  }

  public static <T> T await(String what, Duration cap, Supplier<T> value, java.util.function.Predicate<T> ok) {
    Awaitility.await(what).atMost(cap).pollInterval(Duration.ofMillis(500)).until(() -> ok.test(value.get()));
    return value.get();
  }

  public static void log(String what, Response r) {
    EvidenceHooks.note(what + " -> " + r.statusCode() + " traceId=" + r.getHeader("X-Trace-Id") + "\n" + r.asString());
  }

  // ---- Keycloak admin (test fixture only) ----

  public static String keycloakAdminToken() {
    return given().contentType("application/x-www-form-urlencoded")
        .formParam("grant_type", "password").formParam("client_id", "admin-cli")
        .formParam("username", E2eEnv.get("KEYCLOAK_ADMIN")).formParam("password", E2eEnv.get("KEYCLOAK_ADMIN_PASSWORD"))
        .post(E2eEnv.keycloakUrl() + "/realms/master/protocol/openid-connect/token")
        .then().statusCode(200).extract().path("access_token");
  }

  private static Map<String, Object> realmRole(String adminToken, String role) {
    return given().auth().oauth2(adminToken).get(E2eEnv.keycloakUrl() + "/admin/realms/loan/roles/" + role)
        .then().statusCode(200).extract().as(new io.restassured.common.mapper.TypeRef<Map<String, Object>>() {});
  }

  public static void grantRealmRole(String userId, String role) {
    String t = keycloakAdminToken();
    given().auth().oauth2(t).contentType("application/json").body(List.of(realmRole(t, role)))
        .post(E2eEnv.keycloakUrl() + "/admin/realms/loan/users/" + userId + "/role-mappings/realm")
        .then().statusCode(204);
  }

  public static void revokeRealmRole(String userId, String role) {
    String t = keycloakAdminToken();
    given().auth().oauth2(t).contentType("application/json").body(List.of(realmRole(t, role)))
        .delete(E2eEnv.keycloakUrl() + "/admin/realms/loan/users/" + userId + "/role-mappings/realm")
        .then().statusCode(204);
  }
}
