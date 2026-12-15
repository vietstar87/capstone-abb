package vn.abbank.lo.loan.support;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.MountableFile;
import vn.abbank.lo.common.test.InfraTestBase;

/**
 * Reusable helper (copy into other services' tests): a PostgreSQL 16 container initialised by the REAL
 * {@code deploy/postgres/init} scripts (roles, schemas, grants), unlike the shared {@code InfraTestBase} container
 * where one user is both migrator and app. Passwords are fixed test values {@code <role>-pw}. One instance per JVM.
 */
public final class RoleBasedPostgres {

  public static final List<String> SERVICES =
      List.of("customer", "loan", "scoring", "approval", "disbursement", "notification", "admin");
  private static final String SUPERUSER = "postgres";
  private static final String SUPERUSER_PASSWORD = "postgres-pw";

  private static RoleBasedPostgres instance;

  private final GenericContainer<?> container;

  private RoleBasedPostgres(GenericContainer<?> container) {
    this.container = container;
  }

  public static synchronized RoleBasedPostgres get() {
    if (instance == null) {
      GenericContainer<?> c = new GenericContainer<>("postgres:16")
          .withEnv("POSTGRES_USER", SUPERUSER)
          .withEnv("POSTGRES_PASSWORD", SUPERUSER_PASSWORD)
          .withEnv("KEYCLOAK_DB_PASSWORD", "keycloak-pw")
          .withCopyFileToContainer(
              MountableFile.forHostPath(InfraTestBase.findUp("deploy/postgres/init/00-roles.sh"), 0755),
              "/docker-entrypoint-initdb.d/00-roles.sh")
          .withCopyFileToContainer(
              MountableFile.forHostPath(InfraTestBase.findUp("deploy/postgres/init/01-schemas-roles.sql")),
              "/docker-entrypoint-initdb.d/01-schemas-roles.sql")
          .withExposedPorts(5432)
          // the entrypoint starts a temporary server for the init scripts, then the real one: ready twice
          .waitingFor(Wait.forLogMessage(".*database system is ready to accept connections.*\\n", 2)
              .withStartupTimeout(Duration.ofMinutes(2)));
      for (String s : SERVICES) {
        c.withEnv(s.toUpperCase() + "_MIGRATOR_PASSWORD", password(s + "_migrator"));
        c.withEnv(s.toUpperCase() + "_APP_PASSWORD", password(s + "_app"));
      }
      c.start();
      instance = new RoleBasedPostgres(c);
    }
    return instance;
  }

  public static String password(String role) {
    return role + "-pw";
  }

  /** JDBC URL of database {@code loan} (the services' database). */
  public String jdbcUrl() {
    return "jdbc:postgresql://" + container.getHost() + ":" + container.getMappedPort(5432) + "/loan";
  }

  public Connection connect(String role) throws SQLException {
    return DriverManager.getConnection(jdbcUrl(), role, password(role));
  }

  public Connection connectSuperuser() throws SQLException {
    return DriverManager.getConnection(jdbcUrl(), SUPERUSER, SUPERUSER_PASSWORD);
  }
}
