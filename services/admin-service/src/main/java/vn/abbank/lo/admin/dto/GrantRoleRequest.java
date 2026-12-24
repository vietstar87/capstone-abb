package vn.abbank.lo.admin.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record GrantRoleRequest(@NotBlank @Pattern(regexp = "CUSTOMER|OFFICER|ADMIN") String role) {}
