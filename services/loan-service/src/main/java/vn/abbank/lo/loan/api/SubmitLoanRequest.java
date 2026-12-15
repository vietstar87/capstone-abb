package vn.abbank.lo.loan.api;

import java.util.ArrayList;
import java.util.List;
import org.springframework.http.HttpStatus;
import vn.abbank.lo.common.error.ApiException;
import vn.abbank.lo.common.error.ErrorEnvelope.FieldError;

/**
 * Submit body. Boxed types so a missing field is reported by name. Bounds mirror data-model.md
 * loan.amount, loan.term_months, loan.purpose, loan.declared_monthly_income, loan.currency (BR-02).
 */
public record SubmitLoanRequest(
    Long amount, Integer termMonths, String purpose, Long declaredMonthlyIncome, String currency) {

  public static final long MIN_AMOUNT = 10_000_000L;
  public static final long MAX_AMOUNT = 2_000_000_000L;
  public static final long MIN_INCOME = 5_000_000L;
  public static final long MAX_INCOME = 500_000_000L;

  /** Throws 400 VALIDATION_FAILED naming every wrong field. */
  public void validate() {
    List<FieldError> errors = new ArrayList<>();
    if (amount == null) {
      errors.add(new FieldError("amount", "bắt buộc"));
    } else if (amount < MIN_AMOUNT || amount > MAX_AMOUNT) {
      errors.add(new FieldError("amount", "phải từ 10.000.000 đến 2.000.000.000"));
    }
    if (termMonths == null) {
      errors.add(new FieldError("termMonths", "bắt buộc"));
    } else if (termMonths < 6 || termMonths > 60) {
      errors.add(new FieldError("termMonths", "phải từ 6 đến 60 tháng"));
    }
    if (purpose == null || purpose.isBlank()) {
      errors.add(new FieldError("purpose", "bắt buộc"));
    } else {
      int len = purpose.codePointCount(0, purpose.length());
      if (len < 10 || len > 500) {
        errors.add(new FieldError("purpose", "phải dài từ 10 đến 500 ký tự"));
      }
    }
    if (declaredMonthlyIncome == null) {
      errors.add(new FieldError("declaredMonthlyIncome", "bắt buộc"));
    } else if (declaredMonthlyIncome < MIN_INCOME || declaredMonthlyIncome > MAX_INCOME) {
      errors.add(new FieldError("declaredMonthlyIncome", "phải từ 5.000.000 đến 500.000.000"));
    }
    if (currency == null) {
      errors.add(new FieldError("currency", "bắt buộc"));
    } else if (!"VND".equals(currency)) {
      errors.add(new FieldError("currency", "chỉ hỗ trợ VND"));
    }
    if (!errors.isEmpty()) {
      throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Dữ liệu không hợp lệ", errors);
    }
  }
}
