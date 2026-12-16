package vn.abbank.lo.approval.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import vn.abbank.lo.approval.client.LoanStatusClient;
import vn.abbank.lo.approval.model.QueueEntry;
import vn.abbank.lo.approval.repository.ApprovalQueueRepository;

/** Shared queue: QUEUED entries that Loan confirms as WAITING_APPROVAL; cancelled/failed ones become VOID. */
@Service
@RequiredArgsConstructor
public class QueueService {

  private static final int BATCH = 100;

  private final ApprovalQueueRepository store;
  private final LoanStatusClient loans;

  public List<QueueEntry> queue() {
    List<QueueEntry> queued = store.queued();
    List<QueueEntry> visible = new ArrayList<>();
    for (int from = 0; from < queued.size(); from += BATCH) {
      List<QueueEntry> chunk = queued.subList(from, Math.min(queued.size(), from + BATCH));
      Map<UUID, String> status = loans.statuses(chunk.stream().map(QueueEntry::loanId).toList());
      Set<UUID> dead = chunk.stream().map(QueueEntry::loanId)
          .filter(id -> "CANCELLED".equals(status.get(id)) || "FAILED".equals(status.get(id))).collect(Collectors.toSet());
      dead.forEach(id -> store.transition(id, "QUEUED", "VOID"));
      chunk.stream().filter(e -> "WAITING_APPROVAL".equals(status.get(e.loanId()))).forEach(visible::add);
    }
    return visible;
  }
}
