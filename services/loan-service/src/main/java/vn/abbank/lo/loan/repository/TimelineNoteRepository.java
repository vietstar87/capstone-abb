package vn.abbank.lo.loan.repository;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import vn.abbank.lo.loan.model.LoanTimelineNote;

public interface TimelineNoteRepository extends JpaRepository<LoanTimelineNote, Long> {

  List<LoanTimelineNote> findByLoanIdOrderByIdAsc(UUID loanId);
}
