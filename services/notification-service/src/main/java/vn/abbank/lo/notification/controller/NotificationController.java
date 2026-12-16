package vn.abbank.lo.notification.controller;

import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.abbank.lo.notification.model.NotificationView;
import vn.abbank.lo.notification.service.NotificationQueryService;
import vn.abbank.lo.notification.service.NotificationQueryService.NotificationList;

@RestController
public class NotificationController {

  private final NotificationQueryService notifications;

  public NotificationController(NotificationQueryService notifications) {
    this.notifications = notifications;
  }

  @GetMapping("/api/v1/notifications")
  @PreAuthorize("hasRole('CUSTOMER')")
  public NotificationList mine(@AuthenticationPrincipal Jwt jwt) {
    return notifications.mine(UUID.fromString(jwt.getSubject()));
  }

  @PostMapping("/api/v1/notifications/{id}/read")
  @PreAuthorize("hasRole('CUSTOMER')")
  public NotificationView read(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
    return notifications.markRead(id, UUID.fromString(jwt.getSubject()));
  }

  @GetMapping("/internal/notifications")
  public List<NotificationView> byLoan(@RequestParam UUID loanId) {
    return notifications.byLoan(loanId);
  }
}
