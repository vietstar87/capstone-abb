package vn.abbank.lo.e2e.support;

import static io.restassured.RestAssured.given;

import io.cucumber.java.Before;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.awaitility.Awaitility;
import vn.abbank.lo.e2e.support.KeycloakUserFactory.TestUser;

/**
 * Per-scenario state and REST helpers for the loan-origination stories (US1..US5). Scenarios run sequentially in one
 * thread, so the state is static and reset by a Cucumber hook. Every actor owns a real Keycloak account created
 * through {@link KeycloakUserFactory}; no database access and no fixed sleeps (Awaitility, 60s cap).
 */
public final class LoanWorld {

  public static final Duration CAP = Duration.ofSeconds(60);
  public static final String VALID_PURPOSE = "Mua xe oto cho gia dinh";

  /** A scenario participant: a real Keycloak user plus the last API interaction. */
  public static final class Actor {
    public final String alias;
    public TestUser user;
    public String token;
    public String loanId;
    public String lastKey;
    public Response last;
    public final List<String> loanIds = new java.util.ArrayList<>();

    Actor(String alias) { this.alias = alias; }

    public String sub() { return user.id(); }
  }

  private static final Map<String, Actor> ACTORS = new LinkedHashMap<>();
  private static String verifierToken;
  private static String adminToken;

  @Before(order = 0)
  public void reset() {
    ACTORS.clear();
    verifierToken = null;
    adminToken = null;
    officerToken = null;
  }

  // ---------------------------------------------------------------- actors

  public static Actor actor(String alias) {
    Actor a = ACTORS.get(alias);
    if (a == null) {
      throw new IllegalStateException("unknown actor '" + alias + "', declared: " + ACTORS.keySet());
    }
    return a;
  }

  public static Actor register(String alias, String role) {
    Actor a = new Actor(alias);
    a.user = KeycloakUserFactory.create(role);
    a.token = a.user.token();
    ACTORS.put(alias, a);
    return a;
  }

  /** Registers the seeded admin1 account as an actor (no Keycloak user is created). */
  public static Actor registerSeededAdmin(String alias) {
    Actor a = new Actor(alias);
    a.token = Tokens.seededAdmin();
    ACTORS.put(alias, a);
    return a;
  }

  /** Grants an additional realm role straight in Keycloak (used for role-combination scenarios) and re-logs in. */
  public static void grantRealmRole(Actor a, String role) {
    String admin = keycloakAdminToken();
    Map<String, Object> rep = given().auth().oauth2(admin).get(kcAdmin("/roles/" + role)).then().statusCode(200)
        .extract().as(new io.restassured.common.mapper.TypeRef<Map<String, Object>>() {});
    given().auth().oauth2(admin).contentType(ContentType.JSON).body(List.of(rep))
        .post(kcAdmin("/users/" + a.user.id() + "/role-mappings/realm")).then().statusCode(204);
    a.token = a.user.token();
  }

  private static String kcAdmin(String path) {
    return E2eEnv.keycloakUrl() + "/admin/realms/loan" + path;
  }

  private static String keycloakAdminToken() {
    return given().contentType("application/x-www-form-urlencoded")
        .formParam("grant_type", "password").formParam("client_id", "admin-cli")
        .formParam("username", E2eEnv.get("KEYCLOAK_ADMIN")).formParam("password", E2eEnv.get("KEYCLOAK_ADMIN_PASSWORD"))
        .post(E2eEnv.keycloakUrl() + "/realms/master/protocol/openid-connect/token")
        .then().statusCode(200).extract().path("access_token");
  }

  public static String verifier() {
    if (verifierToken == null) {
      verifierToken = Tokens.verifier();
    }
    return verifierToken;
  }

  private static String officerToken;

  /** Neutral queue reader for waiting, independent of the (possibly role-conflicted) actor under test. */
  public static String seededOfficer() {
    if (officerToken == null) {
      officerToken = Tokens.seededOfficer();
    }
    return officerToken;
  }

  public static String seededAdmin() {
    if (adminToken == null) {
      adminToken = Tokens.seededAdmin();
    }
    return adminToken;
  }

  // ---------------------------------------------------------------- request helpers

  private static RequestSpecification as(String token) {
    return given().auth().oauth2(token).accept(ContentType.JSON);
  }

  public static Response log(Response r) {
    EvidenceHooks.note(r.getStatusCode() + " " + r.asString());
    return r;
  }

  public static String newKey() {
    return "e2e-" + UUID.randomUUID();
  }

