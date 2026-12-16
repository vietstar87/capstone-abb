package vn.abbank.lo.approval.repository;

import vn.abbank.lo.approval.model.Decision;
import vn.abbank.lo.approval.model.QueueEntry;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** SQL for the approval schema. Status changes are always conditional UPDATEs (BR-04, BR-05). */
@Repository
public class ApprovalStore {

  private static final String ENTRY_COLS =
      "loan_id, customer_id, amount, term_months, purpose, declared_monthly_income, score, band, queued_at";

  private final JdbcClient jdbc;

  public ApprovalStore(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /** @return true when a new row was inserted, false when the loan was already queued. */
  public boolean insertQueued(QueueEntry e, String traceId) {
    return jdbc.sql("INSERT INTO approval_queue_entry(loan_id, customer_id, amount, term_months, purpose, "
            + "declared_monthly_income, score, band, state, queued_at, trace_id) "
            + "VALUES (:loan, :cust, :amount, :term, :purpose, :income, :score, :band, 'QUEUED', :queuedAt, :trace) "
            + "ON CONFLICT (loan_id) DO NOTHING")
        .param("loan", e.loanId()).param("cust", e.customerId()).param("amount", e.amount())
        .param("term", e.termMonths()).param("purpose", e.purpose()).param("income", e.declaredMonthlyIncome())
        .param("trace", traceId).param("score", e.score()).param("band", e.band())
        .param("queuedAt", OffsetDateTime.ofInstant(e.queuedAt(), java.time.ZoneOffset.UTC))
        .update() == 1;
  }

  public List<QueueEntry> queued() {
    return jdbc.sql("SELECT " + ENTRY_COLS + " FROM approval_queue_entry WHERE state = 'QUEUED' ORDER BY queued_at, loan_id")
        .query(ApprovalStore::entry).list();
  }

  public Optional<QueueEntry> find(UUID loanId) {
    return jdbc.sql("SELECT " + ENTRY_COLS + " FROM approval_queue_entry WHERE loan_id = :id")
        .param("id", loanId).query(ApprovalStore::entry).optional();
  }

  public Optional<String> traceId(UUID loanId) {
    return jdbc.sql("SELECT trace_id FROM approval_queue_entry WHERE loan_id = :id").param("id", loanId)
        .query(String.class).optional();
  }

  public Optional<String> state(UUID loanId) {
    return jdbc.sql("SELECT state FROM approval_queue_entry WHERE loan_id = :id").param("id", loanId)
        .query(String.class).optional();
  }

  /** Conditional transition; 0 rows means somebody else won or the entry is not decidable. */
  public boolean transition(UUID loanId, String from, String to) {
    return jdbc.sql("UPDATE approval_queue_entry SET state = :to WHERE loan_id = :id AND state = :from")
        .param("id", loanId).param("from", from).param("to", to).update() == 1;
  }

  public void voidEntries(Collection<UUID> loanIds) {
    for (UUID id : loanIds) {
      transition(id, "QUEUED", "VOID");
    }
  }

  public void insertDecision(UUID loanId, String outcome, UUID decidedBy, Instant decidedAt, String reasonCode, String note) {
    jdbc.sql("INSERT INTO approval_decision(loan_id, outcome, decided_by, decided_at, reject_reason_code, internal_note) "
            + "VALUES (:id, :outcome, :by, :at, :reason, :note)")
        .param("id", loanId).param("outcome", outcome).param("by", decidedBy)
        .param("at", OffsetDateTime.ofInstant(decidedAt, java.time.ZoneOffset.UTC))
        .param("reason", reasonCode).param("note", note).update();
  }

  public Optional<Decision> decision(UUID loanId) {
    return jdbc.sql("SELECT loan_id, outcome, decided_by, decided_at, reject_reason_code "
            + "FROM approval_decision WHERE loan_id = :id")
        .param("id", loanId)
        .query((rs, i) -> new Decision(rs.getObject("loan_id", UUID.class), rs.getString("outcome"),
            rs.getString("reject_reason_code"), rs.getObject("decided_by", UUID.class),
            rs.getObject("decided_at", OffsetDateTime.class).toInstant()))
        .optional();
  }

  private static QueueEntry entry(ResultSet rs, int i) throws SQLException {
    return new QueueEntry(rs.getObject("loan_id", UUID.class), rs.getObject("customer_id", UUID.class),
        rs.getLong("amount"), rs.getInt("term_months"), rs.getString("purpose"),
        rs.getLong("declared_monthly_income"), rs.getInt("score"), rs.getString("band"),
        rs.getObject("queued_at", OffsetDateTime.class).toInstant());
  }

  /** @return true when this call created the ENQUEUE_FAILED row. */
  public boolean insertEnqueueFailed(UUID loanId, UUID customerId, long amount, int termMonths, String purpose,
                                     long declaredMonthlyIncome, int score, String band) {
    return jdbc.sql("INSERT INTO approval_queue_entry(loan_id, customer_id, amount, term_months, purpose, "
            + "declared_monthly_income, score, band, state, queued_at) "
            + "VALUES (:loan, :cust, :amount, :term, :purpose, :income, :score, :band, 'ENQUEUE_FAILED', :at) "
            + "ON CONFLICT (loan_id) DO NOTHING")
        .param("loan", loanId).param("cust", customerId).param("amount", amount).param("term", termMonths)
        .param("purpose", purpose).param("income", declaredMonthlyIncome).param("score", score)
        .param("band", band).param("at", java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC)).update() == 1;
  }

  public boolean exists(UUID loanId) {
    return jdbc.sql("SELECT EXISTS (SELECT 1 FROM approval_queue_entry WHERE loan_id = :l)").param("l", loanId)
        .query(Boolean.class).single();
  }
}
