package vn.abbank.lo.approval;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import vn.abbank.lo.approval.KeycloakTestAdmin.Account;
import vn.abbank.lo.common.test.TokenFactory;

@Tag("BR-06")
@Tag("BR-07")
class RoleAndSeparationIT extends ApprovalITSupport {

  private UUID waiting() {
    return queued(UUID.randomUUID(), "MANUAL_REVIEW", "WAITING_APPROVAL");
  }

  @Test
  void adminTokenCannotDecide() {
    UUID loanId = waiting();
    Resp r = decide(TokenFactory.user("admin1", "Admin-pass-1"), loanId, approve());
    assertThat(r.status()).isEqualTo(403);
    assertThat(r.code()).isEqualTo("FORBIDDEN");
    assertThat(entryState(loanId)).isEqualTo("QUEUED");
    assertThat(get("/api/v1/approvals/queue", TokenFactory.user("admin1", "Admin-pass-1")).status()).isEqualTo(403);
  }

  @Test
  void customerTokenCannotDecide() {
    UUID loanId = waiting();
    Resp r = decide(TokenFactory.user("customer1", "Customer-pass-1"), loanId, approve());
    assertThat(r.status()).isEqualTo(403);
    assertThat(entryState(loanId)).isEqualTo("QUEUED");
  }

  @Test
  void tokenCarryingBothRolesIsRefusedWithRoleConflict() {
    Account both = KeycloakTestAdmin.createUser("OFFICER", "ADMIN");
    UUID loanId = waiting();
    Resp r = decide(both.token(), loanId, approve());
    assertThat(r.status()).isEqualTo(403);
    assertThat(r.code()).isEqualTo("ROLE_CONFLICT");
    assertThat(entryState(loanId)).isEqualTo("QUEUED");
  }

  @Test
  void adminGrantedInKeycloakAfterTheTokenWasIssuedIsStillRefused() throws Exception {
    Account officer = KeycloakTestAdmin.createUser("OFFICER");
    String oldToken = officer.token(); // OFFICER only
    KeycloakTestAdmin.grant(officer.id(), "ADMIN"); // granted straight in the IdP, bypassing the application
    UUID loanId = waiting();
    Resp r = decide(oldToken, loanId, approve());
    assertThat(r.status()).isEqualTo(403);
    assertThat(r.code()).isEqualTo("ROLE_CONFLICT");
    assertThat(entryState(loanId)).isEqualTo("QUEUED");
  }

  @Test
  void officerRoleRevokedAfterTheTokenWasIssuedIsRefused() throws Exception {
    Account officer = KeycloakTestAdmin.createUser("OFFICER");
    String oldToken = officer.token();
    KeycloakTestAdmin.revoke(officer.id(), "OFFICER");
    UUID loanId = waiting();
    Resp r = decide(oldToken, loanId, approve());
    assertThat(r.status()).isEqualTo(403);
    assertThat(r.code()).isEqualTo("FORBIDDEN");
    assertThat(entryState(loanId)).isEqualTo("QUEUED");
  }

  @Test
  void officerCannotDecideTheirOwnLoan() throws Exception {
    Account officer = KeycloakTestAdmin.createUser("OFFICER");
    String token = officer.token();
    UUID own = queued(UUID.fromString(KeycloakTestAdmin.subject(token)), "ELIGIBLE", "WAITING_APPROVAL");
    Resp r = decide(token, own, approve());
    assertThat(r.status()).isEqualTo(403);
    assertThat(r.code()).isEqualTo("SELF_DECISION");
    assertThat(entryState(own)).isEqualTo("QUEUED");
    // another officer may decide it
    assertThat(decide(officer1(), own, approve()).status()).isEqualTo(200);
  }

  @Test
  void keycloakDownMeansServiceUnavailableAndNothingIsDecided() {
    UUID loanId = waiting();
    String token = officer1();
    KEYCLOAK_ADMIN.stop();
    try {
      Resp r = decide(token, loanId, approve());
      assertThat(r.status()).isEqualTo(503);
      assertThat(r.code()).isEqualTo("DEPENDENCY_UNAVAILABLE");
      assertThat(entryState(loanId)).isEqualTo("QUEUED");
    } finally {
      KEYCLOAK_ADMIN.start();
    }
    assertThat(decide(token, loanId, approve()).status()).isEqualTo(200);
  }
}
