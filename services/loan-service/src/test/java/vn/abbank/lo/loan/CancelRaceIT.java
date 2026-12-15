package vn.abbank.lo.loan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** BR-12 / BR-13: cancel and ScoringCompleted truly in parallel, exactly one wins, the loser is explicit. */
@Tag("BR-12")
@Tag("BR-13")
@Tag("T-04")
class CancelRaceIT extends LoanITBase {

  @Test
  void cancelBeforeScoringKeepsTheLoanOutOfTheApprovalFlow() {
    UUID id = submitOk(15_000_000L);
    Resp r = cancel(id);
    assertThat(r.status()).isEqualTo(200);
    assertThat(r.json().get("status").asText()).isEqualTo("CANCELLED");
    assertThat(outboxEvents(id, "LoanCancelled")).isEqualTo(1);
    // cache evicted: a read after the write sees the new status
    assertThat(getLoan(id).json().get("status").asText()).isEqualTo("CANCELLED");

    // the cancelled loan is never scored into the queue, decided, or disbursed
    publish("scoring-results", scoringCompleted(id, "ELIGIBLE"));
    awaitScoringTopicDrained();
    publish("approval-decisions", approval(id, true));
    awaitApprovalTopicDrained();
    publish("disbursements", disbursement("DisbursementSucceeded", id));
    await().atMost(Duration.ofSeconds(20)).until(() -> count("SELECT count(*) FROM loan_timeline_note WHERE loan_id = ?", id) == 1);
    assertThat(status(id)).isEqualTo("CANCELLED");
    assertThat(historyRows(id, "WAITING_APPROVAL")).isZero();
    assertThat(historyRows(id, "APPROVED")).isZero();
    assertThat(rejections(id)).isEqualTo(2);
    assertThat(jdbc.sql("SELECT reason FROM loan_event_rejection WHERE loan_id = :i AND event_type = 'ScoringCompleted'")
        .param("i", id).query(String.class).single()).startsWith("LOAN_CANCELLED");
  }

  @Test
  void cancelIsRefusedOutsidePendingOrScoringAndForForeignLoans() {
    UUID id = submitOk(15_000_000L);
    publish("scoring-results", scoringCompleted(id, "ELIGIBLE"));
    awaitStatus(id, "WAITING_APPROVAL");
    Resp late = cancel(id);
    assertThat(late.status()).isEqualTo(409);
    assertThat(late.json().get("code").asText()).isEqualTo("LOAN_NOT_CANCELLABLE");
    assertThat(outboxEvents(id, "LoanCancelled")).isZero();

    UUID other = UUID.randomUUID();
    jdbc.sql("INSERT INTO loan(id, customer_id, amount, term_months, purpose, declared_monthly_income, currency, status) "
        + "VALUES (:i, :c, 15000000, 12, 'Mua xe may di lam', 20000000, 'VND', 'PENDING')")
        .param("i", other).param("c", UUID.randomUUID()).update();
    assertThat(cancel(other).status()).as("someone else's loan looks absent").isEqualTo(404);
    assertThat(status(other)).isEqualTo("PENDING");
    assertThat(cancel(UUID.randomUUID()).status()).isEqualTo(404);
    assertThat(send("POST", "/api/v1/loans/" + id + "/cancel", null, null, null).status()).isEqualTo(401);
  }

  @Test
  void exactlyOneOfCancelAndScoringCompletedWins() {
    int cancelWins = 0;
    int scoringWins = 0;
    for (int i = 0; i < 6; i++) {
      UUID id = submitOk(15_000_000L);
      awaitStatus(id, "SCORING");
      var scoring = scoringCompleted(id, "ELIGIBLE");
      CountDownLatch go = new CountDownLatch(1);
      CompletableFuture<Resp> cancelled = CompletableFuture.supplyAsync(() -> {
        block(go);
        return cancel(id);
      });
      CompletableFuture<Void> published = CompletableFuture.runAsync(() -> {
        block(go);
        publish("scoring-results", scoring);
      });
      go.countDown();
      Resp r = cancelled.join();
      published.join();
      // the scoring result is consumed either way: wait until it produced its effect or its rejection
      await().atMost(Duration.ofSeconds(20)).until(
          () -> historyRows(id, "WAITING_APPROVAL") == 1 || rejections(id) == 1);
      String finalStatus = status(id);
      if (r.status() == 200) {
        cancelWins++;
        assertThat(finalStatus).isEqualTo("CANCELLED");
        assertThat(rejections(id)).as("the scoring loser is recorded, not swallowed").isEqualTo(1);
        assertThat(historyRows(id, "WAITING_APPROVAL")).isZero();
        assertThat(outboxEvents(id, "LoanCancelled")).isEqualTo(1);
      } else {
        scoringWins++;
        assertThat(r.status()).isEqualTo(409);
        assertThat(r.json().get("code").asText()).isEqualTo("LOAN_NOT_CANCELLABLE");
        assertThat(finalStatus).isEqualTo("WAITING_APPROVAL");
        assertThat(rejections(id)).isZero();
        assertThat(outboxEvents(id, "LoanCancelled")).as("loser emits nothing").isZero();
      }
      assertThat(historyRows(id, "CANCELLED") + historyRows(id, "WAITING_APPROVAL")).isEqualTo(1);
      detachFromCustomer(id);
    }
    assertThat(cancelWins + scoringWins).isEqualTo(6);
  }

  private static void block(CountDownLatch l) {
    try {
      l.await();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
