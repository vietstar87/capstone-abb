package vn.abbank.lo.loan.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.abbank.lo.loan.model.LoanEventRejection;

public interface LoanEventRejectionRepository extends JpaRepository<LoanEventRejection, Long> {}
