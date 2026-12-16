package vn.abbank.lo.admin.repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import vn.abbank.lo.admin.dto.LoanOverviewView;

/**
 * The Admin read model (exam 7.7): one row per loan, built only from consumed events (no call to any other service).
 * Status moves only forward, never out of a terminal state (data-model {@code loan_overview.status}).
 */
@Repository
public class LoanOverviewStore {

  static final Set<String> TERMINAL = Set.of("APPROVED", "REJECTED", "CANCELLED", "FAILED");

  /** What one event tells us; null fields are "not said by this event". {@code status} is null for claim-only events. */
  public record Fact(
      UUID loanId, UUID eventId, UUID customerId, Long amount, Integer termMonths, String status,
      Integer score, String band, String decidedBy, String failureClaim) {}

  private final JdbcClient jdbc;

  public LoanOverviewStore(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /** Must run inside the consumer transaction; the row lock serialises events of one loan across topics. */
  public void apply(Fact f) {
    jdbc.sql("INSERT INTO loan_overview(loan_id, status, last_event_id) VALUES (:id, 'PENDING', :e) "
            + "ON CONFLICT (loan_id) DO NOTHING")
        .param("id", f.loanId()).param("e", f.eventId().toString()).update();
    Current cur = jdbc.sql("SELECT status, failure_claim FROM loan_overview WHERE loan_id = :id FOR UPDATE")
        .param("id", f.loanId())
        .query((rs, i) -> new Current(rs.getString("status"), rs.getString("failure_claim"))).single();
    String next = next(cur.status(), f.status());
    boolean statusApplied = f.status() != null && f.status().equals(next) && !next.equals(cur.status());
    jdbc.sql("UPDATE loan_overview SET status = :status, "
            + "customer_id = COALESCE(customer_id, CAST(:cust AS uuid)), "
            + "amount = COALESCE(amount, CAST(:amount AS bigint)), "
            + "term_months = COALESCE(term_months, CAST(:term AS int)), "
            + "score = COALESCE(score, CAST(:score AS int)), "
            + "band = COALESCE(band, CAST(:band AS varchar)), "
            + "decided_by = COALESCE(decided_by, CAST(:by AS varchar)), "
            + "failure_claim = :claim, last_event_id = :e, updated_at = now() WHERE loan_id = :id")
        .param("status", next).param("cust", f.customerId()).param("amount", f.amount())
        .param("term", f.termMonths()).param("score", f.score()).param("band", f.band())
        .param("by", statusApplied ? f.decidedBy() : null)
        .param("claim", claim(cur.failureClaim(), f.failureClaim()))
        .param("e", f.eventId().toString()).param("id", f.loanId()).update();
  }

  static String next(String current, String incoming) {
    if (incoming == null || TERMINAL.contains(current)) {
      return current;
    }
    return rank(incoming) > rank(current) ? incoming : current;
  }

  private static int rank(String status) {
    return switch (status) {
      case "PENDING", "SCORING" -> 1;
      case "WAITING_APPROVAL" -> 2;
      default -> 3;
    };
  }

  private static String claim(String existing, String incoming) {
    if (incoming == null || (existing != null && existing.contains(incoming))) {
      return existing;
    }
    return existing == null ? incoming : existing + "," + incoming;
  }

  public List<LoanOverviewView> list(String status, int limit) {
    String where = status == null ? "" : "WHERE status = :status ";
    JdbcClient.StatementSpec spec = jdbc.sql("SELECT loan_id, customer_id, amount, term_months, status, score, band, "
        + "decided_by, failure_claim, created_at, updated_at FROM loan_overview " + where
        + "ORDER BY updated_at DESC, loan_id LIMIT " + limit);
    if (status != null) {
      spec = spec.param("status", status);
    }
    return spec.query((rs, i) -> new LoanOverviewView(
        rs.getObject("loan_id", UUID.class), rs.getObject("customer_id", UUID.class),
        (Long) rs.getObject("amount"), (Integer) rs.getObject("term_months"), rs.getString("status"),
        (Integer) rs.getObject("score"), rs.getString("band"), rs.getString("decided_by"),
        rs.getString("failure_claim"), rs.getObject("created_at", OffsetDateTime.class).toInstant(),
        rs.getObject("updated_at", OffsetDateTime.class).toInstant())).list();
  }

  public Optional<String> status(UUID loanId) {
    return jdbc.sql("SELECT status FROM loan_overview WHERE loan_id = :id").param("id", loanId)
        .query(String.class).optional();
  }

  private record Current(String status, String failureClaim) {}
}
