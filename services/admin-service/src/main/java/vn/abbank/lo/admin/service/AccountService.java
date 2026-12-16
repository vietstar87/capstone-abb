package vn.abbank.lo.admin.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;
import vn.abbank.lo.admin.dto.AccountView;
import vn.abbank.lo.admin.dto.CreateAccountRequest;
import vn.abbank.lo.admin.dto.PermissionLogEntry;
import vn.abbank.lo.admin.model.PermissionChangeLog;
import vn.abbank.lo.admin.repository.PermissionChangeLogRepository;
import vn.abbank.lo.common.error.ApiException;
import vn.abbank.lo.common.error.ErrorEnvelope;
import vn.abbank.lo.common.keycloak.KeycloakAdminClient;

/**
 * Identity administration through Keycloak (the only IdP). BR-07 line 1: every grant/revoke runs in one admin_svc
 * transaction holding {@code pg_advisory_xact_lock(hashtext(subject))}, reads the effective roles before and after,
 * and takes back the just-granted role when OFFICER and ADMIN would meet. Outcomes are always logged: the verdict is
 * computed inside the transaction and the {@code 409} is raised only after the log row has committed.
 */
@Service
public class AccountService {

  public static final Set<String> ROLES = Set.of("CUSTOMER", "OFFICER", "ADMIN");

  private static final Logger log = LoggerFactory.getLogger(AccountService.class);

  private final KeycloakAdminClient keycloak;
  private final RealmRoleMappings roleMappings;
  private final PermissionChangeLogRepository permissionLog;
  private final TransactionTemplate tx;

  public AccountService(
      KeycloakAdminClient keycloak,
      RealmRoleMappings roleMappings,
      PermissionChangeLogRepository permissionLog,
      PlatformTransactionManager txm) {
    this.keycloak = keycloak;
    this.roleMappings = roleMappings;
    this.permissionLog = permissionLog;
    this.tx = new TransactionTemplate(txm);
  }

  /** Outcome computed inside the transaction, turned into an HTTP answer after the commit. */
  private record Outcome(AccountView account, ApiException error) {
    static Outcome ok(AccountView a) {
      return new Outcome(a, null);
    }

    static Outcome failed(ApiException e) {
      return new Outcome(null, e);
    }

    AccountView orThrow() {
      if (error != null) {
        throw error;
      }
      return account;
    }
  }

  public AccountView create(String actor, CreateAccountRequest req) {
    if (Boolean.TRUE.equals(req.temporary())) {
      throw validation("temporary", "chỉ hỗ trợ temporary=false");
    }
    String subject = remote(() -> keycloak.createUser(req.username(), req.email(), req.fullName(), req.password()));
    return tx.execute(status -> {
      lock(subject);
      try {
        roleMappings.grant(subject, req.role());
        keycloak.logout(subject);
        appendLog(actor, subject, "CREATE", req.role(), "OK", null);
        return Outcome.ok(view(subject));
      } catch (RestClientException e) {
        log.error("granting {} to the new account {} failed", req.role(), subject, e);
        appendLog(actor, subject, "CREATE", req.role(), "REJECTED", "Keycloak không cấp được quyền");
        return Outcome.failed(unavailable());
      }
    }).orThrow();
  }

  public AccountView disable(String actor, String subject) {
    return tx.execute(status -> {
      lock(subject);
      try {
        keycloak.getUser(subject);
        keycloak.setEnabled(subject, false);
        keycloak.logout(subject);
        appendLog(actor, subject, "DISABLE", null, "OK", null);
        return Outcome.ok(view(subject));
      } catch (HttpClientErrorException.NotFound e) {
        return Outcome.failed(notFound());
      } catch (RestClientException e) {
        log.error("disabling {} failed", subject, e);
        appendLog(actor, subject, "DISABLE", null, "REJECTED", "Keycloak không phản hồi");
        return Outcome.failed(unavailable());
      }
    }).orThrow();
  }

