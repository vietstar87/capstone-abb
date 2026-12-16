package vn.abbank.lo.approval.service;

import vn.abbank.lo.approval.dto.DecisionRequest;
import vn.abbank.lo.approval.model.ApprovalDecision;
import vn.abbank.lo.approval.repository.ApprovalDecisionRepository;
import vn.abbank.lo.approval.repository.ApprovalQueueRepository;
import vn.abbank.lo.approval.model.Decision;
import vn.abbank.lo.approval.model.QueueEntry;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.HttpClientErrorException;
import vn.abbank.lo.approval.dto.DecisionRequest.Outcome;
import vn.abbank.lo.approval.client.LoanStatusClient;
import vn.abbank.lo.common.error.ApiException;
import vn.abbank.lo.common.error.ErrorEnvelope.FieldError;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.keycloak.KeycloakAdminClient;
import vn.abbank.lo.common.outbox.OutboxWriter;
import vn.abbank.lo.common.security.SecurityConfig;

/**
 * Decision flow, checks in this order: roles in the JWT, effective roles in Keycloak, owner != officer, Loan
 * status; then one conditional UPDATE decides the winner (BR-04). Not transactional as a whole because the Loan
 * call must not hold a database transaction open.
 */
@Service
public class DecisionService {

  private static final Logger log = LoggerFactory.getLogger(DecisionService.class);
  private static final String OFFICER = "OFFICER";
  private static final String ADMIN = "ADMIN";

  private final KeycloakAdminClient keycloak;
  private final LoanStatusClient loans;
  private final ApprovalQueueRepository store;
  private final ApprovalDecisionRepository decisions;
  private final OutboxWriter outbox;
  private final TransactionTemplate tx;
  private final ObjectMapper mapper = new ObjectMapper();

  public DecisionService(
      KeycloakAdminClient keycloak,
      LoanStatusClient loans,
      ApprovalQueueRepository store,
      ApprovalDecisionRepository decisions,
      OutboxWriter outbox,
      PlatformTransactionManager txm) {
    this.keycloak = keycloak;
    this.loans = loans;
    this.store = store;
    this.decisions = decisions;
    this.outbox = outbox;
    this.tx = new TransactionTemplate(txm);
  }

