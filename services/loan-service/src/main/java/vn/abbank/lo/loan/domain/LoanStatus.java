package vn.abbank.lo.loan.domain;

/** The seven loan states (data-model.md loan.status). Allowed moves live in table loan_transition_rule. */
public enum LoanStatus {
  PENDING, SCORING, WAITING_APPROVAL, APPROVED, REJECTED, CANCELLED, FAILED;

  public boolean isTerminal() {
    return this == APPROVED || this == REJECTED || this == CANCELLED || this == FAILED;
  }
}
