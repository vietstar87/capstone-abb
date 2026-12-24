package vn.abbank.lo.notification.model;

import java.time.Instant;
import java.util.UUID;

public record NotificationView(
    UUID id, UUID loanId, String type, String content, boolean simulated, Instant createdAt, Instant readAt) {}
