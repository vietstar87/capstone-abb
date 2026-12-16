package vn.abbank.lo.loan.service;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.abbank.lo.common.error.ApiException;
import vn.abbank.lo.common.error.ErrorEnvelope.FieldError;
import vn.abbank.lo.common.event.EnvelopeCodec;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.outbox.OutboxWriter;
import vn.abbank.lo.loan.dto.LoanView;
import vn.abbank.lo.loan.dto.SubmitLoanRequest;
import vn.abbank.lo.loan.client.CustomerClient;
import vn.abbank.lo.loan.model.Loan;
import vn.abbank.lo.loan.model.IdempotencyKey;
import vn.abbank.lo.loan.model.LoanIdGenerator;
import vn.abbank.lo.loan.model.LoanStatus;
import vn.abbank.lo.loan.model.LoanStatusHistory;
import vn.abbank.lo.loan.repository.IdempotencyKeyRepository;
import vn.abbank.lo.loan.repository.LoanRepository;
import vn.abbank.lo.loan.repository.LoanStatusHistoryRepository;

/**
 * Idempotent submit (BR-03, BR-10). Order: key lookup (no Customer call on a hit), eligibility, then ONE
 * transaction: idempotency_key first (deferrable FK), loan, history, outbox. Any 23505 rolls back, re-looks the
 * key up and maps by constraint name.
 */
@Service
public class SubmitLoanService {

  public record Result(LoanView loan, boolean created) {}

  private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(SubmitLoanService.class);
  private static final Pattern KEY = Pattern.compile("[A-Za-z0-9_-]{16,64}");
  private static final String UQ_ACTIVE = "uq_loan_one_active";

  private final TransactionTemplate tx;
  private final IdempotencyKeyRepository keys;
  private final LoanRepository loans;
  private final LoanStatusHistoryRepository history;
  private final LoanIdGenerator ids;
  private final CustomerClient customers;
  private final OutboxWriter outbox;
  private final EnvelopeCodec codec;
  private final LoanQueryService queries;

  public SubmitLoanService(PlatformTransactionManager txm, IdempotencyKeyRepository keys, LoanRepository loans,
                           LoanStatusHistoryRepository history, LoanIdGenerator ids, CustomerClient customers,
                           OutboxWriter outbox, EnvelopeCodec codec, LoanQueryService queries) {
    this.tx = new TransactionTemplate(txm);
    this.keys = keys;
    this.loans = loans;
    this.history = history;
    this.ids = ids;
    this.customers = customers;
    this.outbox = outbox;
    this.codec = codec;
    this.queries = queries;
  }

  public Result submit(UUID customerId, String key, SubmitLoanRequest req) {
    req.validate();
    if (key == null || !KEY.matcher(key).matches()) {
      throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Dữ liệu không hợp lệ",
          java.util.List.of(new FieldError("Idempotency-Key", "phải dài 16-64 ký tự gồm chữ, số, '_' hoặc '-'")));
    }
    String hash = RequestHasher.hash(req);

    Optional<Result> prior = replay(customerId, key, hash);
    if (prior.isPresent()) {
      return prior.get();
    }
    CustomerClient.Eligibility e = customers.eligibility(customerId);
    if (!e.exists() || !e.active()) {
      throw new ApiException(HttpStatus.FORBIDDEN, "CUSTOMER_INACTIVE", "Tài khoản khách hàng đang bị vô hiệu hoá");
    }
    UUID loanId = ids.next();
    try {
      tx.executeWithoutResult(s -> insertAll(loanId, customerId, key, hash, req));
    } catch (DataIntegrityViolationException ex) {
      if (!isUniqueViolation(ex)) {
        throw ex;
      }
      Optional<Result> winner = replay(customerId, key, hash);
      if (winner.isPresent()) {
        return winner.get();
      }
      if (mentions(ex, UQ_ACTIVE)) {
        throw new ApiException(HttpStatus.CONFLICT, "ACTIVE_LOAN_EXISTS",
            "Bạn đang có một hồ sơ vay đang được xử lý");
      }
      throw ex;
    }
    log.info("loan accepted loanId={} status=PENDING", loanId);
    return new Result(queries.load(loanId), true);
  }

  private Optional<Result> replay(UUID customerId, String key, String hash) {
    Optional<IdempotencyKey> row = keys.findById(new IdempotencyKey.Id(customerId, key));
    if (row.isEmpty()) {
      return Optional.empty();
    }
    if (!row.get().requestHash().equals(hash)) {
      throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED",
          "Idempotency-Key này đã được dùng cho một yêu cầu khác");
    }
    return Optional.of(new Result(queries.load(row.get().loanId()), false));
  }

  private void insertAll(UUID loanId, UUID customerId, String key, String hash, SubmitLoanRequest r) {
    Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
    // idempotency_key first (a duplicate key must fail before anything else), flushed so 23505 surfaces here;
    // the FK to loan is deferred, the loan row follows in the same transaction
    keys.saveAndFlush(new IdempotencyKey(customerId, key, hash, loanId, now));
    loans.saveAndFlush(Loan.pending(loanId, customerId, r.amount(), r.termMonths(), r.purpose(),
        r.declaredMonthlyIncome(), r.currency(), now));
    history.save(new LoanStatusHistory(loanId, null, LoanStatus.PENDING.name(), "SUBMITTED", null, now));
    ObjectNode p = codec.mapper().createObjectNode();
    p.put("loanId", loanId.toString());
    p.put("customerId", customerId.toString());
    p.put("amount", r.amount());
    p.put("termMonths", r.termMonths());
    p.put("purpose", r.purpose());
    p.put("declaredMonthlyIncome", r.declaredMonthlyIncome());
    p.put("currency", r.currency());
    p.put("submittedAt", now.toString());
    outbox.write("loan-applications",
        EventEnvelope.of("LoanSubmitted", loanId, "loan-service", traceId(), p));
  }

  private static String traceId() {
    String t = MDC.get("traceId");
    return t == null || t.isBlank() ? UUID.randomUUID().toString().replace("-", "") : t;
  }

  private static boolean isUniqueViolation(Throwable t) {
    for (Throwable c = t; c != null; c = c.getCause() == c ? null : c.getCause()) {
      if (c instanceof java.sql.SQLException sql && "23505".equals(sql.getSQLState())) {
        return true;
      }
    }
    return false;
  }

  /** Constraint name as reported by PostgreSQL in the violation message. */
  private static boolean mentions(Throwable t, String constraint) {
    for (Throwable c = t; c != null; c = c.getCause() == c ? null : c.getCause()) {
      if (c.getMessage() != null && c.getMessage().contains("\"" + constraint + "\"")) {
        return true;
      }
    }
    return false;
  }
}
