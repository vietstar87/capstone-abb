package vn.abbank.lo.admin.service;

import vn.abbank.lo.admin.repository.LoanOverviewStore;
import vn.abbank.lo.admin.repository.FailedEventStore;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.abbank.lo.admin.dto.ReplayLogEntry;
import vn.abbank.lo.admin.repository.FailedEventStore.Replayable;
import vn.abbank.lo.common.error.ApiException;
import vn.abbank.lo.common.outbox.OutboxWriter;

/**
 * Replay (research B5): republishes the original bytes to the source topic through the outbox (so the log row and the
 * publication commit together), with the original {@code eventId} and header {@code x-replay=true}. The consumer that
 * dead-lettered it (its inbox row is {@code DEAD_LETTERED}) applies it once more; everyone else dedupes by eventId.
 *
 * <p>This gate is only a best-effort filter on the read model; the real barrier is the conditional transition in Loan.
 * A replay is refused when it cannot be identified (no loanId/eventId), when the loan is unknown here, or when the
 * consumer that failed would advance a loan the read model already shows as FAILED/CANCELLED.
 */
@Service
public class ReplayService {

  /** Consumers whose replay cannot move a loan forward: they only notify, disburse after a decision, or display. */
  static final Set<String> NON_ADVANCING_GROUPS = Set.of("notification-service", "disbursement-service", "admin-service");

  private static final Set<String> DEAD_LOANS = Set.of("FAILED", "CANCELLED");

  private final FailedEventStore failedEvents;
  private final LoanOverviewStore loans;
  private final OutboxWriter outbox;
  private final ObjectMapper mapper;
  private final TransactionTemplate tx;

  public ReplayService(
      FailedEventStore failedEvents, LoanOverviewStore loans, OutboxWriter outbox, ObjectMapper mapper,
      PlatformTransactionManager txm) {
    this.failedEvents = failedEvents;
    this.loans = loans;
    this.outbox = outbox;
    this.mapper = mapper;
    this.tx = new TransactionTemplate(txm);
  }

  public ReplayLogEntry replay(String actor, long failedEventId) {
    Replayable fe = failedEvents.find(failedEventId)
        .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy event lỗi"));
    ReplayLogEntry entry = tx.execute(status -> {
      Optional<String> refusal = refusal(fe);
      if (refusal.isPresent()) {
        return failedEvents.appendReplayLog(actor, fe.id(), fe.loanId(), "REFUSED", refusal.get());
      }
      String source = fe.topic().substring(0, fe.topic().length() - ".DLT".length());
      outbox.writeRaw(source, fe.messageKey() != null ? fe.messageKey() : fe.loanId().toString(), fe.rawValue(),
          headers(fe), fe.eventType(), fe.traceId());
      return failedEvents.appendReplayLog(actor, fe.id(), fe.loanId(), "REPLAYED", "Đã phát lại vào " + source);
    });
    if ("REFUSED".equals(entry.result())) {
      throw new ApiException(HttpStatus.CONFLICT, "REPLAY_NOT_ALLOWED", entry.reason());
    }
    return entry;
  }

  private Optional<String> refusal(Replayable fe) {
    if (!fe.topic().endsWith(".DLT")) {
      return Optional.of("Event không nằm trong topic .DLT");
    }
    if (fe.loanId() == null || fe.eventId() == null) {
      return Optional.of("Thiếu loanId hoặc eventId, không thể phát lại");
    }
    Optional<String> status = loans.status(fe.loanId());
    if (status.isEmpty()) {
      return Optional.of("Hồ sơ không có trong read model");
    }
    if (DEAD_LOANS.contains(status.get()) && !NON_ADVANCING_GROUPS.contains(fe.consumerGroup())) {
      return Optional.of("Hồ sơ đã " + status.get() + ": event cần Loan/luồng xử lý áp dụng nên không được phát lại");
    }
    return Optional.empty();
  }

  /** Headers of the original record (minus the DLT diagnostics) plus the replay marker. */
  private Map<String, String> headers(Replayable fe) {
    Map<String, String> out = new LinkedHashMap<>();
    if (fe.headersJson() != null) {
      try {
        out.putAll(mapper.readValue(fe.headersJson(), new TypeReference<Map<String, String>>() {}));
      } catch (Exception e) {
        throw new IllegalStateException("stored headers unreadable for failed event " + fe.id(), e);
      }
    }
    out.put("x-replay", "true");
    return out;
  }
}
