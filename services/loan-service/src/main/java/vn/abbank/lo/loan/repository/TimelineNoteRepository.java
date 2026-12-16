package vn.abbank.lo.loan.repository;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class TimelineNoteRepository {

  private final JdbcClient jdbc;

  public TimelineNoteRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /** @return 1 if the loan exists and the note was written, 0 otherwise */
  public int insertForLoan(UUID loanId, String kind) {
    return jdbc.sql("INSERT INTO loan_timeline_note(loan_id, kind) SELECT id, :k FROM loan WHERE id = :l")
        .param("k", kind).param("l", loanId).update();
  }
}
