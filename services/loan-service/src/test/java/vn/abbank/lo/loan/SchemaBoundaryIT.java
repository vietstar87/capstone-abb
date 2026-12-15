package vn.abbank.lo.loan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import liquibase.Liquibase;
import liquibase.database.Database;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import vn.abbank.lo.loan.support.RoleBasedPostgres;

/**
 * T-03 / BR-11 schema boundary. Plain JUnit (no Spring context): a dedicated PostgreSQL initialised by the real
 * deploy/postgres/init scripts, Loan's Liquibase run as loan_migrator, then everything is attempted as loan_app and
 * loan_migrator against the other services' schemas.
 */
@Tag("BR-11")
@Tag("T-03")
class SchemaBoundaryIT {

  private static final String PERMISSION_DENIED = "42501";
  private static final List<String> OTHERS =
      List.of("customer", "scoring", "approval", "disbursement", "notification", "admin");
  private static RoleBasedPostgres pg;

  @BeforeAll
  static void setUp() throws Exception {
    pg = RoleBasedPostgres.get();
    try (Connection c = pg.connect("loan_migrator")) {
      Database db = DatabaseFactory.getInstance()
          .findCorrectDatabaseImplementation(new JdbcConnection(c));
      db.setDefaultSchemaName("loan_svc");
      db.setLiquibaseSchemaName("loan_svc");
      try (Liquibase lb = new Liquibase("db/changelog/db.changelog-master.yaml", new ClassLoaderResourceAccessor(), db)) {
        lb.update("");
      }
    }
    // a table and a view in every other schema, readable by that service's own app role
    try (Connection c = pg.connectSuperuser(); Statement st = c.createStatement()) {
      for (String s : OTHERS) {
        st.execute("CREATE TABLE " + s + "_svc.secret (id int, v text)");
        st.execute("INSERT INTO " + s + "_svc.secret VALUES (1, 'x')");
        st.execute("CREATE VIEW " + s + "_svc.secret_v AS SELECT id, v FROM " + s + "_svc.secret");
        st.execute("GRANT ALL ON " + s + "_svc.secret, " + s + "_svc.secret_v TO " + s + "_app");
      }
    }
  }

  @Test
  void loanAppWorksInItsOwnSchema() throws Exception {
    try (Connection c = pg.connect("loan_app"); Statement st = c.createStatement()) {
      st.execute("SELECT count(*) FROM loan");
      st.execute("SELECT count(*) FROM outbox_event");
      st.execute("DELETE FROM loan_timeline_note");
      assertDenied(st, "CREATE TABLE loan_svc.rogue (id int)"); // no DDL for the app role
    }
  }

  @Test
  void loanRolesCannotTouchAnotherServicesSchema() throws Exception {
    for (String role : List.of("loan_app", "loan_migrator")) {
      try (Connection c = pg.connect(role); Statement st = c.createStatement()) {
        for (String s : OTHERS) {
          String t = s + "_svc.secret";
          assertDenied(st, "SELECT * FROM " + t);
          assertDenied(st, "INSERT INTO " + t + " VALUES (2, 'y')");
          assertDenied(st, "UPDATE " + t + " SET v = 'z'");
          assertDenied(st, "DELETE FROM " + t);
          assertDenied(st, "TRUNCATE " + t);
          assertDenied(st, "SELECT * FROM " + s + "_svc.secret_v");
          assertDenied(st, "SELECT l.id FROM loan l JOIN " + t + " o ON o.id = 1");
          assertDenied(st, "SELECT l.id FROM loan l JOIN " + s + "_svc.secret_v o ON o.id = 1");
          assertDenied(st, "CREATE VIEW loan_svc.leak_" + s + " AS SELECT * FROM " + t);
          assertDenied(st, "CREATE TABLE " + s + "_svc.rogue (id int)");
        }
        assertDenied(st, "CREATE TABLE public.rogue (id int)");
      }
    }
  }

  @Test
  void otherServiceRolesCannotReachLoanSchema() throws Exception {
    for (String s : OTHERS) {
      try (Connection c = pg.connect(s + "_app"); Statement st = c.createStatement()) {
        assertDenied(st, "SELECT * FROM loan_svc.loan");
        assertDenied(st, "UPDATE loan_svc.loan SET status = 'APPROVED'");
        assertDenied(st, "SELECT * FROM loan_svc.outbox_event");
        assertDenied(st, "SELECT x.id FROM " + s + "_svc.secret x JOIN loan_svc.loan l ON true");
      }
    }
  }

  @Test
  void appRoleCannotEscapeViaSearchPathOrRoleSwitch() throws Exception {
    try (Connection c = pg.connect("loan_app"); Statement st = c.createStatement()) {
      st.execute("SET search_path = customer_svc");
      // no USAGE on customer_svc: the relation is not even resolvable through the search_path
      assertThatThrownBy(() -> st.execute("SELECT * FROM secret")).isInstanceOf(SQLException.class)
          .satisfies(e -> assertThat(((SQLException) e).getSQLState()).isIn("42501", "42P01"));
      assertDenied(st, "SELECT * FROM customer_svc.secret");
      assertDenied(st, "SET ROLE customer_app");
      assertDenied(st, "SET ROLE loan_migrator");
    }
  }

  private static void assertDenied(Statement st, String sql) {
    try {
      st.execute(sql);
    } catch (SQLException e) {
      assertThat(e.getSQLState()).as(sql + " -> " + e.getMessage()).isEqualTo(PERMISSION_DENIED);
      assertThat(e.getMessage()).contains("permission denied");
      return;
    }
    throw new AssertionError("expected permission denied for: " + sql);
  }
}
