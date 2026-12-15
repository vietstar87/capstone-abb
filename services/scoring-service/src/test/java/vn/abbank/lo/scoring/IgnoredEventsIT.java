package vn.abbank.lo.scoring;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import vn.abbank.lo.common.event.EventEnvelope;

/** T093: LoanCancelled and LoanFailed on loan-applications are acknowledged and have no effect in Scoring. */
@Tag("BR-14")
class IgnoredEventsIT extends ScoringITBase {

  private EventEnvelope event(String type, UUID loan) {
    ObjectNode p = codec.mapper().createObjectNode();
    p.put("loanId", loan.toString());
    p.put("customerId", UUID.randomUUID().toString());
    p.put("previousStatus", "SCORING");
    if ("LoanCancelled".equals(type)) {
      p.put("cancelledAt", java.time.Instant.now().toString());
    } else {
      p.put("cause", "SCORING_FAILED").put("failedAt", java.time.Instant.now().toString());
    }
    return EventEnvelope.of(type, loan, "loan-service", "0af7651916cd43dd8448eb211c80319c", p);
  }

  @Test
  void cancelledAndFailedLoansAreNeitherScoredNorRecordedAndNothingIsDeadLettered() throws Exception {
    UUID loan = UUID.randomUUID();
    EventEnvelope cancelled = event("LoanCancelled", loan);
    EventEnvelope failed = event("LoanFailed", loan);
    send(loan, codec.serialize(cancelled), false);
    send(loan, codec.serialize(failed), false);
    drain(); // everything sent before the sentinel was consumed, i.e. acknowledged

    assertThat(assessments(loan)).isZero();
    assertThat(jdbc.sql("SELECT count(*) FROM scoring_failure WHERE loan_id = :l").param("l", loan)
        .query(Long.class).single()).isZero();
    assertThat(jdbc.sql("SELECT count(*) FROM inbox_event WHERE event_id IN (:a, :b)")
        .param("a", cancelled.eventId().toString()).param("b", failed.eventId().toString())
        .query(Long.class).single()).isZero();
    assertThat(jdbc.sql("SELECT count(*) FROM outbox_event WHERE message_key = :k").param("k", loan.toString())
        .query(Long.class).single()).isZero();
    assertThat(FAILED_ATTEMPTS).doesNotContainKey(loan.toString());
  }
}
