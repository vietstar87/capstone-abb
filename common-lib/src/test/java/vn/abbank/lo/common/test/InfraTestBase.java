package vn.abbank.lo.common.test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.MountableFile;
import java.time.Duration;
import org.testcontainers.kafka.KafkaContainer;

/**
 * Real PostgreSQL, Kafka and Keycloak for integration tests (T-01: no embedded broker, no mocked JWT decoder).
 * Containers are JVM-wide singletons started on first use. Shared with services through the common-lib test-jar.
 */
public final class InfraTestBase {

  public static final String REALM = "loan";
  public static final Map<String, String> REALM_VALUES = Map.ofEntries(
      Map.entry("LOAN_SERVICE_CLIENT_SECRET", "test-loan-service-secret"),
      Map.entry("APPROVAL_SERVICE_CLIENT_SECRET", "test-approval-service-secret"),
      Map.entry("CUSTOMER_SERVICE_CLIENT_SECRET", "test-customer-service-secret"),
      Map.entry("ADMIN_SERVICE_CLIENT_SECRET", "test-admin-service-secret"),
      Map.entry("E2E_VERIFIER_CLIENT_SECRET", "test-e2e-verifier-secret"),
      Map.entry("SEED_CUSTOMER_USERNAME", "customer1"),
      Map.entry("SEED_CUSTOMER_PASSWORD", "Customer-pass-1"),
      Map.entry("SEED_OFFICER_USERNAME", "officer1"),
      Map.entry("SEED_OFFICER_PASSWORD", "Officer-pass-1"),
      Map.entry("SEED_ADMIN_USERNAME", "admin1"),
      Map.entry("SEED_ADMIN_PASSWORD", "Admin-pass-1"));

  private static PostgreSQLContainer<?> postgres;
  private static KafkaContainer kafka;
  private static GenericContainer<?> keycloak;

  private InfraTestBase() {}

  public static synchronized PostgreSQLContainer<?> postgres() {
    if (postgres == null) {
      postgres = new PostgreSQLContainer<>("postgres:16").withDatabaseName("loan");
      postgres.start();
    }
    return postgres;
  }

  public static synchronized KafkaContainer kafka() {
    if (kafka == null) {
      kafka = new KafkaContainer("apache/kafka:3.8.0");
      kafka.start();
    }
    return kafka;
  }

  /** Keycloak with the realm rendered from deploy/keycloak/realm-template.json using fixed test values. */
  public static synchronized GenericContainer<?> keycloak() {
    if (keycloak == null) {
      Path realm = renderRealm();
      GenericContainer<?> kc = new GenericContainer<>("quay.io/keycloak/keycloak:26.0")
          .withEnv("KC_BOOTSTRAP_ADMIN_USERNAME", "admin")
          .withEnv("KC_BOOTSTRAP_ADMIN_PASSWORD", "admin")
          .withCopyFileToContainer(MountableFile.forHostPath(realm), "/opt/keycloak/data/import/loan-realm.json")
          .withCommand("start-dev", "--import-realm")
          .withExposedPorts(8080)
          .waitingFor(Wait.forHttp("/realms/" + REALM).forPort(8080).withStartupTimeout(Duration.ofMinutes(3)));
      kc.start();
      keycloak = kc;
    }
    return keycloak;
  }

  /** Base URL of Keycloak as seen from the test JVM, e.g. http://localhost:55123 */
  public static String authServerUrl() {
    GenericContainer<?> kc = keycloak();
    return "http://" + kc.getHost() + ":" + kc.getMappedPort(8080);
  }

  public static String issuer() {
    return authServerUrl() + "/realms/" + REALM;
  }

  /** Database + Kafka properties; the same user acts as migrator and app in tests. */
  public static void registerDatabaseAndKafka(DynamicPropertyRegistry r, String schema) {
    PostgreSQLContainer<?> pg = postgres();
    r.add("DB_URL", pg::getJdbcUrl);
    r.add("DB_SCHEMA", () -> schema);
    r.add("DB_MIGRATOR_USER", pg::getUsername);
    r.add("DB_MIGRATOR_PASSWORD", pg::getPassword);
    r.add("DB_APP_USER", pg::getUsername);
    r.add("DB_APP_PASSWORD", pg::getPassword);
    r.add("KAFKA_BOOTSTRAP_SERVERS", kafka()::getBootstrapServers);
  }

  public static void registerKeycloak(DynamicPropertyRegistry r, String audience) {
    r.add("lo.security.issuer", InfraTestBase::issuer);
    r.add("lo.security.jwk-set-uri", () -> issuer() + "/protocol/openid-connect/certs");
    r.add("lo.security.audience", () -> audience);
  }

  /** Resolves a repo-relative path from any module directory (common-lib, services/*, e2e). */
  public static Path findUp(String relative) {
    Path dir = Path.of("").toAbsolutePath();
    while (dir != null) {
      Path candidate = dir.resolve(relative);
      if (Files.exists(candidate)) {
        return candidate;
      }
      dir = dir.getParent();
    }
    throw new IllegalStateException("cannot find " + relative + " above " + Path.of("").toAbsolutePath());
  }

  private static Path renderRealm() {
    try {
      String template = Files.readString(findUp("deploy/keycloak/realm-template.json"));
      Matcher m = Pattern.compile("\\$\\{([A-Z0-9_]+)}").matcher(template);
      StringBuilder out = new StringBuilder();
      while (m.find()) {
        String value = REALM_VALUES.get(m.group(1));
        if (value == null) {
          throw new IllegalStateException("no test value for " + m.group(1));
        }
        m.appendReplacement(out, Matcher.quoteReplacement(value));
      }
      m.appendTail(out);
      Path target = Path.of("target/test-classes/test-realm.json");
      Files.createDirectories(target.getParent());
      Files.writeString(target, out.toString());
      return target.toAbsolutePath();
    } catch (IOException e) {
      throw new IllegalStateException("cannot render realm", e);
    }
  }
}
