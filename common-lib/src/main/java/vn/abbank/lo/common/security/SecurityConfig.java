package vn.abbank.lo.common.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import vn.abbank.lo.common.error.GlobalExceptionHandler;

/**
 * Two filter chains (research B1): /api/v1/** for user tokens issued to the SPA, /internal/** for service tokens.
 * Every service validates issuer, signature, expiry and audience itself (no gateway).
 */
@Configuration
@EnableMethodSecurity
@EnableConfigurationProperties(LoSecurityProperties.class)
public class SecurityConfig {

  private static final String SERVICE_ROLE = "ROLE_SERVICE";

  @Bean
  JwtDecoder jwtDecoder(LoSecurityProperties props) {
    NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(props.getJwkSetUri()).build();
    OAuth2TokenValidator<Jwt> issuer = JwtValidators.createDefaultWithIssuer(props.getIssuer());
    OAuth2TokenValidator<Jwt> audience = jwt -> {
      List<String> aud = jwt.getAudience();
      if (aud != null && aud.contains(props.getAudience())) {
        return OAuth2TokenValidatorResult.success();
      }
      return OAuth2TokenValidatorResult.failure(
          new OAuth2Error("invalid_token", "audience does not include " + props.getAudience(), null));
    };
    decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(issuer, audience));
    return decoder;
  }

  @Bean
  JwtAuthenticationConverter jwtAuthenticationConverter() {
    JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
    converter.setJwtGrantedAuthoritiesConverter(SecurityConfig::realmRoles);
    return converter;
  }

  /** realm_access.roles -> ROLE_x (security converter shared by all services). */
  public static Collection<GrantedAuthority> realmRoles(Jwt jwt) {
    Object realm = jwt.getClaims().get("realm_access");
    if (realm instanceof Map<?, ?> m && m.get("roles") instanceof Collection<?> roles) {
      return roles.stream()
          .map(r -> (GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + r))
          .collect(Collectors.toList());
    }
    return List.of();
  }

  @Bean
  @Order(1)
  SecurityFilterChain internalChain(
      HttpSecurity http, LoSecurityProperties props, JwtAuthenticationConverter conv, ObjectMapper mapper)
      throws Exception {
    AntPathMatcher matcher = new AntPathMatcher();
    AuthorizationManager<RequestAuthorizationContext> manager = (auth, ctx) -> {
      Authentication a = auth.get();
      if (!(a != null && a.isAuthenticated() && a.getPrincipal() instanceof Jwt jwt)) {
        return new AuthorizationDecision(false);
      }
      boolean service = a.getAuthorities().stream().anyMatch(g -> SERVICE_ROLE.equals(g.getAuthority()));
      String azp = jwt.getClaimAsString("azp");
      boolean userSession = jwt.hasClaim("sid") || "spa".equals(azp);
      String path = ctx.getRequest().getRequestURI();
      boolean azpAllowed = props.getInternalAzp().entrySet().stream()
          .filter(e -> matcher.match(e.getKey(), path))
          .anyMatch(e -> e.getValue().contains(azp));
      return new AuthorizationDecision(service && !userSession && azpAllowed);
    };
    http.securityMatcher("/internal/**")
        .csrf(c -> c.disable())
        .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(a -> a.anyRequest().access(manager))
        .oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(conv))
            .authenticationEntryPoint((req, res, ex) -> write(res, mapper, HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Chưa xác thực"))
            .accessDeniedHandler((req, res, ex) -> write(res, mapper, HttpStatus.FORBIDDEN, "FORBIDDEN", "Không có quyền thực hiện thao tác này")))
        .exceptionHandling(e -> e
            .authenticationEntryPoint((req, res, ex) -> write(res, mapper, HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Chưa xác thực"))
            .accessDeniedHandler((req, res, ex) -> write(res, mapper, HttpStatus.FORBIDDEN, "FORBIDDEN", "Không có quyền thực hiện thao tác này")));
    return http.build();
  }

  @Bean
  @Order(2)
  SecurityFilterChain apiChain(
      HttpSecurity http,
      LoSecurityProperties props,
      JwtAuthenticationConverter conv,
      @org.springframework.beans.factory.annotation.Qualifier("loCorsConfigurationSource") CorsConfigurationSource cors,
      ObjectMapper mapper)
      throws Exception {
    AuthorizationManager<RequestAuthorizationContext> manager = (auth, ctx) -> {
      Authentication a = auth.get();
      if (!(a != null && a.isAuthenticated() && a.getPrincipal() instanceof Jwt jwt)) {
        return new AuthorizationDecision(false);
      }
      boolean service = a.getAuthorities().stream().anyMatch(g -> SERVICE_ROLE.equals(g.getAuthority()));
      return new AuthorizationDecision(!service && props.getApiAllowedAzp().contains(jwt.getClaimAsString("azp")));
    };
    http.securityMatcher("/api/**")
        .cors(c -> c.configurationSource(cors))
        .csrf(c -> c.disable())
        .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(a -> a.requestMatchers(HttpMethod.OPTIONS, "/api/**").permitAll().anyRequest().access(manager))
        .oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(conv))
            .authenticationEntryPoint((req, res, ex) -> write(res, mapper, HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Chưa xác thực"))
            .accessDeniedHandler((req, res, ex) -> write(res, mapper, HttpStatus.FORBIDDEN, "FORBIDDEN", "Không có quyền thực hiện thao tác này")))
        .exceptionHandling(e -> e
            .authenticationEntryPoint((req, res, ex) -> write(res, mapper, HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Chưa xác thực"))
            .accessDeniedHandler((req, res, ex) -> write(res, mapper, HttpStatus.FORBIDDEN, "FORBIDDEN", "Không có quyền thực hiện thao tác này")));
    return http.build();
  }

  @Bean
  @Order(3)
  SecurityFilterChain otherChain(HttpSecurity http) throws Exception {
    http.csrf(c -> c.disable())
        .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(a -> a
            .requestMatchers("/actuator/health/**", "/actuator/info").permitAll()
            .anyRequest().denyAll());
    return http.build();
  }

  @Bean
  CorsConfigurationSource loCorsConfigurationSource(LoSecurityProperties props) {
    CorsConfiguration c = new CorsConfiguration();
    c.setAllowedOrigins(props.getCorsAllowedOrigins()); // exact allowlist, never "*"
    c.setAllowedMethods(List.of("GET", "POST", "DELETE", "OPTIONS"));
    c.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key"));
    c.setExposedHeaders(List.of("X-Trace-Id"));
    c.setAllowCredentials(false);
    c.setMaxAge(600L);
    UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
    source.registerCorsConfiguration("/api/**", c);
    return source;
  }

  private static void write(
      jakarta.servlet.http.HttpServletResponse res, ObjectMapper mapper, HttpStatus status, String code, String msg)
      throws java.io.IOException {
    res.setStatus(status.value());
    res.setContentType(MediaType.APPLICATION_JSON_VALUE);
    mapper.copy().findAndRegisterModules()
        .disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
        .writeValue(res.getOutputStream(), GlobalExceptionHandler.envelope(code, msg, List.of()));
  }
}
