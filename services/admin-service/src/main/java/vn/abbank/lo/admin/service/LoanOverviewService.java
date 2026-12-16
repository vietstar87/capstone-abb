package vn.abbank.lo.admin.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.abbank.lo.admin.dto.LoanOverviewView;
import vn.abbank.lo.admin.model.LoanOverview;
import vn.abbank.lo.admin.repository.LoanOverviewRepository;
import vn.abbank.lo.common.error.ApiException;
import vn.abbank.lo.common.error.ErrorEnvelope;
import vn.abbank.lo.common.event.EventEnvelope;

/**
 * The Admin's own read model. Status comes only from LoanSubmitted, ScoringCompleted, ApprovalApproved/Rejected,
 * LoanCancelled and LoanFailed; ScoringFailed/ApprovalEnqueueFailed are signals for Loan and only land in
 * {@code failure_claim} (D-2). There is deliberately no operation that decides a loan (BR-06).
 */
@Service
public class LoanOverviewService {

  private static final Set<String> STATUSES =
      Set.of("PENDING", "SCORING", "WAITING_APPROVAL", "APPROVED", "REJECTED", "CANCELLED", "FAILED");

  static final Set<String> TERMINAL = Set.of("APPROVED", "REJECTED", "CANCELLED", "FAILED");

  /** What one event tells us; null fields are "not said by this event". {@code status} is null for claim-only events. */
  record Fact(
      UUID loanId, UUID eventId, UUID customerId, Long amount, Integer termMonths, String status,
      Integer score, String band, String decidedBy, String failureClaim) {}

  private final LoanOverviewRepository repository;

  public LoanOverviewService(LoanOverviewRepository repository) {
    this.repository = repository;
  }

  public List<LoanOverviewView> list(String status, int limit) {
    if (status != null && !STATUSES.contains(status)) {
      throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Dữ liệu không hợp lệ",
          List.of(new ErrorEnvelope.FieldError("status", "trạng thái không hợp lệ")));
    }
    PageRequest page = PageRequest.of(0, Math.max(1, Math.min(limit, 1000)));
    List<LoanOverview> rows = status == null
        ? repository.findAllByOrderByUpdatedAtDescLoanIdAsc(page)
        : repository.findByStatusOrderByUpdatedAtDescLoanIdAsc(status, page);
    return rows.stream().map(r -> new LoanOverviewView(r.getLoanId(), r.getCustomerId(), r.getAmount(),
        r.getTermMonths(), r.getStatus(), r.getScore(), r.getBand(), r.getDecidedBy(), r.getFailureClaim(),
        r.getCreatedAt(), r.getUpdatedAt())).toList();
  }

  public Optional<String> status(UUID loanId) {
    return repository.findStatus(loanId);
  }

  /** Runs in the consumer transaction when there is one; the row lock serialises events of one loan across topics. */
  @Transactional
  public void apply(EventEnvelope e) {
    JsonNode p = e.payload();
    UUID loanId = UUID.fromString(p.get("loanId").asText());
    UUID customer = uuid(p, "customerId");
    Fact fact = switch (e.eventType()) {
      case "LoanSubmitted" -> new Fact(loanId, e.eventId(), customer, p.get("amount").asLong(),
          p.get("termMonths").asInt(), "PENDING", null, null, null, null);
      case "ScoringCompleted" -> new Fact(loanId, e.eventId(), customer, p.get("amount").asLong(),
          p.get("termMonths").asInt(), "WAITING_APPROVAL", p.get("score").asInt(), p.get("band").asText(), null, null);
      case "ApprovalApproved" -> new Fact(loanId, e.eventId(), customer, p.get("amount").asLong(), null,
          "APPROVED", null, null, p.get("decidedBy").asText(), null);
      case "ApprovalRejected" -> new Fact(loanId, e.eventId(), customer, null, null, "REJECTED", null, null,
          p.get("decidedBy").asText(), null);
      case "LoanCancelled" -> new Fact(loanId, e.eventId(), customer, null, null, "CANCELLED", null, null, null, null);
      case "LoanFailed" -> new Fact(loanId, e.eventId(), customer, null, null, "FAILED", null, null, null, null);
      case "ScoringFailed" -> new Fact(loanId, e.eventId(), customer, null, null, null, null, null, null,
          "SCORING_FAILED");
      case "ApprovalEnqueueFailed" -> new Fact(loanId, e.eventId(), customer, null, null, null, null, null, null,
          "APPROVAL_ENQUEUE_FAILED");
      default -> throw new IllegalStateException("unhandled " + e.eventType());
    };
    applyFact(fact);
  }

  private void applyFact(Fact f) {
    repository.insertIfAbsent(f.loanId(), f.eventId().toString());
    LoanOverview row = repository.lockById(f.loanId()).orElseThrow();
    String next = next(row.getStatus(), f.status());
    boolean statusApplied = f.status() != null && f.status().equals(next) && !next.equals(row.getStatus());
    row.absorb(next, f.customerId(), f.amount(), f.termMonths(), f.score(), f.band(),
        statusApplied ? f.decidedBy() : null, claim(row.getFailureClaim(), f.failureClaim()),
        f.eventId().toString(), Instant.now());
  }

  static String next(String current, String incoming) {
    if (incoming == null || TERMINAL.contains(current)) {
      return current;
    }
    return rank(incoming) > rank(current) ? incoming : current;
  }

  private static int rank(String status) {
    return switch (status) {
      case "PENDING", "SCORING" -> 1;
      case "WAITING_APPROVAL" -> 2;
      default -> 3;
    };
  }

  private static String claim(String existing, String incoming) {
    if (incoming == null || (existing != null && existing.contains(incoming))) {
      return existing;
    }
    return existing == null ? incoming : existing + "," + incoming;
  }

  private static UUID uuid(JsonNode p, String field) {
    JsonNode n = p.get(field);
    return n == null || !n.isTextual() ? null : UUID.fromString(n.asText());
  }
}
