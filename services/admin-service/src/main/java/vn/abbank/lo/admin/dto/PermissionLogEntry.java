package vn.abbank.lo.admin.dto;

import java.time.Instant;

public record PermissionLogEntry(
    long id, String actor, String targetSubject, String action, String role, String result, String reason, Instant at) {}
