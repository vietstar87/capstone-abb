package vn.abbank.lo.approval;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("BR-04")
@Tag("BR-05")
@Tag("T-04")
class DecisionConcurrencyIT extends ApprovalITSupport {

  @Test
  void twoOfficersDecideTheSameLoanInParallelExactlyOneWins() throws Exception {
    String t1 = officer1();
    String t2 = KeycloakTestAdmin.createUser("OFFICER").token();
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      for (int round = 0; round < 3; round++) {
        UUID loanId = queued(UUID.randomUUID(), "MANUAL_REVIEW", "WAITING_APPROVAL");
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Resp>> results = new ArrayList<>();
        results.add(pool.submit(() -> race(ready, go, t1, loanId, approve())));
        results.add(pool.submit(() -> race(ready, go, t2, loanId, reject("khong dat"))));
        assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
        go.countDown();
        List<Resp> rs = new ArrayList<>();
        for (Future<Resp> f : results) {
          rs.add(f.get(30, TimeUnit.SECONDS));
        }
        List<Resp> winners = rs.stream().filter(r -> r.status() == 200).toList();
        List<Resp> losers = rs.stream().filter(r -> r.status() == 409).toList();
        assertThat(winners).hasSize(1);
        assertThat(losers).hasSize(1);
        assertThat(losers.get(0).code()).isEqualTo("ALREADY_DECIDED");
        assertThat(count("SELECT count(*) FROM approval_decision WHERE loan_id = ?", loanId)).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM outbox_event WHERE message_key = ? "
            + "AND event_type IN ('ApprovalApproved','ApprovalRejected')", loanId.toString())).isEqualTo(1);
        assertThat(entryState(loanId)).isEqualTo("DECIDED");
        Resp recorded = get("/internal/decisions/" + loanId, verifier());
        assertThat(recorded.status()).isEqualTo(200);
        assertThat(recorded.body().get("outcome").asText()).isEqualTo(winners.get(0).body().get("outcome").asText());
      }
    } finally {
      pool.shutdownNow();
    }
  }

  private Resp race(CountDownLatch ready, CountDownLatch go, String token, UUID loanId, String body)
      throws InterruptedException {
    ready.countDown();
    go.await();
    return decide(token, loanId, body);
  }

  @Test
  void rejectedLoanIsNeverApprovedAndTheDecisionDoesNotChange() {
    UUID loanId = queued(UUID.randomUUID(), "NOT_ELIGIBLE", "WAITING_APPROVAL");
    String note = "ghi chu noi bo rat nhay cam";
    Resp rejected = decide(officer1(), loanId, reject(note));
    assertThat(rejected.status()).isEqualTo(200);
    assertThat(rejected.body().get("reasonCode").asText()).isEqualTo("POLICY");

    Resp again = decide(officer1(), loanId, approve());
    assertThat(again.status()).isEqualTo(409);
    assertThat(again.code()).isEqualTo("ALREADY_DECIDED");

    Resp recorded = get("/internal/decisions/" + loanId, verifier());
    assertThat(recorded.body().get("outcome").asText()).isEqualTo("REJECTED");
    assertThat(recorded.body().has("internalNote")).isFalse();
    assertThat(recorded.body().toString()).doesNotContain(note);
    // the note stays inside Approval: no event carries it (BR-09)
    assertThat(count("SELECT count(*) FROM outbox_event WHERE message_key = ? AND payload LIKE ?",
        loanId.toString(), "%" + note + "%")).isZero();
    assertThat(count("SELECT count(*) FROM outbox_event WHERE message_key = ? AND event_type = 'ApprovalRejected' "
        + "AND payload LIKE '%\"rejectReasonCode\":\"POLICY\"%'", loanId.toString())).isEqualTo(1);
  }

  @Test
  void decisionEventCarriesTheTraceIdOfTheScoringEventThatQueuedTheLoan() {
    UUID loanId = UUID.randomUUID();
    var scored = scoringCompleted(loanId, UUID.randomUUID(), 640, "ELIGIBLE");
    send(scored);
    org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(30)).until(() -> entryState(loanId) != null);
    LOAN.set(loanId, "WAITING_APPROVAL");
    assertThat(decide(officer1(), loanId, approve()).status()).isEqualTo(200);
    String payload = jdbc.sql("SELECT payload FROM outbox_event WHERE message_key = :k AND event_type = 'ApprovalApproved'")
        .param("k", loanId.toString()).query(String.class).single();
    assertThat(codec.parse(payload).traceId()).isEqualTo(scored.traceId());
  }

  @Test
  void rejectionNeedsAReasonCodeAndApprovalMustNotHaveOne() {
    UUID loanId = queued(UUID.randomUUID(), "ELIGIBLE", "WAITING_APPROVAL");
    Resp noReason = decide(officer1(), loanId, "{\"outcome\":\"REJECTED\"}");
    assertThat(noReason.status()).isEqualTo(400);
    assertThat(noReason.body().get("fieldErrors").get(0).get("field").asText()).isEqualTo("reasonCode");
    Resp reasonOnApproval = decide(officer1(), loanId, "{\"outcome\":\"APPROVED\",\"reasonCode\":\"POLICY\"}");
    assertThat(reasonOnApproval.status()).isEqualTo(400);
    assertThat(entryState(loanId)).isEqualTo("QUEUED");
  }

  @Test
  void internalDecisionEndpointIsRestrictedToTheVerifier() {
    UUID loanId = queued(UUID.randomUUID(), "ELIGIBLE", "WAITING_APPROVAL");
    assertThat(decide(officer1(), loanId, approve()).status()).isEqualTo(200);
    assertThat(get("/internal/decisions/" + loanId, verifier()).status()).isEqualTo(200);
    assertThat(get("/internal/decisions/" + UUID.randomUUID(), verifier()).status()).isEqualTo(404);
    assertThat(get("/internal/decisions/" + loanId, officer1()).status()).isIn(401, 403);
    assertThat(get("/internal/decisions/" + loanId, null).status()).isEqualTo(401);
  }
}
