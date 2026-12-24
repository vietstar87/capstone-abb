package vn.abbank.lo.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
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
 * T-03 / BR-11 for the Admin: a PostgreSQL initialised with the real deploy/postgres/init scripts (only the
 * passwords are test values). {@code admin_app} must be refused everywhere outside {@code admin_svc}, including JOINs
 * and views, and must not be able to rewrite the two immutable logs.
 */
@Tag("BR-11")
@Tag("T-03")
class SchemaBoundaryIT {

  private static final List<String> SERVICES =
      List.of("customer", "loan", "scoring", "approval", "disbursement", "notification", "admin");
  private static final List<String> OTHERS = SERVICES.stream().filter(s -> !s.equals("admin")).toList();

  private static PostgreSQLContainer<?> pg;

  private static String password(String role) {
    return "pw-" + role + "-test";
  }

  @BeforeAll
  static void start() throws Exception {
    pg = new PostgreSQLContainer<>("postgres:16")
        .withDatabaseName("postgres")
        .withEnv("KEYCLOAK_DB_PASSWORD", "pw-keycloak-test")
        .withCopyFileToContainer(MountableFile.forHostPath(InfraTestBase.findUp("deploy/postgres/init/00-roles.sh"), 0755),
            "/docker-entrypoint-initdb.d/00-roles.sh")
        .withCopyFileToContainer(MountableFile.forHostPath(InfraTestBase.findUp("deploy/postgres/init/01-schemas-roles.sql")),
            "/docker-entrypoint-initdb.d/01-schemas-roles.sql");
    for (String s : SERVICES) {
      pg.withEnv(s.toUpperCase() + "_MIGRATOR_PASSWORD", password(s + "_migrator"));
      pg.withEnv(s.toUpperCase() + "_APP_PASSWORD", password(s + "_app"));
    }
    pg.start();

    // every other service owns something to be refused: a table with a row, made by its own migrator
    for (String s : OTHERS) {
      try (Connection c = connect(s + "_migrator"); Statement st = c.createStatement()) {
        st.execute("CREATE TABLE " + s + "_svc.secret (id int PRIMARY KEY, v text)");
        st.execute("INSERT INTO " + s + "_svc.secret VALUES (1, 'x')");
        st.execute("CREATE VIEW " + s + "_svc.secret_view AS SELECT * FROM " + s + "_svc.secret");
      }
    }
    // the Admin schema is migrated by the real changelog as admin_migrator (the deployed way)
    try (Connection c = connect("admin_migrator")) {
      Database db = DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new JdbcConnection(c));
      db.setDefaultSchemaName("admin_svc");
      db.setLiquibaseSchemaName("admin_svc");
      new Liquibase("db/changelog/db.changelog-master.yaml", new ClassLoaderResourceAccessor(), db).update();
    }
  }

  @AfterAll
  static void stop() {
    if (pg != null) {
      pg.stop();
    }
  }

  private static Connection connect(String role) throws SQLException {
    return connect(role, "loan");
  }

  private static Connection connect(String role, String database) throws SQLException {
    String url = "jdbc:postgresql://" + pg.getHost() + ":" + pg.getMappedPort(5432) + "/" + database;
    return DriverManager.getConnection(url, role, password(role));
  }

  private static void denied(Connection c, String sql) {
    assertThatThrownBy(() -> {
      try (Statement st = c.createStatement()) {
        st.execute(sql);
      }
    }).as(sql).isInstanceOf(SQLException.class).hasMessageContaining("permission denied");
  }

  @Test
  void adminAppIsRefusedOnEveryOtherSchemaIncludingJoinsAndViews() throws Exception {
    try (Connection c = connect("admin_app")) {
      for (String s : OTHERS) {
        String t = s + "_svc.secret";
        denied(c, "SELECT * FROM " + t);
        denied(c, "SELECT * FROM " + s + "_svc.secret_view");
        denied(c, "INSERT INTO " + t + " VALUES (2, 'y')");
        denied(c, "UPDATE " + t + " SET v = 'z'");
        denied(c, "DELETE FROM " + t);
        denied(c, "CREATE TABLE " + s + "_svc.mine (id int)");
        denied(c, "SELECT o.loan_id FROM loan_overview o JOIN " + t + " x ON x.id = 1");
        denied(c, "SELECT * FROM loan_overview WHERE loan_id::text IN (SELECT v FROM " + t + ")");
        // a view of its own over another schema cannot be created either (no CREATE here, no SELECT there)
        denied(c, "CREATE VIEW admin_svc.leak_" + s + " AS SELECT * FROM " + t);
      }
    }
  }

  @Test
  void adminMigratorCannotReachOtherSchemasOrBuildViewsOverThem() throws Exception {
    try (Connection c = connect("admin_migrator")) {
      for (String s : OTHERS) {
        denied(c, "SELECT * FROM " + s + "_svc.secret");
        denied(c, "CREATE VIEW admin_svc.leak_" + s + " AS SELECT * FROM " + s + "_svc.secret");
      }
    }
  }

  @Test
  void adminAppCannotCreateObjectsOrTouchPublicOrTheKeycloakDatabase() throws Exception {
    try (Connection c = connect("admin_app")) {
      denied(c, "CREATE TABLE admin_svc.rogue (id int)");
      denied(c, "CREATE TABLE public.rogue (id int)");
      denied(c, "SELECT * FROM information_schema.schemata s JOIN customer_svc.secret x ON true");
    }
    assertThatThrownBy(() -> connect("admin_app", "keycloak").close())
        .isInstanceOf(SQLException.class).hasMessageContaining("permission denied");
  }

  @Test
  void otherServicesCannotReadTheAdminSchema() throws Exception {
    for (String s : OTHERS) {
      try (Connection c = connect(s + "_app")) {
        denied(c, "SELECT * FROM admin_svc.loan_overview");
        denied(c, "SELECT * FROM admin_svc.permission_change_log");
        denied(c, "INSERT INTO admin_svc.replay_log(actor, failed_event_id, result) VALUES ('x', 1, 'REPLAYED')");
      }
    }
  }

  @Test
  void adminAppHasDmlOnItsOwnTablesButTheTwoLogsAreAppendOnly() throws Exception {
    try (Connection c = connect("admin_app"); Statement st = c.createStatement()) {
      st.execute("INSERT INTO loan_overview(loan_id, status) VALUES (gen_random_uuid(), 'PENDING')");
      st.execute("UPDATE loan_overview SET status = 'PENDING'");
      st.execute("INSERT INTO outbox_event(event_id, message_key, topic, payload) "
          + "VALUES (gen_random_uuid(), 'k', 't', 'p')");

      st.execute("INSERT INTO permission_change_log(actor, target_subject, action, role, result) "
          + "VALUES ('a', 's', 'GRANT', 'OFFICER', 'OK')");
      st.execute("INSERT INTO failed_event(topic, partition, kafka_offset, payload, raw_value, exception) "
          + "VALUES ('scoring-results.DLT', 0, 0, '{}', '{}', 'x')");
      st.execute("INSERT INTO replay_log(actor, failed_event_id, result) "
          + "SELECT 'a', id, 'REFUSED' FROM failed_event LIMIT 1");
      for (String table : List.of("permission_change_log", "replay_log")) {
        denied(c, "UPDATE " + table + " SET actor = 'evil'");
        denied(c, "DELETE FROM " + table);
        denied(c, "TRUNCATE " + table);
      }
      // the duplicate DLT coordinates are refused by the unique constraint
      assertThatThrownBy(() -> st.execute("INSERT INTO failed_event(topic, partition, kafka_offset, payload, raw_value, "
          + "exception) VALUES ('scoring-results.DLT', 0, 0, '{}', '{}', 'x')"))
          .hasMessageContaining("uq_failed_event_coordinates");
    }
  }

  @Test
  void evenTheOwnerCannotRewriteTheLogsBecauseOfTheTriggers() throws Exception {
    try (Connection c = connect("admin_migrator"); Statement st = c.createStatement()) {
      st.execute("INSERT INTO permission_change_log(actor, target_subject, action, role, result) "
          + "VALUES ('a', 's2', 'REVOKE', 'ADMIN', 'OK')");
      assertThatThrownBy(() -> st.execute("UPDATE permission_change_log SET actor = 'evil'"))
          .hasMessageContaining("immutable");
      assertThatThrownBy(() -> st.execute("DELETE FROM permission_change_log")).hasMessageContaining("immutable");
      assertThatThrownBy(() -> st.execute("TRUNCATE permission_change_log")).hasMessageContaining("immutable");
      assertThat(st.executeQuery("SELECT count(*) FROM permission_change_log").next()).isTrue();
    }
  }
}