  public AccountView grant(String actor, String subject, String role) {
    requireRole(role);
    return tx.execute(status -> {
      lock(subject);
      boolean granted = false;
      try {
        keycloak.getUser(subject);
        List<String> before = keycloak.effectiveRealmRoles(subject);
        if (before.contains(role)) {
          appendLog(actor, subject, "GRANT", role, "OK", "đã có quyền này");
          return Outcome.ok(view(subject));
        }
        roleMappings.grant(subject, role);
        granted = true;
        List<String> after = keycloak.effectiveRealmRoles(subject);
        if (after.contains("OFFICER") && after.contains("ADMIN")) {
          roleMappings.revoke(subject, role);
          keycloak.logout(subject);
          appendLog(actor, subject, "GRANT", role, "REJECTED",
              "OFFICER và ADMIN không được cùng một tài khoản (BR-07)");
          return Outcome.failed(new ApiException(HttpStatus.CONFLICT, "ROLE_CONFLICT",
              "Không thể cấp quyền: một tài khoản không được đồng thời có quyền phê duyệt và quản trị"));
        }
        keycloak.logout(subject);
        appendLog(actor, subject, "GRANT", role, "OK", null);
        return Outcome.ok(view(subject));
      } catch (HttpClientErrorException.NotFound e) {
        return Outcome.failed(notFound());
      } catch (RestClientException e) {
        log.error("granting {} to {} failed", role, subject, e);
        if (granted) {
          undo(subject, role);
        }
        appendLog(actor, subject, "GRANT", role, "REJECTED", "Keycloak không phản hồi");
        return Outcome.failed(unavailable());
      }
    }).orThrow();
  }

  public AccountView revoke(String actor, String subject, String role) {
    requireRole(role);
    return tx.execute(status -> {
      lock(subject);
      try {
        keycloak.getUser(subject);
        roleMappings.revoke(subject, role);
        keycloak.logout(subject);
        appendLog(actor, subject, "REVOKE", role, "OK", null);
        return Outcome.ok(view(subject));
      } catch (HttpClientErrorException.NotFound e) {
        return Outcome.failed(notFound());
      } catch (RestClientException e) {
        log.error("revoking {} from {} failed", role, subject, e);
        appendLog(actor, subject, "REVOKE", role, "REJECTED", "Keycloak không phản hồi");
        return Outcome.failed(unavailable());
      }
    }).orThrow();
  }

  /** Outside any lock/transaction: used to answer the POST responses of read-only calls too. */
  private AccountView view(String subject) {
    JsonNode user = keycloak.getUser(subject);
    List<String> roles = keycloak.effectiveRealmRoles(subject).stream().filter(ROLES::contains).sorted().toList();
    return new AccountView(subject, text(user, "username"), text(user, "email"), user.path("enabled").asBoolean(true), roles);
  }

  private void undo(String subject, String role) {
    try {
      roleMappings.revoke(subject, role);
    } catch (RestClientException e) {
      log.error("could not take back {} from {} after a failure; fix by hand", role, subject, e);
    }
  }

  private void lock(String subject) {
    permissionLog.lockSubject(subject);
  }

  private void appendLog(String actor, String target, String action, String role, String result, String reason) {
    permissionLog.save(new PermissionChangeLog(actor, target, action, role, result, reason));
  }

  private <T> T remote(Supplier<T> call) {
    try {
      return call.get();
    } catch (HttpClientErrorException.Conflict e) {
      throw new ApiException(HttpStatus.CONFLICT, "CONFLICT", "Tên đăng nhập hoặc email đã tồn tại");
    } catch (HttpClientErrorException.BadRequest e) {
      throw validation("account", "Keycloak từ chối dữ liệu tài khoản");
    } catch (RestClientException e) {
      log.error("keycloak call failed", e);
      throw unavailable();
    }
  }

  private static void requireRole(String role) {
    if (!ROLES.contains(role)) {
      throw validation("role", "phải là một trong CUSTOMER, OFFICER, ADMIN");
    }
  }

  private static ApiException validation(String field, String reason) {
    return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Dữ liệu không hợp lệ",
        List.of(new ErrorEnvelope.FieldError(field, reason)));
  }

  private static ApiException unavailable() {
    return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "DEPENDENCY_UNAVAILABLE",
        "Hệ thống danh tính tạm thời không khả dụng, vui lòng thử lại sau");
  }

  private static ApiException notFound() {
    return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy tài khoản");
  }

  private static String text(JsonNode n, String field) {
    JsonNode v = n.get(field);
    return v == null || v.isNull() ? null : v.asText();
  }

  public List<PermissionLogEntry> permissionLog() {
    return permissionLog.findAllByOrderByIdDesc(PageRequest.of(0, 500)).stream()
        .map(e -> new PermissionLogEntry(e.getId(), e.getActor(), e.getTargetSubject(), e.getAction(), e.getRole(),
            e.getResult(), e.getReason(), e.getAt()))
        .toList();
  }
}
