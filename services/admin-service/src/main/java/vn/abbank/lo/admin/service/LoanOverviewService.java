package vn.abbank.lo.admin.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import vn.abbank.lo.admin.dto.LoanOverviewView;
import vn.abbank.lo.admin.repository.LoanOverviewStore;
import vn.abbank.lo.admin.repository.LoanOverviewStore.Fact;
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

  private final LoanOverviewStore store;

  public LoanOverviewService(LoanOverviewStore store) {
    this.store = store;
  }

  public List<LoanOverviewView> list(String status, int limit) {
    if (status != null && !STATUSES.contains(status)) {
      throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Dữ liệu không hợp lệ",
          List.of(new ErrorEnvelope.FieldError("status", "trạng thái không hợp lệ")));
    }
    return store.list(status, Math.max(1, Math.min(limit, 1000)));
  }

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
    store.apply(fact);
  }

  private static UUID uuid(JsonNode p, String field) {
    JsonNode n = p.get(field);
    return n == null || !n.isTextual() ? null : UUID.fromString(n.asText());
  }
}
