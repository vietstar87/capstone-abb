package vn.abbank.lo.admin.controller;

import vn.abbank.lo.admin.dto.AccountView;
import vn.abbank.lo.admin.dto.CreateAccountRequest;
import vn.abbank.lo.admin.dto.GrantRoleRequest;
import vn.abbank.lo.admin.dto.PermissionLogEntry;

import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.abbank.lo.admin.service.AccountService;
import vn.abbank.lo.admin.repository.PermissionLogStore;

/** Account and role management plus the immutable permission log. No decision endpoint exists here (BR-06). */
@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasRole('ADMIN')")
public class AccountController {

  private final AccountService accounts;
  private final PermissionLogStore permissionLog;

  public AccountController(AccountService accounts, PermissionLogStore permissionLog) {
    this.accounts = accounts;
    this.permissionLog = permissionLog;
  }

  @PostMapping("/accounts")
  @ResponseStatus(HttpStatus.CREATED)
  public AccountView create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CreateAccountRequest request) {
    return accounts.create(jwt.getSubject(), request);
  }

  @PostMapping("/accounts/{subject}/disable")
  public AccountView disable(@AuthenticationPrincipal Jwt jwt, @PathVariable String subject) {
    return accounts.disable(jwt.getSubject(), subject);
  }

  @PostMapping("/accounts/{subject}/roles")
  public AccountView grant(
      @AuthenticationPrincipal Jwt jwt, @PathVariable String subject, @Valid @RequestBody GrantRoleRequest request) {
    return accounts.grant(jwt.getSubject(), subject, request.role());
  }

  @DeleteMapping("/accounts/{subject}/roles/{role}")
  public AccountView revoke(@AuthenticationPrincipal Jwt jwt, @PathVariable String subject, @PathVariable String role) {
    return accounts.revoke(jwt.getSubject(), subject, role);
  }

  @GetMapping("/permission-log")
  public List<PermissionLogEntry> permissionLog() {
    return permissionLog.newestFirst(500);
  }
}
