package vn.abbank.lo.common.keycloak;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import vn.abbank.lo.common.security.ServiceTokenProvider;

/** Thin Keycloak Admin REST client (Keycloak is the only IdP; research B1). */
@Component
public class KeycloakAdminClient {

  private final RestClient http;
  private final ServiceTokenProvider tokens;
  private final String realmBase;

  public KeycloakAdminClient(
      RestClient.Builder builder,
      ServiceTokenProvider tokens,
      @Value("${lo.keycloak.base-url:http://keycloak:8080}") String baseUrl,
      @Value("${lo.keycloak.realm:loan}") String realm) {
    this.http = builder.build();
    this.tokens = tokens;
    this.realmBase = baseUrl + "/admin/realms/" + realm;
  }

  public JsonNode getUser(String sub) {
    return http.get().uri(realmBase + "/users/{id}", sub)
        .header("Authorization", "Bearer " + tokens.bearer())
        .retrieve().body(JsonNode.class);
  }

  /** Effective realm roles (composite roles and groups included). */
  public List<String> effectiveRealmRoles(String sub) {
    JsonNode roles = http.get().uri(realmBase + "/users/{id}/role-mappings/realm/composite", sub)
        .header("Authorization", "Bearer " + tokens.bearer())
        .retrieve().body(JsonNode.class);
    List<String> names = new ArrayList<>();
    roles.forEach(r -> names.add(r.get("name").asText()));
    return names;
  }

  public void setEnabled(String sub, boolean enabled) {
    http.put().uri(realmBase + "/users/{id}", sub)
        .header("Authorization", "Bearer " + tokens.bearer())
        .contentType(MediaType.APPLICATION_JSON)
        .body(Map.of("enabled", enabled))
        .retrieve().toBodilessEntity();
  }

  /** Creates a user with a non-temporary password and returns the new user's id (the JWT sub). */
  public String createUser(String username, String email, String fullName, String password) {
    ObjectNode user = new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode();
    user.put("username", username);
    user.put("email", email);
    user.put("emailVerified", true);
    user.put("enabled", true);
    String[] parts = fullName == null ? new String[] {""} : fullName.trim().split("\\s+", 2);
    user.put("firstName", parts[0]);
    user.put("lastName", parts.length > 1 ? parts[1] : parts[0]);
    ObjectNode cred = user.putArray("credentials").addObject();
    cred.put("type", "password");
    cred.put("value", password);
    cred.put("temporary", false);
    var response = http.post().uri(realmBase + "/users")
        .header("Authorization", "Bearer " + tokens.bearer())
        .contentType(MediaType.APPLICATION_JSON)
        .body(user)
        .retrieve().toBodilessEntity();
    String location = response.getHeaders().getFirst("Location");
    return location.substring(location.lastIndexOf('/') + 1);
  }

  public void grantRealmRole(String sub, String role) {
    JsonNode rep = roleRepresentation(role);
    http.post().uri(realmBase + "/users/{id}/role-mappings/realm", sub)
        .header("Authorization", "Bearer " + tokens.bearer())
        .contentType(MediaType.APPLICATION_JSON)
        .body(List.of(rep))
        .retrieve().toBodilessEntity();
  }

  public void revokeRealmRole(String sub, String role) {
    JsonNode rep = roleRepresentation(role);
    http.method(org.springframework.http.HttpMethod.DELETE)
        .uri(realmBase + "/users/{id}/role-mappings/realm", sub)
        .header("Authorization", "Bearer " + tokens.bearer())
        .contentType(MediaType.APPLICATION_JSON)
        .body(List.of(rep))
        .retrieve().toBodilessEntity();
  }

  /** Revokes every session so an old token cannot outlive a role change. */
  public void logout(String sub) {
    http.post().uri(realmBase + "/users/{id}/logout", sub)
        .header("Authorization", "Bearer " + tokens.bearer())
        .retrieve().toBodilessEntity();
  }

  private JsonNode roleRepresentation(String role) {
    return http.get().uri(realmBase + "/roles/{name}", role)
        .header("Authorization", "Bearer " + tokens.bearer())
        .retrieve().body(JsonNode.class);
  }
}
