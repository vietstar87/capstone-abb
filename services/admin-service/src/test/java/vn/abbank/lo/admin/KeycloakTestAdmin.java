package vn.abbank.lo.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import vn.abbank.lo.common.test.InfraTestBase;
import vn.abbank.lo.common.test.TokenFactory;

/**
 * Direct Keycloak access with the master administrator, used only to set up users and to read the truth back. The
 * Admin service itself always goes through its own service account (admin-service-client).
 */
final class KeycloakTestAdmin {

  static final String PASSWORD = "Test-pass-1";
  private static final HttpClient HTTP = HttpClient.newHttpClient();
  private static final ObjectMapper M = new ObjectMapper();

  record Account(String id, String username) {
    String token() {
      return TokenFactory.user(username, PASSWORD);
    }
  }

  private KeycloakTestAdmin() {}

  static Account createUser(String... roles) {
    try {
      String username = "it-" + UUID.randomUUID().toString().substring(0, 12);
      ObjectNode user = M.createObjectNode();
      user.put("username", username).put("email", username + "@example.test").put("firstName", "It")
          .put("lastName", "User").put("enabled", true).put("emailVerified", true);
      ObjectNode cred = user.putArray("credentials").addObject();
      cred.put("type", "password").put("value", PASSWORD).put("temporary", false);
      HttpResponse<String> res = send("POST", "/users", M.writeValueAsString(user));
      if (res.statusCode() != 201) {
        throw new IllegalStateException("create user: " + res.statusCode() + " " + res.body());
      }
      String loc = res.headers().firstValue("Location").orElseThrow();
      Account account = new Account(loc.substring(loc.lastIndexOf('/') + 1), username);
      for (String role : roles) {
        grant(account.id(), role);
      }
      return account;
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  static void grant(String id, String role) throws Exception {
    check(send("POST", "/users/" + id + "/role-mappings/realm", M.writeValueAsString(List.of(role(role)))));
  }

  /** Effective realm roles as Keycloak sees them right now. */
  static List<String> effectiveRoles(String id) throws Exception {
    HttpResponse<String> res = send("GET", "/users/" + id + "/role-mappings/realm/composite", null);
    check(res);
    List<String> names = new ArrayList<>();
    M.readTree(res.body()).forEach(r -> names.add(r.get("name").asText()));
    return names;
  }

  static int sessionCount(String id) throws Exception {
    HttpResponse<String> res = send("GET", "/users/" + id + "/sessions", null);
    check(res);
    return M.readTree(res.body()).size();
  }

  static boolean enabled(String id) throws Exception {
    HttpResponse<String> res = send("GET", "/users/" + id, null);
    check(res);
    return M.readTree(res.body()).path("enabled").asBoolean();
  }

  static String subject(String token) throws Exception {
    return M.readTree(Base64.getUrlDecoder().decode(token.split("\\.")[1])).get("sub").asText();
  }

  private static JsonNode role(String name) throws Exception {
    return M.readTree(send("GET", "/roles/" + name, null).body());
  }

  private static void check(HttpResponse<String> r) {
    if (r.statusCode() / 100 != 2) {
      throw new IllegalStateException(r.statusCode() + " " + r.body());
    }
  }

  private static HttpResponse<String> send(String method, String path, String body) throws Exception {
    HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(InfraTestBase.authServerUrl() + "/admin/realms/loan" + path))
        .header("Authorization", "Bearer " + masterToken()).header("Content-Type", "application/json")
        .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
    return HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString());
  }

  private static String masterToken() throws Exception {
    HttpResponse<String> res = HTTP.send(HttpRequest.newBuilder(
            URI.create(InfraTestBase.authServerUrl() + "/realms/master/protocol/openid-connect/token"))
        .header("Content-Type", "application/x-www-form-urlencoded")
        .POST(HttpRequest.BodyPublishers.ofString("grant_type=password&client_id=admin-cli&username=admin&password=admin"))
        .build(), HttpResponse.BodyHandlers.ofString());
    return M.readTree(res.body()).get("access_token").asText();
  }
}
