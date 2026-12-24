package vn.abbank.lo.approval.dto;

public record DecisionRequest(Outcome outcome, ReasonCode reasonCode, String note) {

  public enum Outcome { APPROVED, REJECTED }

  public enum ReasonCode { INSUFFICIENT_INCOME, HIGH_DEBT_RATIO, INCOMPLETE_INFORMATION, POLICY, OTHER }
}
