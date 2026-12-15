package vn.abbank.lo.admin;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import vn.abbank.lo.admin.KeycloakTestAdmin.Account;

/** BR-07 line 1 (Admin, at grant time) and BR-06; T-04 parallel grants of OFFICER and ADMIN to the same user. */
@Tag("BR-07")
@Tag("BR-06")
@Tag("T-04")
class RoleGrantConcurrencyIT extends AdminITSupport {

  private static String roleBody(String role) {
    return "{\"role\":\"" + role + "\"}";
  }

  @Test
  void twoAdminsGrantingOfficerAndAdminInParallelLeaveExactlyOneRole() throws Exception {
    Account admin1 = KeycloakTestAdmin.createUser("ADMIN");
    Account admin2 = KeycloakTestAdmin.createUser("ADMIN");
    String t1 = admin1.token();
    String t2 = admin2.token();
    Account target = KeycloakTestAdmin.createUser("CUSTOMER");

    ExecutorService pool = Executors.newFixedThreadPool(2);
    CountDownLatch go = new CountDownLatch(1);
    try {
      Future<Resp> officer = pool.submit(() -> {
        go.await();
        return post("/api/v1/admin/accounts/" + target.id() + "/roles", t1, roleBody("OFFICER"));
      });
      Future<Resp> admin = pool.submit(() -> {
        go.await();
        return post("/api/v1/admin/accounts/" + target.id() + "/roles", t2, roleBody("ADMIN"));
      });
      go.countDown();
      List<Resp> results = new ArrayList<>(List.of(officer.get(60, TimeUnit.SECONDS), admin.get(60, TimeUnit.SECONDS)));

      assertThat(results).extracting(Resp::status).containsExactlyInAnyOrder(200, 409);
      Resp refused = results.stream().filter(r -> r.status() == 409).findFirst().orElseThrow();
      assertThat(refused.code()).isEqualTo("ROLE_CONFLICT");
      Resp accepted = results.stream().filter(r -> r.status() == 200).findFirst().orElseThrow();

      // Keycloak is the truth: never both, and exactly the role that was accepted
      List<String> roles = KeycloakTestAdmin.effectiveRoles(target.id());
      assertThat(roles).doesNotContain("SERVICE");
      assertThat(roles.contains("OFFICER") && roles.contains("ADMIN")).isFalse();
      assertThat(roles.contains("OFFICER") ^ roles.contains("ADMIN")).isTrue();
      assertThat(accepted.body().path("roles").toString()).contains(roles.contains("OFFICER") ? "OFFICER" : "ADMIN");

      // both outcomes are in the immutable log, newest first
      Resp log = get("/api/v1/admin/permission-log", t1);
      assertThat(log.status()).isEqualTo(200);
      List<String> entries = new ArrayList<>();
      log.body().forEach(n -> {
        if (target.id().equals(n.path("targetSubject").asText())) {
          entries.add(n.path("action").asText() + ":" + n.path("role").asText() + ":" + n.path("result").asText());
        }
      });
      assertThat(entries).hasSize(2).anyMatch(e -> e.endsWith(":OK")).anyMatch(e -> e.endsWith(":REJECTED"));
      assertThat(entries).allMatch(e -> e.startsWith("GRANT:"));
      long first = log.body().get(0).path("id").asLong();
      long last = log.body().get(log.body().size() - 1).path("id").asLong();
      assertThat(first).isGreaterThan(last);
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void grantingTheConflictingRoleLaterIsRefusedAndTheJustGrantedRoleIsTakenBack() throws Exception {
    Account target = KeycloakTestAdmin.createUser("OFFICER");
    String token = admin1();
    Resp r = post("/api/v1/admin/accounts/" + target.id() + "/roles", token, roleBody("ADMIN"));
    assertThat(r.status()).isEqualTo(409);
    assertThat(r.code()).isEqualTo("ROLE_CONFLICT");
    assertThat(KeycloakTestAdmin.effectiveRoles(target.id())).contains("OFFICER").doesNotContain("ADMIN");
  }

  @Test
  void grantRevokeCreateAndDisableWorkAndEachGrantEndsTheUsersSessions() throws Exception {
    String token = admin1();
    String username = "made-" + System.nanoTime();
    Resp created = post("/api/v1/admin/accounts", token, "{\"username\":\"" + username + "\",\"email\":\"" + username
        + "@example.test\",\"fullName\":\"Nguyen Van A\",\"password\":\"Passw0rd-123\",\"role\":\"CUSTOMER\"}");
    assertThat(created.status()).isEqualTo(201);
    String subject = created.body().path("subject").asText();
    assertThat(created.body().path("roles").toString()).contains("CUSTOMER");
    assertThat(post("/api/v1/admin/accounts", token, "{\"username\":\"" + username + "\",\"email\":\"" + username
        + "@example.test\",\"fullName\":\"Nguyen Van A\",\"password\":\"Passw0rd-123\",\"role\":\"CUSTOMER\"}")
        .status()).isEqualTo(409);

    // the new account can log in with the given non-temporary password, then a grant ends that session
    String userToken = vn.abbank.lo.common.test.TokenFactory.user(username, "Passw0rd-123");
    assertThat(KeycloakTestAdmin.subject(userToken)).isEqualTo(subject);

    assertThat(KeycloakTestAdmin.sessionCount(subject)).isPositive();
    assertThat(post("/api/v1/admin/accounts/" + subject + "/roles", token, roleBody("OFFICER")).status()).isEqualTo(200);
    assertThat(KeycloakTestAdmin.effectiveRoles(subject)).contains("OFFICER");
    assertThat(KeycloakTestAdmin.sessionCount(subject)).isZero();
    assertThat(delete("/api/v1/admin/accounts/" + subject + "/roles/OFFICER", token).status()).isEqualTo(200);
    assertThat(KeycloakTestAdmin.effectiveRoles(subject)).doesNotContain("OFFICER");

    Resp disabled = post("/api/v1/admin/accounts/" + subject + "/disable", token, null);
    assertThat(disabled.status()).isEqualTo(200);
    assertThat(disabled.body().path("enabled").asBoolean()).isFalse();
    assertThat(KeycloakTestAdmin.enabled(subject)).isFalse();

    assertThat(post("/api/v1/admin/accounts/" + subject + "/roles", token, roleBody("SERVICE")).status()).isEqualTo(400);
    assertThat(post("/api/v1/admin/accounts/" + java.util.UUID.randomUUID() + "/roles", token, roleBody("OFFICER"))
        .status()).isEqualTo(404);

    List<String> actions = new ArrayList<>();
    get("/api/v1/admin/permission-log", token).body().forEach(n -> {
      if (subject.equals(n.path("targetSubject").asText())) {
        actions.add(n.path("action").asText());
      }
    });
    assertThat(actions).containsExactly("DISABLE", "REVOKE", "GRANT", "CREATE");
  }

  @Test
  void onlyAdminsMayUseTheApiAndThereIsNoDecisionEndpoint() {
    String officer = vn.abbank.lo.common.test.TokenFactory.user("officer1", "Officer-pass-1");
    assertThat(get("/api/v1/admin/permission-log", officer).status()).isEqualTo(403);
    assertThat(get("/api/v1/admin/loans", officer).status()).isEqualTo(403);
    assertThat(get("/api/v1/admin/loans", null).status()).isEqualTo(401);
    assertThat(post("/api/v1/approvals/" + java.util.UUID.randomUUID() + "/decision", admin1(), "{}").status())
        .isIn(403, 404);
  }
}
