package vn.abbank.lo.admin.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import vn.abbank.lo.common.security.ServiceTokenProvider;

/**
 * Grants/revokes realm roles using only the rights the realm template gives {@code admin-service-client}
 * (manage-users, view-users, query-users). {@code KeycloakAdminClient.grantRealmRole} looks the role up with
 * {@code GET /roles/{name}}, which Keycloak answers with 403 unless the account also holds {@code view-realm}; here the
 * role representation is taken from the user's own role mappings ({@code .../role-mappings/realm/available} for a grant,
 * {@code .../role-mappings/realm} for a revoke), which view-users already allows.
 */
@Component
public class RealmRoleMappings {

  private final RestClient http;
  private final ServiceTokenProvider tokens;
  private final String realmBase;

  public RealmRoleMappings(
      RestClient.Builder builder,
      ServiceTokenProvider tokens,
      @Value("${lo.keycloak.base-url:http://keycloak:8080}") String baseUrl,
      @Value("${lo.keycloak.realm:loan}") String realm) {
    this.http = builder.build();
    this.tokens = tokens;
    this.realmBase = baseUrl + "/admin/realms/" + realm;
  }

  /** @return false when the user already holds the role directly (nothing to do) */
  public boolean grant(String sub, String role) {
    JsonNode rep = find(sub, "available", role);
    if (rep == null) {
      return false;
    }
    http.post().uri(realmBase + "/users/{id}/role-mappings/realm", sub)
        .header("Authorization", "Bearer " + tokens.bearer())
        .contentType(MediaType.APPLICATION_JSON).body(List.of(rep))
        .retrieve().toBodilessEntity();
    return true;
  }

  /** @return false when the user does not hold the role directly (nothing to remove) */
  public boolean revoke(String sub, String role) {
    JsonNode rep = find(sub, "", role);
    if (rep == null) {
      return false;
    }
    http.method(HttpMethod.DELETE).uri(realmBase + "/users/{id}/role-mappings/realm", sub)
        .header("Authorization", "Bearer " + tokens.bearer())
        .contentType(MediaType.APPLICATION_JSON).body(List.of(rep))
        .retrieve().toBodilessEntity();
    return true;
  }

  private JsonNode find(String sub, String view, String role) {
    String suffix = view.isEmpty() ? "" : "/" + view;
    JsonNode roles = http.get().uri(realmBase + "/users/{id}/role-mappings/realm" + suffix, sub)
        .header("Authorization", "Bearer " + tokens.bearer())
        .retrieve().body(JsonNode.class);
    for (JsonNode r : roles) {
      if (role.equals(r.path("name").asText())) {
        return r;
      }
    }
    return null;
  }
}
