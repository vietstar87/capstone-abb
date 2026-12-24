package vn.abbank.lo.common.test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.stream.Collectors;

/** Gets real tokens from the Keycloak test container (user password grant, service client_credentials). */
public final class TokenFactory {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final HttpClient HTTP = HttpClient.newHttpClient();

  private TokenFactory() {}

  private static String tokenUrl() {
    return InfraTestBase.issuer() + "/protocol/openid-connect/token";
  }

  /** Direct-access-grant login through client {@code e2e-client} (azp=e2e-client, carries a user session). */
  public static String user(String username, String password) {
    return post(Map.of("grant_type", "password", "client_id", "e2e-client", "username", username, "password", password));
  }

  public static String service(String clientId, String secret) {
    return post(Map.of("grant_type", "client_credentials", "client_id", clientId, "client_secret", secret));
  }

  private static String post(Map<String, String> form) {
    try {
      String body = form.entrySet().stream()
          .map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
          .collect(Collectors.joining("&"));
      HttpResponse<String> res = HTTP.send(
          HttpRequest.newBuilder(URI.create(tokenUrl()))
              .header("Content-Type", "application/x-www-form-urlencoded")
              .POST(HttpRequest.BodyPublishers.ofString(body)).build(),
          HttpResponse.BodyHandlers.ofString());
      if (res.statusCode() != 200) {
        throw new IllegalStateException("token request failed: " + res.statusCode() + " " + res.body());
      }
      JsonNode json = MAPPER.readTree(res.body());
      return json.get("access_token").asText();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
