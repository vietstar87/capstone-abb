package vn.abbank.lo.loan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Disbursement* events append timeline notes and never change the loan status. */
@Tag("BR-12")
class DisbursementTimelineIT extends LoanITBase {

  @Test
  void disbursementEventsAreTimelineNotesOnly() {
    UUID id = submitOk(15_000_000L);
    publish("scoring-results", scoringCompleted(id, "ELIGIBLE"));
    awaitStatus(id, "WAITING_APPROVAL");
    publish("approval-decisions", approval(id, true));
    awaitStatus(id, "APPROVED");
    assertThat(getLoan(id).status()).isEqualTo(200); // cache the detail; the notes must evict it

    var failed = disbursement("DisbursementFailed", id);
    publish("disbursements", failed);
    publish("disbursements", failed); // redelivery: one note
    publish("disbursements", disbursement("DisbursementCompensated", id));
    publish("disbursements", disbursement("DisbursementSucceeded", disbursementLoanless()));
    await().atMost(Duration.ofSeconds(20)).until(() -> count("SELECT count(*) FROM loan_timeline_note") == 2);
    await().atMost(Duration.ofSeconds(20)).until(() -> count("SELECT count(*) FROM loan_event_rejection") == 1);

    assertThat(status(id)).isEqualTo("APPROVED");
    assertThat(historyRows(id, "FAILED")).isZero();
    List<String> kinds = jdbc.sql("SELECT kind FROM loan_timeline_note WHERE loan_id = :i ORDER BY id")
        .param("i", id).query(String.class).list();
    assertThat(kinds).containsExactly("DisbursementFailed", "DisbursementCompensated");
    var timeline = getLoan(id).json().get("timeline");
    assertThat(timeline.findValuesAsText("kind")).containsExactly("DisbursementFailed", "DisbursementCompensated");
  }

  private static UUID disbursementLoanless() {
    return UUID.randomUUID();
  }
}
