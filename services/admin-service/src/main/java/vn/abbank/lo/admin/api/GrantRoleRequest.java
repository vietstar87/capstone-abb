package vn.abbank.lo.admin.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record GrantRoleRequest(@NotBlank @Pattern(regexp = "CUSTOMER|OFFICER|ADMIN") String role) {}
