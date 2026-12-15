package vn.abbank.lo.disbursement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import javax.sql.DataSource;
import liquibase.integration.spring.SpringLiquibase;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;
import vn.abbank.lo.common.test.InfraTestBase;

/**
 * T-03 / BR-11: schema-per-service is enforced by the database, not by convention. A PostgreSQL container is
 * initialised with the real deploy scripts (roles, schemas, grants); this service's Liquibase runs as
 * {@code disbursement_migrator}; then {@code disbursement_app} (and the migrator) must get "permission denied" on every other
 * service's schema, whether by plain access, JOIN or view.
 */
@Tag("BR-11")
@Tag("T-03")
class SchemaBoundaryIT {

  private static final String SVC = "disbursement";
  private static final List<String> SERVICES =
      List.of("customer", "loan", "scoring", "approval", "disbursement", "notification", "admin");
  private static final String PW = "test-pw-";

  private static PostgreSQLContainer<?> pg;

  private static String url() {
    return "jdbc:postgresql://" + pg.getHost() + ":" + pg.getMappedPort(5432) + "/loan";
  }

  private static Connection as(String role) throws SQLException {
    return DriverManager.getConnection(url(), role, PW + role);
  }

  @BeforeAll
  static void start() throws Exception {
    PostgreSQLContainer<?> c = new PostgreSQLContainer<>("postgres:16").withDatabaseName("postgres")
        .withEnv("KEYCLOAK_DB_PASSWORD", PW + "keycloak");
    for (String s : SERVICES) {
      c.withEnv(s.toUpperCase() + "_MIGRATOR_PASSWORD", PW + s + "_migrator");
      c.withEnv(s.toUpperCase() + "_APP_PASSWORD", PW + s + "_app");
    }
    c.withCopyFileToContainer(MountableFile.forHostPath(InfraTestBase.findUp("deploy/postgres/init/00-roles.sh"), 0755),
        "/docker-entrypoint-initdb.d/00-roles.sh");
    c.withCopyFileToContainer(MountableFile.forHostPath(InfraTestBase.findUp("deploy/postgres/init/01-schemas-roles.sql"), 0644),
        "/docker-entrypoint-initdb.d/01-schemas-roles.sql");
    c.start();
    pg = c;

    // Probe objects in every other schema, created as the superuser, so a denial is about rights not absence.
    try (Connection su = DriverManager.getConnection(url(), pg.getUsername(), pg.getPassword());
        Statement st = su.createStatement()) {
      for (String other : SERVICES) {
        if (!other.equals(SVC)) {
          String schema = other + "_svc";
          st.execute("CREATE TABLE " + schema + ".probe(id int)");
          st.execute("INSERT INTO " + schema + ".probe VALUES (1)");
          st.execute("CREATE VIEW " + schema + ".probe_view AS SELECT * FROM " + schema + ".probe");
        }
      }
    }

    DataSource migrator = new DriverManagerDataSource(url(), SVC + "_migrator", PW + SVC + "_migrator");
    SpringLiquibase lb = new SpringLiquibase();
    lb.setDataSource(migrator);
    lb.setChangeLog("classpath:db/changelog/db.changelog-master.yaml");
    lb.setDefaultSchema(SVC + "_svc");
    lb.setLiquibaseSchema(SVC + "_svc");
    lb.setResourceLoader(new DefaultResourceLoader());
    lb.afterPropertiesSet();
  }

  @AfterAll
  static void stop() {
    if (pg != null) {
      pg.stop();
    }
  }

  private static void expectDenied(String role, String sql) throws SQLException {
    expectFails(role, sql, "permission denied");
  }

  private static void expectFails(String role, String sql, String message) throws SQLException {
    try (Connection c = as(role); Statement st = c.createStatement()) {
      assertThatThrownBy(() -> st.execute(sql)).as(role + ": " + sql)
          .isInstanceOf(SQLException.class).hasMessageContaining(message);
    }
  }

  @Test
  void appRoleWorksOnItsOwnSchemaThroughTheDefaultSearchPath() throws Exception {
    try (Connection c = as(SVC + "_app"); Statement st = c.createStatement()) {
      try (ResultSet rs = st.executeQuery("SHOW search_path")) {
        rs.next();
        assertThat(rs.getString(1)).isEqualTo(SVC + "_svc");
      }
      st.execute("SELECT count(*) FROM outbox_event");
      st.execute("SELECT count(*) FROM inbox_event");
      st.execute("SELECT count(*) FROM disbursement");
    }
  }

  @Test
  void appRoleCannotChangeItsOwnSchemaStructure() throws Exception {
    expectDenied(SVC + "_app", "CREATE TABLE " + SVC + "_svc.evil(id int)");
    expectFails(SVC + "_app", "DROP TABLE disbursement", "must be owner");
  }

  @Test
  void appRoleIsDeniedOnEveryOtherSchemaIncludingJoinsAndViews() throws Exception {
    for (String other : SERVICES) {
      if (other.equals(SVC)) {
        continue;
      }
      String s = other + "_svc";
      String role = SVC + "_app";
      expectDenied(role, "SELECT * FROM " + s + ".probe");
      expectDenied(role, "INSERT INTO " + s + ".probe VALUES (2)");
      expectDenied(role, "UPDATE " + s + ".probe SET id = 3");
      expectDenied(role, "DELETE FROM " + s + ".probe");
      expectDenied(role, "SELECT * FROM " + s + ".probe_view");
      expectDenied(role, "SELECT * FROM outbox_event o JOIN " + s + ".probe p ON p.id = 1");
      expectDenied(role, "CREATE VIEW " + SVC + "_svc.cross_view AS SELECT * FROM " + s + ".probe");
      expectDenied(role, "SELECT * FROM " + s + ".outbox_event");
    }
  }

  @Test
  void migratorRoleIsAlsoConfinedToItsOwnSchema() throws Exception {
    for (String other : SERVICES) {
      if (!other.equals(SVC)) {
        expectDenied(SVC + "_migrator", "SELECT * FROM " + other + "_svc.probe");
        expectDenied(SVC + "_migrator", "CREATE TABLE " + other + "_svc.evil(id int)");
      }
    }
  }

  @Test
  void otherServicesAppRolesCannotReachThisSchema() throws Exception {
    for (String other : SERVICES) {
      if (!other.equals(SVC)) {
        expectDenied(other + "_app", "SELECT * FROM disbursement_svc.disbursement");
        expectDenied(other + "_app", "SELECT * FROM " + SVC + "_svc.outbox_event");
      }
    }
  }
}
