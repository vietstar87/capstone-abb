package vn.abbank.lo.loan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * NFR-07 (Loan side of T112): one transient fault per hop and submit to WAITING_APPROVAL still lands inside the
 * 60s budget. Hops: Loan to Customer eligibility (stub drops the connection once), the relay step that moves PENDING to
 * SCORING (database fault once, the relay transaction rolls back and the next poll republishes), and the
 * ScoringCompleted consumer (database fault once, the container retries after 1s). Scoring itself is the test's
 * {@link LoanTestConfig.FakeScoring}; real Scoring and Approval hops are covered in their own modules.
 */
@Tag("NFR-07")
@Tag("BR-03")
class TransientFaultLatencyIT extends LoanITBase {

  private static final Duration BUDGET = Duration.ofSeconds(60);

  @Autowired CircuitBreakerRegistry breakers;

  @BeforeAll
  static void scoringOn() {
    LoanTestConfig.FakeScoring.enable();
  }

  @AfterAll
  static void scoringOff() {
    LoanTestConfig.FakeScoring.disable();
  }

  @AfterEach
  void removeFaults() {
    jdbc.sql("DROP TRIGGER IF EXISTS trg_test_fault ON loan_status_history").update();
    jdbc.sql("DROP FUNCTION IF EXISTS test_transient_fault()").update();
    jdbc.sql("DROP SEQUENCE IF EXISTS test_fault_scoring").update();
    jdbc.sql("DROP SEQUENCE IF EXISTS test_fault_waiting").update();
  }

  /** The first write of each target status fails with a retryable SQLSTATE (40001), later writes succeed. */
  private void injectOneDatabaseFaultPerHop() {
    jdbc.sql("CREATE SEQUENCE test_fault_scoring").update();
    jdbc.sql("CREATE SEQUENCE test_fault_waiting").update();
    jdbc.sql("""
        CREATE FUNCTION test_transient_fault() RETURNS trigger AS $$
        BEGIN
          IF NEW.to_status = 'SCORING' AND nextval('test_fault_scoring') = 1 THEN
            RAISE EXCEPTION 'injected transient fault (SCORING)' USING ERRCODE = '40001';
          END IF;
          IF NEW.to_status = 'WAITING_APPROVAL' AND nextval('test_fault_waiting') = 1 THEN
            RAISE EXCEPTION 'injected transient fault (WAITING_APPROVAL)' USING ERRCODE = '40001';
          END IF;
          RETURN NEW;
        END;
        $$ LANGUAGE plpgsql
        """).update();
    jdbc.sql("CREATE TRIGGER trg_test_fault BEFORE INSERT ON loan_status_history "
        + "FOR EACH ROW EXECUTE FUNCTION test_transient_fault()").update();
  }

  @Test
  void oneTransientFaultPerHopStillReachesWaitingApprovalWithinBudget() {
    breakers.getAllCircuitBreakers().forEach(b -> b.reset()); // earlier ITs may have opened the breaker
    CustomerStub.get().failNext(1);
    injectOneDatabaseFaultPerHop();

    long start = System.nanoTime();
    Resp created = submit(newKey(), validBody(15_000_000L));
    assertThat(created.status()).as(created.body()).isEqualTo(201);
    UUID id = UUID.fromString(created.json().get("id").asText());
    assertThat(CustomerStub.get().calls()).as("eligibility was retried after the drop").isGreaterThanOrEqualTo(2);

    await().atMost(BUDGET).until(() -> "WAITING_APPROVAL".equals(status(id)));
    Duration elapsed = Duration.ofNanos(System.nanoTime() - start);
    assertThat(elapsed).isLessThan(BUDGET);

    assertThat(count("SELECT last_value FROM test_fault_scoring")).as("SCORING fault fired").isGreaterThanOrEqualTo(2);
    assertThat(count("SELECT last_value FROM test_fault_waiting")).as("WAITING_APPROVAL fault fired").isGreaterThanOrEqualTo(2);
    List<String> path = jdbc.sql("SELECT to_status FROM loan_status_history WHERE loan_id = :i ORDER BY id")
        .param("i", id).query(String.class).list();
    assertThat(path).containsExactly("PENDING", "SCORING", "WAITING_APPROVAL");
    assertThat(historyRows(id, "FAILED")).isZero();
  }
}
