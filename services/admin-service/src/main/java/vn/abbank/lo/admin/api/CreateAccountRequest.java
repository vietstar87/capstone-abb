package vn.abbank.lo.admin.api;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateAccountRequest(
    @NotBlank @Size(min = 3, max = 100) String username,
    @NotBlank @Email String email,
    @NotBlank @Size(max = 200) String fullName,
    @NotBlank @Size(min = 8, max = 200) String password,
    Boolean temporary,
    @NotBlank @Pattern(regexp = "CUSTOMER|OFFICER|ADMIN") String role) {}
