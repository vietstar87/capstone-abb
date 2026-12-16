package vn.abbank.lo.notification.service;

import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import vn.abbank.lo.common.error.ApiException;
import vn.abbank.lo.notification.model.NotificationView;
import vn.abbank.lo.notification.repository.NotificationReadRepository;

/** Customers read their own notifications (BR-08); the by-loan list serves BR-11 verification. */
@Service
public class NotificationQueryService {

  public record NotificationList(long unreadCount, List<NotificationView> items) {}

  private final NotificationReadRepository repo;

  public NotificationQueryService(NotificationReadRepository repo) {
    this.repo = repo;
  }

  public NotificationList mine(UUID customerId) {
    return new NotificationList(repo.unreadCount(customerId), repo.byCustomer(customerId));
  }

  /** 404 (not 403) for someone else's notification so its existence is not leaked. */
  public NotificationView markRead(UUID id, UUID customerId) {
    return repo.markRead(id, customerId)
        .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy thông báo"));
  }

  public List<NotificationView> byLoan(UUID loanId) {
    return repo.byLoan(loanId);
  }
}