  public static Map<String, Object> loanBody(Object amount, Object term, String purpose, Object income, String currency) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("amount", amount);
    m.put("termMonths", term);
    m.put("purpose", purpose);
    m.put("declaredMonthlyIncome", income);
    m.put("currency", currency);
    return m;
  }

  public static Map<String, Object> loanBody(long amount, int term, long income) {
    return loanBody(amount, term, VALID_PURPOSE, income, "VND");
  }

  public static Map<String, Object> validBody() {
    return loanBody(100_000_000L, 24, 20_000_000L);
  }

  public static Response postLoan(String token, Map<String, Object> body, String key) {
    RequestSpecification spec = as(token).contentType(ContentType.JSON).body(body);
    if (key != null) {
      spec = spec.header("Idempotency-Key", key);
    }
    EvidenceHooks.note("POST /api/v1/loans key=" + key + " body=" + body);
    return log(spec.post(E2eEnv.serviceUrl("loan") + "/api/v1/loans"));
  }

  /** Submits as the actor, remembers key/response and (when created or replayed) the loan id. */
  public static Response submit(Actor a, Map<String, Object> body, String key) {
    a.lastKey = key;
    a.last = postLoan(a.token, body, key);
    if (a.last.statusCode() == 201 || a.last.statusCode() == 200) {
      String id = a.last.path("id");
      a.loanId = id;
      if (!a.loanIds.contains(id)) {
        a.loanIds.add(id);
      }
    }
    return a.last;
  }

  public static Response getLoan(String token, String loanId) {
    return log(as(token).get(E2eEnv.serviceUrl("loan") + "/api/v1/loans/" + loanId));
  }

  public static Response listLoans(String token) {
    return log(as(token).get(E2eEnv.serviceUrl("loan") + "/api/v1/loans"));
  }

  public static Response cancel(String token, String loanId) {
    return log(as(token).post(E2eEnv.serviceUrl("loan") + "/api/v1/loans/" + loanId + "/cancel"));
  }

  public static Response queue(String token) {
    return log(as(token).get(E2eEnv.serviceUrl("approval") + "/api/v1/approvals/queue"));
  }

  public static Response decide(String token, String loanId, Map<String, Object> body) {
    EvidenceHooks.note("POST decision " + loanId + " " + body);
    return log(as(token).contentType(ContentType.JSON).body(body)
        .post(E2eEnv.serviceUrl("approval") + "/api/v1/approvals/" + loanId + "/decision"));
  }

  public static Response decisionRecord(String loanId) {
    return log(as(verifier()).get(E2eEnv.serviceUrl("approval") + "/internal/decisions/" + loanId));
  }

  public static Response assessment(String loanId) {
    return log(as(verifier()).get(E2eEnv.serviceUrl("scoring") + "/internal/assessments/" + loanId));
  }

  public static Response customerDisbursement(String token, String loanId) {
    return log(as(token).queryParam("loanId", loanId).get(E2eEnv.serviceUrl("disbursement") + "/api/v1/disbursements"));
  }

  public static Response disbursementRecord(String loanId) {
    return log(as(verifier()).get(E2eEnv.serviceUrl("disbursement") + "/internal/disbursements/" + loanId));
  }

  public static Response notifications(String token) {
    return log(as(token).get(E2eEnv.serviceUrl("notification") + "/api/v1/notifications"));
  }

  public static Response markRead(String token, String notificationId) {
    return log(as(token).post(E2eEnv.serviceUrl("notification") + "/api/v1/notifications/" + notificationId + "/read"));
  }

  public static List<Map<String, Object>> notificationsOfLoan(String loanId) {
    return as(verifier()).queryParam("loanId", loanId).get(E2eEnv.serviceUrl("notification") + "/internal/notifications")
        .then().statusCode(200).extract().as(new io.restassured.common.mapper.TypeRef<List<Map<String, Object>>>() {});
  }

  public static long notificationCount(String loanId, String type) {
    return notificationsOfLoan(loanId).stream().filter(n -> type.equals(n.get("type"))).count();
  }

  // ---------------------------------------------------------------- waiting

  public static void awaitLoanStatus(Actor a, String loanId, String status) {
    Awaitility.await("loan " + loanId + " reaches " + status).atMost(CAP).pollInterval(Duration.ofMillis(250))
        .until(() -> status.equals(getLoan(a.token, loanId).path("status")));
  }

  /** Waits until the loan is in the shared officer queue and returns its entry. */
  public static Map<String, Object> awaitQueueEntry(String officerToken, String loanId) {
    Map<String, Object>[] found = new Map[1];
    Awaitility.await("loan " + loanId + " listed in approval queue").atMost(CAP).pollInterval(Duration.ofMillis(300)).until(() -> {
      Response r = queue(officerToken);
      if (r.statusCode() != 200) {
        return false;
      }
      List<Map<String, Object>> items = r.jsonPath().getList("$");
      found[0] = items.stream().filter(e -> loanId.equals(e.get("loanId"))).findFirst().orElse(null);
      return found[0] != null;
    });
    return found[0];
  }

  /**
   * The decision API answers 404 until the approval service has queued the loan, which can trail the loan's own
   * WAITING_APPROVAL status. Waits for the queue entry unless the loan is already closed (then the decision API is
   * expected to answer with its own refusal).
   */
  public static void awaitDecidable(Actor owner) {
    if (decisionRecord(owner.loanId).statusCode() == 200) {
      return;
    }
    String status = getLoan(owner.token, owner.loanId).path("status");
    if (List.of("PENDING", "SCORING", "WAITING_APPROVAL").contains(status)) {
      awaitQueueEntry(seededOfficer(), owner.loanId);
    }
  }

  public static long queueOccurrences(String officerToken, String loanId) {
    Response r = queue(officerToken);
    if (r.statusCode() != 200) {
      throw new IllegalStateException("queue answered " + r.statusCode());
    }
    List<Map<String, Object>> items = r.jsonPath().getList("$");
    return items.stream().filter(e -> loanId.equals(e.get("loanId"))).count();
  }

  // ---------------------------------------------------------------- parallelism

  /** Runs the tasks at the same instant on separate threads (released by one latch) and returns results in order. */
  public static <T> List<T> parallel(List<Callable<T>> tasks) {
    ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
    try {
      CountDownLatch ready = new CountDownLatch(tasks.size());
      CountDownLatch go = new CountDownLatch(1);
      List<Future<T>> futures = new java.util.ArrayList<>();
      for (Callable<T> t : tasks) {
        futures.add(pool.submit(() -> {
          ready.countDown();
          go.await();
          return t.call();
        }));
      }
      ready.await();
      go.countDown();
      List<T> out = new java.util.ArrayList<>();
      for (Future<T> f : futures) {
        out.add(f.get(CAP.toSeconds(), java.util.concurrent.TimeUnit.SECONDS));
      }
      return out;
    } catch (Exception e) {
      throw new IllegalStateException("parallel run failed", e);
    } finally {
      pool.shutdownNow();
    }
  }
}
