package vn.abbank.lo.loan.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.abbank.lo.loan.model.LoanTransitionRule;

public interface LoanTransitionRuleRepository extends JpaRepository<LoanTransitionRule, LoanTransitionRule.Id> {}
