package vn.abbank.lo.common.security;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Security settings shared by all services.
 * <ul>
 *   <li>{@code issuer}: fixed {@code iss} (http://localhost:8080/realms/loan); {@code jwkSetUri}: back-channel JWKS URL.
 *   <li>{@code audience}: this service's id, must be in the token {@code aud}.
 *   <li>{@code apiAllowedAzp}: clients allowed on /api/v1/**.
 *   <li>{@code internalAzp}: ant-pattern -> allowed {@code azp} list for /internal/**; no match means deny.
 * </ul>
 */
@ConfigurationProperties(prefix = "lo.security")
public class LoSecurityProperties {
  private String issuer;
  private String jwkSetUri;
  private String audience;
  private List<String> apiAllowedAzp = List.of("spa", "e2e-client");
  private Map<String, List<String>> internalAzp = new LinkedHashMap<>();
  private List<String> corsAllowedOrigins = List.of("http://localhost:4200");

  public String getIssuer() { return issuer; }
  public void setIssuer(String issuer) { this.issuer = issuer; }
  public String getJwkSetUri() { return jwkSetUri; }
  public void setJwkSetUri(String jwkSetUri) { this.jwkSetUri = jwkSetUri; }
  public String getAudience() { return audience; }
  public void setAudience(String audience) { this.audience = audience; }
  public List<String> getApiAllowedAzp() { return apiAllowedAzp; }
  public void setApiAllowedAzp(List<String> apiAllowedAzp) { this.apiAllowedAzp = apiAllowedAzp; }
  public Map<String, List<String>> getInternalAzp() { return internalAzp; }
  public void setInternalAzp(Map<String, List<String>> internalAzp) { this.internalAzp = internalAzp; }
  public List<String> getCorsAllowedOrigins() { return corsAllowedOrigins; }
  public void setCorsAllowedOrigins(List<String> corsAllowedOrigins) { this.corsAllowedOrigins = corsAllowedOrigins; }
}
