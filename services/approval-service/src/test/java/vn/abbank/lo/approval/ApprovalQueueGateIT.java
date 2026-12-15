package vn.abbank.lo.approval;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import vn.abbank.lo.common.test.TokenFactory;

@Tag("BR-12")
class ApprovalQueueGateIT extends ApprovalITSupport {

  private List<String> queueIds(String token) {
    Resp r = get("/api/v1/approvals/queue", token);
    assertThat(r.status()).isEqualTo(200);
    List<String> ids = new ArrayList<>();
    for (JsonNode n : r.body()) {
      ids.add(n.get("loanId").asText());
    }
    return ids;
  }

  @Test
  void allThreeBandsAppearWithScoreAndSnapshotForOfficersOnly() {
    UUID eligible = queued(UUID.randomUUID(), "ELIGIBLE", "WAITING_APPROVAL");
    UUID manual = queued(UUID.randomUUID(), "MANUAL_REVIEW", "WAITING_APPROVAL");
    UUID notEligible = queued(UUID.randomUUID(), "NOT_ELIGIBLE", "WAITING_APPROVAL");
    Resp r = get("/api/v1/approvals/queue", officer1());
    assertThat(r.status()).isEqualTo(200);
    JsonNode row = null;
    List<String> ids = new ArrayList<>();
    for (JsonNode n : r.body()) {
      ids.add(n.get("loanId").asText());
      if (n.get("loanId").asText().equals(notEligible.toString())) {
        row = n;
      }
    }
    assertThat(ids).contains(eligible.toString(), manual.toString(), notEligible.toString());
    assertThat(row.get("band").asText()).isEqualTo("NOT_ELIGIBLE");
    assertThat(row.get("score").asInt()).isEqualTo(640);
    assertThat(row.get("amount").asLong()).isEqualTo(120_000_000L);
    assertThat(row.get("termMonths").asInt()).isEqualTo(24);
    assertThat(row.get("purpose").asText()).isEqualTo("Mua xe oto");
    assertThat(row.get("declaredMonthlyIncome").asLong()).isEqualTo(25_000_000L);
    assertThat(get("/api/v1/approvals/queue", TokenFactory.user("customer1", "Customer-pass-1")).status()).isEqualTo(403);
    assertThat(get("/api/v1/approvals/queue", null).status()).isEqualTo(401);
  }

  @Test
  void aNotEligibleLoanCanBeApprovedByAnOfficer() {
    UUID loanId = queued(UUID.randomUUID(), "NOT_ELIGIBLE", "WAITING_APPROVAL");
    Resp r = decide(officer1(), loanId, approve());
    assertThat(r.status()).isEqualTo(200);
    assertThat(r.body().get("outcome").asText()).isEqualTo("APPROVED");
    assertThat(queueIds(officer1())).doesNotContain(loanId.toString());
  }

  @Test
  void loansStillScoringAreHiddenUntilLoanSaysWaitingApproval() {
    UUID loanId = queued(UUID.randomUUID(), "ELIGIBLE", "SCORING");
    assertThat(queueIds(officer1())).doesNotContain(loanId.toString());
    Resp decision = decide(officer1(), loanId, approve());
    assertThat(decision.status()).isEqualTo(409);
    assertThat(decision.code()).isEqualTo("LOAN_NOT_DECIDABLE");
    assertThat(entryState(loanId)).isEqualTo("QUEUED");
    LOAN.set(loanId, "WAITING_APPROVAL");
    assertThat(queueIds(officer1())).contains(loanId.toString());
  }

  @Test
  void cancelledAndFailedLoansNeverShowAndCannotBeDecided() {
    UUID cancelled = queued(UUID.randomUUID(), "ELIGIBLE", "CANCELLED");
    UUID failed = queued(UUID.randomUUID(), "MANUAL_REVIEW", "FAILED");
    UUID cancelledLater = queued(UUID.randomUUID(), "ELIGIBLE", "WAITING_APPROVAL");
    assertThat(queueIds(officer1())).contains(cancelledLater.toString());
    LOAN.set(cancelledLater, "CANCELLED");

    List<String> ids = queueIds(officer1());
    assertThat(ids).doesNotContain(cancelled.toString(), failed.toString(), cancelledLater.toString());
    assertThat(entryState(cancelled)).isEqualTo("VOID");
    assertThat(entryState(failed)).isEqualTo("VOID");
    assertThat(entryState(cancelledLater)).isEqualTo("VOID");

    for (UUID id : List.of(cancelled, failed, cancelledLater)) {
      Resp r = decide(officer1(), id, approve());
      assertThat(r.status()).isEqualTo(409);
      assertThat(r.code()).isEqualTo("LOAN_NOT_DECIDABLE");
    }
    assertThat(count("SELECT count(*) FROM approval_decision WHERE loan_id IN (?, ?, ?)", cancelled, failed, cancelledLater))
        .isZero();
  }

  @Test
  void decidingACancelledLoanBeforeTheQueueWasListedAlsoRefuses() {
    UUID loanId = queued(UUID.randomUUID(), "ELIGIBLE", "CANCELLED");
    Resp r = decide(officer1(), loanId, reject("x"));
    assertThat(r.status()).isEqualTo(409);
    assertThat(r.code()).isEqualTo("LOAN_NOT_DECIDABLE");
    assertThat(entryState(loanId)).isEqualTo("VOID");
  }

  @Test
  void unknownLoanIsNotFound() {
    assertThat(decide(officer1(), UUID.randomUUID(), approve()).status()).isEqualTo(404);
  }

  @Test
  void loanDownMeansServiceUnavailableButEntriesSurvive() {
    UUID loanId = queued(UUID.randomUUID(), "MANUAL_REVIEW", "WAITING_APPROVAL");
    String token = officer1();
    assertThat(queueIds(token)).contains(loanId.toString());

    LOAN.stop();
    Resp queue = get("/api/v1/approvals/queue", token);
    assertThat(queue.status()).isEqualTo(503);
    assertThat(queue.code()).isEqualTo("DEPENDENCY_UNAVAILABLE");
    Resp decision = decide(token, loanId, approve());
    assertThat(decision.status()).isEqualTo(503);
    assertThat(decision.code()).isEqualTo("DEPENDENCY_UNAVAILABLE");
    assertThat(entryState(loanId)).isEqualTo("QUEUED");

    LOAN.start();
    breakers.circuitBreaker("loan-status").reset();
    assertThat(queueIds(token)).contains(loanId.toString());
    assertThat(decide(token, loanId, approve()).status()).isEqualTo(200);
  }
}