  public Decision decide(Jwt jwt, UUID loanId, DecisionRequest request) {
    UUID officer = UUID.fromString(jwt.getSubject());
    // 1. roles carried by the token
    requireOfficerOnly(jwtRoles(jwt));
    // 2. roles that are effective now in Keycloak (second line of BR-07, also catches stale tokens)
    requireOfficerOnly(effectiveRoles(jwt.getSubject()));
    validate(request);

    QueueEntry entry = store.findEntry(loanId).orElseThrow(
        () -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy hồ sơ trong hàng chờ"));
    // 3. separation of duties
    if (entry.customerId().equals(officer)) {
      throw new ApiException(HttpStatus.FORBIDDEN, "SELF_DECISION", "Không thể tự quyết định hồ sơ của chính mình");
    }
    String state = store.state(loanId).orElse("VOID");
    if ("DECIDED".equals(state)) {
      throw alreadyDecided();
    }
    if (!"QUEUED".equals(state)) {
      throw notDecidable();
    }
    // 4. Loan status (D-1)
    String status = loans.statuses(List.of(loanId)).get(loanId);
    if (!"WAITING_APPROVAL".equals(status)) {
      if ("CANCELLED".equals(status) || "FAILED".equals(status)) {
        store.transition(loanId, "QUEUED", "VOID");
      }
      throw notDecidable();
    }
    return record(entry, officer, request);
  }

  private Decision record(QueueEntry entry, UUID officer, DecisionRequest request) {
    UUID loanId = entry.loanId();
    String outcome = request.outcome().name();
    String reason = request.outcome() == Outcome.REJECTED ? request.reasonCode().name() : null;
    Instant decidedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    tx.executeWithoutResult(status -> {
      if (store.transition(loanId, "QUEUED", "DECIDED") != 1) {
        String now = store.state(loanId).orElse("VOID");
        throw "DECIDED".equals(now) ? alreadyDecided() : notDecidable();
      }
      decisions.saveAndFlush(new ApprovalDecision(loanId, outcome, officer, decidedAt, reason, request.note()));
      outbox.write(QueueIntakeService.DECISIONS_TOPIC, event(entry, officer, request, decidedAt));
    });
    log.info("decision recorded loanId={} outcome={} loanTraceId={}", loanId, outcome,
        store.traceId(loanId).orElse("n/a"));
    return new Decision(loanId, outcome, reason, officer, decidedAt);
  }

  /** The note and the score never go into the event (BR-09); only the reason code does. */
  private EventEnvelope event(QueueEntry entry, UUID officer, DecisionRequest request, Instant decidedAt) {
    ObjectNode p = mapper.createObjectNode();
    p.put("loanId", entry.loanId().toString());
    p.put("customerId", entry.customerId().toString());
    String type;
    if (request.outcome() == Outcome.APPROVED) {
      type = "ApprovalApproved";
      p.put("amount", entry.amount());
    } else {
      type = "ApprovalRejected";
    }
    p.put("decidedBy", officer.toString());
    p.put("decidedAt", decidedAt.toString());
    if (request.outcome() == Outcome.REJECTED) {
      p.put("rejectReasonCode", request.reasonCode().name());
    }
    // the loan's original trace, so Disbursement/Notification logs join the same journey (NFR-06)
    String trace = store.traceId(entry.loanId()).orElse(null);
    if (trace == null) {
      trace = MDC.get("traceId");
    }
    if (trace == null) {
      trace = UUID.randomUUID().toString().replace("-", "");
    }
    return EventEnvelope.of(type, entry.loanId(), "approval-service", trace, p);
  }

  private static void validate(DecisionRequest r) {
    List<FieldError> errors = new ArrayList<>();
    if (r == null || r.outcome() == null) {
      errors.add(new FieldError("outcome", "bắt buộc"));
    } else if (r.outcome() == Outcome.REJECTED && r.reasonCode() == null) {
      errors.add(new FieldError("reasonCode", "bắt buộc khi từ chối"));
    } else if (r.outcome() == Outcome.APPROVED && r.reasonCode() != null) {
      errors.add(new FieldError("reasonCode", "chỉ dùng khi từ chối"));
    }
    if (r != null && r.note() != null && r.note().length() > 1000) {
      errors.add(new FieldError("note", "tối đa 1000 ký tự"));
    }
    if (!errors.isEmpty()) {
      throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Dữ liệu không hợp lệ", errors);
    }
  }

  private static Set<String> jwtRoles(Jwt jwt) {
    return SecurityConfig.realmRoles(jwt).stream()
        .map(a -> a.getAuthority().substring("ROLE_".length())).collect(Collectors.toSet());
  }

  private Set<String> effectiveRoles(String sub) {
    try {
      return Set.copyOf(keycloak.effectiveRealmRoles(sub));
    } catch (HttpClientErrorException.NotFound e) {
      return Set.of(); // account no longer exists: it holds no role at all
    } catch (RuntimeException e) {
      log.warn("cannot read effective roles from Keycloak: {}", e.toString());
      throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "DEPENDENCY_UNAVAILABLE",
          "Không kiểm tra được quyền hiện hành, vui lòng thử lại sau");
    }
  }

  private static void requireOfficerOnly(Set<String> roles) {
    if (roles.contains(OFFICER) && roles.contains(ADMIN)) {
      throw new ApiException(HttpStatus.FORBIDDEN, "ROLE_CONFLICT",
          "Tài khoản không được đồng thời giữ quyền phê duyệt và quyền quản trị");
    }
    if (!roles.contains(OFFICER)) {
      throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Không có quyền thực hiện thao tác này");
    }
  }

  private static ApiException alreadyDecided() {
    return new ApiException(HttpStatus.CONFLICT, "ALREADY_DECIDED", "Hồ sơ đã được xử lý");
  }

  private static ApiException notDecidable() {
    return new ApiException(HttpStatus.CONFLICT, "LOAN_NOT_DECIDABLE", "Hồ sơ không ở trạng thái có thể quyết định");
  }

  /** Verification read for GET /internal/decisions/{loanId}. */
  public Decision decisionOf(java.util.UUID loanId) {
    return decisions.findDecision(loanId).orElseThrow(
        () -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Chưa có quyết định cho hồ sơ này"));
  }
}
