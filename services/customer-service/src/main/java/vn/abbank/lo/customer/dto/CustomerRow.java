package vn.abbank.lo.customer.dto;

import java.util.UUID;

public record CustomerRow(UUID id, String fullName, String email, String phone, boolean active) {}
