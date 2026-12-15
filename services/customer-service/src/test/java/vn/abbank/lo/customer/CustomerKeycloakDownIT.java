package vn.abbank.lo.customer;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import vn.abbank.lo.common.test.InfraTestBase;
import vn.abbank.lo.common.test.TokenFactory;

/** Incoming tokens still validate (JWKS is up) but the Keycloak Admin endpoint is unreachable. */
@SpringBootTest(classes = CustomerApplication.class, webEnvironment = WebEnvironment.RANDOM_PORT)
@Tag("BR-06")
class CustomerKeycloakDownIT {

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    PostgreSQLContainer<?> pg = InfraTestBase.postgres();
    r.add("DB_URL", pg::getJdbcUrl);
    r.add("DB_SCHEMA", () -> "public");
    r.add("DB_MIGRATOR_USER", pg::getUsername);
    r.add("DB_MIGRATOR_PASSWORD", pg::getPassword);
    r.add("DB_APP_USER", pg::getUsername);
    r.add("DB_APP_PASSWORD", pg::getPassword);
    InfraTestBase.registerKeycloak(r, "customer-service");
    r.add("lo.keycloak.base-url", () -> "http://localhost:1");
    r.add("lo.service-auth.token-uri", () -> "http://localhost:1/token");
    r.add("lo.service-auth.client-secret", () -> "x");
  }

  @Value("${local.server.port}") int port;
  @Autowired JdbcClient jdbc;

  @Test
  void keycloakDownIsServiceUnavailableNeverEligible() throws Exception {
    UUID sub = UUID.randomUUID();
    HttpResponse<String> res = HttpClient.newHttpClient().send(
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/internal/customers/" + sub + "/eligibility"))
            .header("Authorization", "Bearer " + TokenFactory.service("loan-service-client", "test-loan-service-secret"))
            .build(),
        HttpResponse.BodyHandlers.ofString());
    assertThat(res.statusCode()).isEqualTo(503);
    JsonNode body = new com.fasterxml.jackson.databind.ObjectMapper().readTree(res.body());
    assertThat(body.get("code").asText()).isEqualTo("DEPENDENCY_UNAVAILABLE");
    assertThat(body.has("active")).isFalse();
    assertThat(jdbc.sql("SELECT count(*) FROM customer WHERE id = :i").param("i", sub).query(Long.class).single()).isZero();
  }
}
