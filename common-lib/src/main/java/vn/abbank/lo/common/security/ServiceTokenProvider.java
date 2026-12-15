package vn.abbank.lo.common.security;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

/** OAuth2 client_credentials token for service-to-service calls and Keycloak Admin REST (cached until expiry). */
@Component
public class ServiceTokenProvider {

  private final RestClient http;
  private final String tokenUri;
  private final String clientId;
  private final String clientSecret;
  private volatile String token;
  private volatile Instant expiresAt = Instant.EPOCH;

  public ServiceTokenProvider(
      RestClient.Builder builder,
      @Value("${lo.service-auth.token-uri:}") String tokenUri,
      @Value("${lo.service-auth.client-id:}") String clientId,
      @Value("${lo.service-auth.client-secret:}") String clientSecret) {
    this.http = builder.build();
    this.tokenUri = tokenUri;
    this.clientId = clientId;
    this.clientSecret = clientSecret;
  }

  public synchronized String bearer() {
    if (token == null || Instant.now().isAfter(expiresAt.minusSeconds(15))) {
      MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
      form.add("grant_type", "client_credentials");
      form.add("client_id", clientId);
      form.add("client_secret", clientSecret);
      JsonNode body = http.post().uri(tokenUri).contentType(MediaType.APPLICATION_FORM_URLENCODED)
          .body(form).retrieve().body(JsonNode.class);
      token = body.get("access_token").asText();
      expiresAt = Instant.now().plusSeconds(body.get("expires_in").asLong(60));
    }
    return token;
  }

  /** Forces a refresh on the next call (e.g. after a 401). */
  public synchronized void invalidate() {
    token = null;
  }
}
