package vn.abbank.lo.e2e.support;

import static io.restassured.RestAssured.given;

import io.restassured.response.Response;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Creates throw-away users through the Keycloak Admin REST API (permanent password, temporary=false), so each
 * scenario owns its customer (research.md B2). No database access. The Admin Service endpoint replaces this only in
 * the US7 feature.
 */
public final class KeycloakUserFactory {

  public record TestUser(String id, String username, String password) {
    public String token() { return Tokens.user(username, password); }
  }

  private KeycloakUserFactory() {}

  private static String adminToken() {
    return given().contentType("application/x-www-form-urlencoded")
        .formParam("grant_type", "password").formParam("client_id", "admin-cli")
        .formParam("username", E2eEnv.get("KEYCLOAK_ADMIN")).formParam("password", E2eEnv.get("KEYCLOAK_ADMIN_PASSWORD"))
        .post(E2eEnv.keycloakUrl() + "/realms/master/protocol/openid-connect/token")
        .then().statusCode(200).extract().path("access_token");
  }

  private static String admin(String path) {
    return E2eEnv.keycloakUrl() + "/admin/realms/loan" + path;
  }

  public static TestUser createCustomer() { return create("CUSTOMER"); }
  public static TestUser createOfficer() { return create("OFFICER"); }

  public static TestUser create(String role) {
    String username = role.toLowerCase() + "-" + UUID.randomUUID().toString().substring(0, 8);
    String password = "Pw-" + UUID.randomUUID();
    String token = adminToken();
    Response created = given().auth().oauth2(token).contentType("application/json")
        .body(Map.of("username", username, "enabled", true, "email", username + "@example.test",
            "emailVerified", true, "firstName", "E2E", "lastName", username,
            "credentials", List.of(Map.of("type", "password", "value", password, "temporary", false))))
        .post(admin("/users"));
    created.then().statusCode(201);
    String location = created.getHeader("Location");
    String id = location.substring(location.lastIndexOf('/') + 1);
    Map<String, Object> roleRep = given().auth().oauth2(token).get(admin("/roles/" + role)).then().statusCode(200)
        .extract().as(new io.restassured.common.mapper.TypeRef<Map<String, Object>>() {});
    given().auth().oauth2(token).contentType("application/json").body(List.of(roleRep))
        .post(admin("/users/" + id + "/role-mappings/realm")).then().statusCode(204);
    return new TestUser(id, username, password);
  }

  /** Disables the account in Keycloak (FR-005: inactive customer). */
  public static void disable(TestUser user) {
    given().auth().oauth2(adminToken()).contentType("application/json").body(Map.of("enabled", false))
        .put(admin("/users/" + user.id())).then().statusCode(204);
  }
}
