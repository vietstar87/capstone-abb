package vn.abbank.lo.customer;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Base64;
import java.util.UUID;
import vn.abbank.lo.common.test.InfraTestBase;

/** Test-only Keycloak administration through the master realm (creates/disables throw-away users). */
final class KcAdmin {
  private static final HttpClient HTTP = HttpClient.newHttpClient();
  private static final ObjectMapper M = new ObjectMapper();

  private KcAdmin() {}

  static String subOf(String token) throws Exception {
    return M.readTree(Base64.getUrlDecoder().decode(token.split("\\.")[1])).get("sub").asText();
  }

  private static String masterToken() throws Exception {
    HttpResponse<String> res = HTTP.send(HttpRequest.newBuilder(
            URI.create(InfraTestBase.authServerUrl() + "/realms/master/protocol/openid-connect/token"))
        .header("Content-Type", "application/x-www-form-urlencoded")
        .POST(HttpRequest.BodyPublishers.ofString("grant_type=password&client_id=admin-cli&username=admin&password=admin"))
        .build(), HttpResponse.BodyHandlers.ofString());
    return M.readTree(res.body()).get("access_token").asText();
  }

  /** Creates an enabled user with the given password; returns the user id (= JWT sub). */
  static String createUser(String username, String password) throws Exception {
    String body = M.writeValueAsString(M.readTree("""
        {"username":"%s","email":"%s@loan.example.test","emailVerified":true,"enabled":true,
         "firstName":"Nguyen","lastName":"Test %s",         "credentials":[{"type":"password","value":"%s","temporary":false}]}
        """.formatted(username, username, username, password)));
    HttpResponse<String> res = HTTP.send(HttpRequest.newBuilder(
            URI.create(InfraTestBase.authServerUrl() + "/admin/realms/loan/users"))
        .header("Authorization", "Bearer " + masterToken()).header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    if (res.statusCode() != 201) {
      throw new IllegalStateException("create user failed: " + res.statusCode() + " " + res.body());
    }
    String loc = res.headers().firstValue("Location").orElseThrow();
    String id = loc.substring(loc.lastIndexOf('/') + 1);
    grantCustomerRole(id);
    return id;
  }

  private static void grantCustomerRole(String id) throws Exception {
    String base = InfraTestBase.authServerUrl() + "/admin/realms/loan";
    String admin = masterToken();
    String role = HTTP.send(HttpRequest.newBuilder(URI.create(base + "/roles/CUSTOMER"))
        .header("Authorization", "Bearer " + admin).GET().build(), HttpResponse.BodyHandlers.ofString()).body();
    HttpResponse<String> res = HTTP.send(HttpRequest.newBuilder(URI.create(base + "/users/" + id + "/role-mappings/realm"))
        .header("Authorization", "Bearer " + admin).header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString("[" + role + "]")).build(), HttpResponse.BodyHandlers.ofString());
    if (res.statusCode() != 204) {
      throw new IllegalStateException("grant role failed: " + res.statusCode() + " " + res.body());
    }
  }

  static void setEnabled(String id, boolean enabled) throws Exception {
    HttpResponse<String> res = HTTP.send(HttpRequest.newBuilder(
            URI.create(InfraTestBase.authServerUrl() + "/admin/realms/loan/users/" + id))
        .header("Authorization", "Bearer " + masterToken()).header("Content-Type", "application/json")
        .PUT(HttpRequest.BodyPublishers.ofString("{\"enabled\":" + enabled + "}")).build(),
        HttpResponse.BodyHandlers.ofString());
    if (res.statusCode() != 204) {
      throw new IllegalStateException("update user failed: " + res.statusCode() + " " + res.body());
    }
  }

  static String uniqueName() {
    return "it-" + UUID.randomUUID().toString().substring(0, 8);
  }

  static JsonNode json(String s) throws Exception {
    return M.readTree(s);
  }
}
