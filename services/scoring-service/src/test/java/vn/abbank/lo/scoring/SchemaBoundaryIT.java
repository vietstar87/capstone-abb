package vn.abbank.lo.scoring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import liquibase.Liquibase;
import liquibase.database.Database;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;
import vn.abbank.lo.common.test.InfraTestBase;

/**
 * T-03 / BR-11: a PostgreSQL initialised with the real deploy/postgres/init scripts, this service's Liquibase run
 * as scoring_migrator, then probed as scoring_app: every other service schema is off limits, also through JOIN and view
 * attempts. Passwords below are test values only.
 */
@Tag("BR-11")
@Tag("T-03")
class SchemaBoundaryIT {

  private static final String SVC = "scoring";
  private static final String OWN = SVC + "_svc";
  private static final List<String> SERVICES =
      List.of("customer", "loan", "scoring", "approval", "disbursement", "notification", "admin");
  private static final String PERMISSION_DENIED = "42501";

  private static PostgreSQLContainer<?> pg;
  private static String url;

  @BeforeAll
  static void start() throws Exception {
    pg = new PostgreSQLContainer<>("postgres:16").withDatabaseName("postgres")
        .withCopyFileToContainer(MountableFile.forHostPath(InfraTestBase.findUp("deploy/postgres/init/00-roles.sh"), 0755),
            "/docker-entrypoint-initdb.d/00-roles.sh")
        .withCopyFileToContainer(MountableFile.forHostPath(InfraTestBase.findUp("deploy/postgres/init/01-schemas-roles.sql")),
            "/docker-entrypoint-initdb.d/01-schemas-roles.sql")
        .withEnv("KEYCLOAK_DB_PASSWORD", "pw-keycloak")
        .withStartupTimeout(Duration.ofMinutes(3));
    for (String s : SERVICES) {
      pg.withEnv(s.toUpperCase() + "_MIGRATOR_PASSWORD", "pw-" + s + "-migrator");
      pg.withEnv(s.toUpperCase() + "_APP_PASSWORD", "pw-" + s + "-app");
    }
    pg.start();
    url = "jdbc:postgresql://" + pg.getHost() + ":" + pg.getMappedPort(5432) + "/loan";
    try (Connection c = connect(SVC + "_migrator");
        Database db = DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new JdbcConnection(c))) {
      db.setDefaultSchemaName(OWN);
      db.setLiquibaseSchemaName(OWN);
      new Liquibase("db/changelog/db.changelog-master.yaml", new ClassLoaderResourceAccessor(), db)
          .update("");
    }
  }

  @AfterAll
  static void stop() {
    if (pg != null) {
      pg.stop();
    }
  }

  private static Connection connect(String role) throws SQLException {
    return DriverManager.getConnection(url, role, "pw-" + role.replace('_', '-'));
  }

  private static void assertDenied(String role, String sql) throws SQLException {
    try (Connection c = connect(role); Statement s = c.createStatement()) {
      assertThatThrownBy(() -> s.execute(sql)).as("%s: %s", role, sql)
          .isInstanceOfSatisfying(SQLException.class, e -> {
            assertThat(e.getSQLState()).as(e.getMessage()).isEqualTo(PERMISSION_DENIED);
            assertThat(e.getMessage()).containsAnyOf("permission denied", "must be owner");
          });
    }
  }

  private static List<String> otherSchemas() {
    return SERVICES.stream().filter(s -> !s.equals(SVC)).map(s -> s + "_svc").toList();
  }

  @Test
  void appRoleWorksInItsOwnSchema() throws Exception {
    try (Connection c = connect(SVC + "_app"); Statement s = c.createStatement()) {
      s.execute("SELECT count(*) FROM outbox_event");
      s.execute("SELECT count(*) FROM " + OWN + ".inbox_event");
    }
  }

  @Test
  void appRoleIsDeniedOnEveryOtherSchema() throws Exception {
    for (String other : otherSchemas()) {
      assertDenied(SVC + "_app", "SELECT * FROM " + other + ".outbox_event");
      assertDenied(SVC + "_app", "SELECT * FROM " + other + ".inbox_event");
      assertDenied(SVC + "_app", "INSERT INTO " + other + ".outbox_event(event_id) VALUES ('" + UUID.randomUUID() + "')");
      assertDenied(SVC + "_app", "CREATE TABLE " + other + ".intruder(id int)");
      // JOIN against a table of another schema
      assertDenied(SVC + "_app", "SELECT 1 FROM outbox_event a JOIN " + other + ".outbox_event b ON a.event_id = b.event_id");
      assertDenied(SVC + "_app", "SELECT 1 FROM " + other + ".pg_dummy");
    }
  }

  @Test
  void migratorCannotBuildAViewOverAnotherSchemaEither() throws Exception {
    for (String other : otherSchemas()) {
      assertDenied(SVC + "_migrator", "CREATE VIEW " + OWN + ".peek AS SELECT * FROM " + other + ".outbox_event");
      assertDenied(SVC + "_migrator", "SELECT * FROM " + other + ".outbox_event");
    }
  }

  @Test
  void appRoleCannotChangeSchemaOrUsePublic() throws Exception {
    assertDenied(SVC + "_app", "CREATE TABLE " + OWN + ".extra(id int)");
    assertDenied(SVC + "_app", "CREATE VIEW " + OWN + ".v AS SELECT 1");
    assertDenied(SVC + "_app", "CREATE TABLE public.extra(id int)");
    assertDenied(SVC + "_app", "DROP TABLE " + OWN + ".outbox_event");
  }

  @Test
  void assessmentsCanBeInsertedButNeverUpdatedOrDeleted() throws Exception {
    UUID loan = UUID.randomUUID();
    try (Connection c = connect("scoring_app"); Statement s = c.createStatement()) {
      s.execute("INSERT INTO credit_assessment (id, loan_id, customer_id, score, band, ruleset_version, input_snapshot) VALUES ('"
          + UUID.randomUUID() + "','" + loan + "','" + UUID.randomUUID() + "', 700, 'ELIGIBLE', 1, '{}'::jsonb)");
    }
    assertDenied("scoring_app", "UPDATE credit_assessment SET score = 1 WHERE loan_id = '" + loan + "'");
    assertDenied("scoring_app", "DELETE FROM credit_assessment WHERE loan_id = '" + loan + "'");
    assertDenied("scoring_app", "TRUNCATE credit_assessment");
  }
}
