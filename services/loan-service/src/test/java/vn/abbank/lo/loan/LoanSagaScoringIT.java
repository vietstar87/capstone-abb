package vn.abbank.lo.loan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** T-02 success branch: submit -> LoanSubmitted on Kafka -> (test plays Scoring) -> ScoringCompleted -> WAITING_APPROVAL. */
@Tag("BR-03")
@Tag("BR-12")
@Tag("T-02")
class LoanSagaScoringIT extends LoanITBase {

  @BeforeAll
  static void scoringOn() {
    LoanTestConfig.FakeScoring.enable();
  }

  @AfterAll
  static void scoringOff() {
    LoanTestConfig.FakeScoring.disable();
  }

  @Test
  void everyBandReachesWaitingApprovalWithinBudget() {
    for (long amount : new long[] {20_000_000L, 60_000_000L, 200_000_000L}) {
      Resp created = submit(newKey(), validBody(amount));
      assertThat(created.status()).isEqualTo(201);
      assertThat(created.json().get("status").asText()).isEqualTo("PENDING");
      UUID id = UUID.fromString(created.json().get("id").asText());
      // read once now so the detail is cached; the cache must be evicted by every later transition
      assertThat(getLoan(id).status()).isEqualTo(200);
      assertThat(redisTemplate.hasKey("loan:" + id)).isTrue();

      await().atMost(Duration.ofSeconds(20)).untilAsserted(
          () -> assertThat(getLoan(id).json().get("status").asText()).isEqualTo("WAITING_APPROVAL"));

      String band = LoanTestConfig.FakeScoring.PRODUCED.get(id);
      assertThat(band).isEqualTo(amount == 20_000_000L ? "NOT_ELIGIBLE" : amount == 60_000_000L ? "MANUAL_REVIEW" : "ELIGIBLE");
      List<String> path = jdbc.sql("SELECT to_status FROM loan_status_history WHERE loan_id = :i ORDER BY id")
          .param("i", id).query(String.class).list();
      assertThat(path).containsExactly("PENDING", "SCORING", "WAITING_APPROVAL");
      assertThat(count("SELECT count(*) FROM outbox_event WHERE message_key = ? AND sent_at IS NOT NULL",
          id.toString())).isEqualTo(1);
      assertThat(rejections(id)).isZero();
      assertThat(getLoan(id).body().toLowerCase()).doesNotContain("score");
      closeLoan(id, "REJECTED");
    }
  }

  @Test
  void scoringResultBeatingTheRelayAppliesBothTransitionsInOneStep() {
    UUID id = UUID.randomUUID();
    jdbc.sql("INSERT INTO loan(id, customer_id, amount, term_months, purpose, declared_monthly_income, currency, status) "
        + "VALUES (:i, :c, 15000000, 12, 'Mua xe may di lam', 20000000, 'VND', 'PENDING')")
        .param("i", id).param("c", UUID.randomUUID()).update();
    publish("scoring-results", scoringCompleted(id, "ELIGIBLE"));
    awaitStatus(id, "WAITING_APPROVAL");
    List<String> path = jdbc.sql("SELECT to_status FROM loan_status_history WHERE loan_id = :i ORDER BY id")
        .param("i", id).query(String.class).list();
    assertThat(path).containsExactly("SCORING", "WAITING_APPROVAL");
    assertThat(rejections(id)).isZero();
  }

  @Test
  void scoringResultForAFinishedLoanIsRecordedAsRejectedNotSwallowed() {
    UUID id = UUID.randomUUID();
    jdbc.sql("INSERT INTO loan(id, customer_id, amount, term_months, purpose, declared_monthly_income, currency, status) "
        + "VALUES (:i, :c, 15000000, 12, 'Mua xe may di lam', 20000000, 'VND', 'CANCELLED')")
        .param("i", id).param("c", UUID.randomUUID()).update();
    publish("scoring-results", scoringCompleted(id, "ELIGIBLE"));
    await().atMost(Duration.ofSeconds(20)).until(() -> rejections(id) == 1);
    assertThat(status(id)).isEqualTo("CANCELLED");
    assertThat(jdbc.sql("SELECT reason FROM loan_event_rejection WHERE loan_id = :i").param("i", id)
        .query(String.class).single()).contains("CANCELLED");
  }
}
