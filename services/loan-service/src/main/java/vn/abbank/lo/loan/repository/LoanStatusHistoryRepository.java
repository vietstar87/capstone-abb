package vn.abbank.lo.loan.repository;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import vn.abbank.lo.loan.model.LoanStatusHistory;

public interface LoanStatusHistoryRepository extends JpaRepository<LoanStatusHistory, Long> {

  List<LoanStatusHistory> findByLoanIdOrderByIdAsc(UUID loanId);
}
