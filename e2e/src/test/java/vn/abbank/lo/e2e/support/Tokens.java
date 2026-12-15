package vn.abbank.lo.e2e.support;

import static io.restassured.RestAssured.given;

/** Real Keycloak tokens (no mocks). Users log in through e2e-client (password grant), services through client_credentials. */
public final class Tokens {

  private Tokens() {}

  private static String tokenUrl(String realm) {
    return E2eEnv.keycloakUrl() + "/realms/" + realm + "/protocol/openid-connect/token";
  }

  public static String user(String username, String password) {
    return given().contentType("application/x-www-form-urlencoded")
        .formParam("grant_type", "password").formParam("client_id", "e2e-client")
        .formParam("username", username).formParam("password", password)
        .post(tokenUrl("loan")).then().statusCode(200).extract().path("access_token");
  }

  public static String service(String clientId, String secret) {
    return given().contentType("application/x-www-form-urlencoded")
        .formParam("grant_type", "client_credentials").formParam("client_id", clientId)
        .formParam("client_secret", secret)
        .post(tokenUrl("loan")).then().statusCode(200).extract().path("access_token");
  }

  public static String verifier() {
    return service("e2e-verifier", E2eEnv.get("E2E_VERIFIER_CLIENT_SECRET"));
  }

  public static String seededCustomer() { return user(E2eEnv.get("SEED_CUSTOMER_USERNAME"), E2eEnv.get("SEED_CUSTOMER_PASSWORD")); }
  public static String seededOfficer() { return user(E2eEnv.get("SEED_OFFICER_USERNAME"), E2eEnv.get("SEED_OFFICER_PASSWORD")); }
  public static String seededAdmin() { return user(E2eEnv.get("SEED_ADMIN_USERNAME"), E2eEnv.get("SEED_ADMIN_PASSWORD")); }
}
