package vn.abbank.lo.notification.service;

import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.abbank.lo.common.error.ApiException;
import vn.abbank.lo.notification.model.NotificationView;
import vn.abbank.lo.notification.model.Notification;
import vn.abbank.lo.notification.repository.NotificationRepository;

/** Customers read their own notifications (BR-08); the by-loan list serves BR-11 verification. */
@Service
public class NotificationQueryService {

  public record NotificationList(long unreadCount, List<NotificationView> items) {}

  private final NotificationRepository repo;

  public NotificationQueryService(NotificationRepository repo) {
    this.repo = repo;
  }

  @Transactional(readOnly = true)
  public NotificationList mine(UUID customerId) {
    return new NotificationList(repo.countByCustomerIdAndReadAtIsNull(customerId),
        repo.findByCustomerIdOrderByCreatedAtDescIdAsc(customerId).stream().map(NotificationQueryService::view).toList());
  }

  /** 404 (not 403) for someone else's notification so its existence is not leaked. */
  @Transactional
  public NotificationView markRead(UUID id, UUID customerId) {
    repo.markRead(id, customerId);
    return repo.findByIdAndCustomerId(id, customerId).map(NotificationQueryService::view)
        .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy thông báo"));
  }

  @Transactional(readOnly = true)
  public List<NotificationView> byLoan(UUID loanId) {
    return repo.findByLoanIdOrderByCreatedAtAscIdAsc(loanId).stream().map(NotificationQueryService::view).toList();
  }

  private static NotificationView view(Notification n) {
    return new NotificationView(n.getId(), n.getLoanId(), n.getType(), n.getContent(), n.isSimulated(),
        n.getCreatedAt(), n.getReadAt());
  }
}
