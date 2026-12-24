package vn.abbank.lo.loan;

import static org.awaitility.Awaitility.await;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import vn.abbank.lo.common.event.EnvelopeCodec;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.test.InfraTestBase;
import vn.abbank.lo.common.test.TokenFactory;

/**
 * One Spring context for every IT of this module: real PostgreSQL, Kafka, Keycloak and Redis containers, and a
 * JDK HTTP stub standing in for Customer.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(LoanTestConfig.class)
public abstract class LoanITBase {

  protected static final ObjectMapper JSON = new ObjectMapper();
  protected static final HttpClient HTTP = HttpClient.newHttpClient();
  private static GenericContainer<?> redis;

  private static synchronized GenericContainer<?> redis() {
    if (redis == null) {
      redis = new GenericContainer<>("redis:7").withExposedPorts(6379);
      redis.start();
    }
    return redis;
  }

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    InfraTestBase.registerDatabaseAndKafka(r, "public");
    InfraTestBase.registerKeycloak(r, "loan-service");
    r.add("spring.data.redis.host", () -> redis().getHost());
    r.add("spring.data.redis.port", () -> redis().getMappedPort(6379));
    r.add("lo.customer.base-url", () -> CustomerStub.get().baseUrl());
    r.add("lo.service-auth.token-uri", () -> InfraTestBase.issuer() + "/protocol/openid-connect/token");
    r.add("lo.service-auth.client-secret", () -> "test-loan-service-secret");
  }

  @Value("${local.server.port}") protected int port;
  @PersistenceContext protected EntityManager em;
  @Autowired protected PlatformTransactionManager txm;
  @Autowired protected KafkaTemplate<String, String> kafka;
  @Autowired protected EnvelopeCodec codec;
  @Autowired protected StringRedisTemplate redisTemplate;

  public record Resp(int status, String body) {
    public JsonNode json() {
      try {
        return JSON.readTree(body);
      } catch (Exception e) {
        throw new IllegalStateException(body, e);
      }
    }
  }

  @BeforeEach
  void resetState() {
    truncateAll();
    redisTemplate.execute((org.springframework.data.redis.core.RedisCallback<Object>) c -> {
      c.serverCommands().flushAll();
      return null;
    });
    CustomerStub.get().reset();
  }

  /** The outbox relay and consumers keep touching these tables, so a TRUNCATE can lose a deadlock: retry it. */
  private void truncateAll() {
    for (int attempt = 1; ; attempt++) {
      try {
        exec("TRUNCATE loan_status_history, idempotency_key, loan_event_rejection, loan_timeline_note, loan, "
            + "outbox_event, inbox_event");
        return;
      } catch (RuntimeException e) {
        if (attempt >= 5) {
          throw e;
        }
      }
    }
  }

  // ---- tokens -------------------------------------------------------------------------------------------------

  private static volatile String customerToken;

  protected static String customerToken() {
    if (customerToken == null) {
      customerToken = TokenFactory.user("customer1", "Customer-pass-1");
    }
    return customerToken;
  }

  protected static UUID subOf(String token) {
    try {
      String payload = new String(Base64.getUrlDecoder().decode(token.split("\\.")[1]));
      return UUID.fromString(JSON.readTree(payload).get("sub").asText());
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  protected static UUID customerId() {
    return subOf(customerToken());
  }

  // ---- HTTP ---------------------------------------------------------------------------------------------------

  protected Resp send(String method, String path, String token, String idemKey, String body) {
    try {
      HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
          .header("Content-Type", "application/json");
      if (token != null) {
        b.header("Authorization", "Bearer " + token);
      }
      if (idemKey != null) {
        b.header("Idempotency-Key", idemKey);
      }
      b.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
      HttpResponse<String> res = HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString());
      return new Resp(res.statusCode(), res.body());
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  protected static String body(long amount, int term, String purpose, long income, String currency) {
    return "{\"amount\":" + amount + ",\"termMonths\":" + term + ",\"purpose\":\"" + purpose
        + "\",\"declaredMonthlyIncome\":" + income + ",\"currency\":\"" + currency + "\"}";
  }

  protected static String validBody() {
    return body(15_000_000, 12, "Mua xe may di lam", 20_000_000, "VND");
  }

  protected static String validBody(long amount) {
    return body(amount, 12, "Mua xe may di lam", 20_000_000, "VND");
  }

  protected static String newKey() {
    return "key-" + UUID.randomUUID().toString().replace("-", "");
  }

  protected Resp submit(String key, String body) {
    return send("POST", "/api/v1/loans", customerToken(), key, body);
  }

  protected UUID submitOk(long amount) {
    Resp r = submit(newKey(), validBody(amount));
    if (r.status() != 201) {
      throw new AssertionError("submit failed: " + r.status() + " " + r.body());
    }
    return UUID.fromString(r.json().get("id").asText());
  }

  protected Resp getLoan(UUID id) {
    return send("GET", "/api/v1/loans/" + id, customerToken(), null, null);
  }

  // ---- DB / events --------------------------------------------------------------------------------------------

  protected String status(UUID loanId) {
    return strings("SELECT status FROM loan WHERE id = ?", loanId).stream().findFirst().orElse(null);
  }

  protected void awaitStatus(UUID loanId, String expected) {
    try {
      await().atMost(Duration.ofSeconds(20)).until(() -> expected.equals(status(loanId)));
    } catch (org.awaitility.core.ConditionTimeoutException e) {
      throw new AssertionError("loan " + loanId + " never reached " + expected + "; " + diagnose(loanId), e);
    }
  }

  /** Self-diagnosis for a stuck saga: pins relay vs fake scoring vs loan consumer in one line. */
  protected String diagnose(UUID loanId) {
    return "status=" + status(loanId)
        + " outboxSent=" + count("SELECT count(*) FROM outbox_event WHERE message_key = ? AND sent_at IS NOT NULL", loanId.toString())
        + "/" + count("SELECT count(*) FROM outbox_event WHERE message_key = ?", loanId.toString())
        + " fakeScoringProduced=" + LoanTestConfig.FakeScoring.PRODUCED.containsKey(loanId)
        + " rejections=" + rejections(loanId)
        + " history=" + strings("SELECT to_status FROM loan_status_history WHERE loan_id = ? ORDER BY id", loanId);
  }

  /** Terminates the active loan so the same customer can submit again (legal PENDING/SCORING/... transitions). */
  protected void closeLoan(UUID loanId, String to) {
    exec("UPDATE loan SET status = ? WHERE id = ?", to, loanId);
  }

  protected long count(String sql, Object... params) {
    return ((Number) query(sql, params).getSingleResult()).longValue();
  }

  /** Native query with JDBC-style {@code ?} placeholders (bound as JPA positional parameters). */
  private Query query(String sql, Object... params) {
    StringBuilder numbered = new StringBuilder();
    int n = 0;
    for (char c : sql.toCharArray()) {
      numbered.append(c);
      if (c == '?') {
        numbered.append(++n);
      }
    }
    Query q = em.createNativeQuery(numbered.toString());
    for (int i = 0; i < params.length; i++) {
      q.setParameter(i + 1, params[i]);
    }
    return q;
  }

  @SuppressWarnings("unchecked")
  protected List<String> strings(String sql, Object... params) {
    return ((List<Object>) query(sql, params).getResultList()).stream().map(Object::toString).toList();
  }

  protected String string(String sql, Object... params) {
    return query(sql, params).getSingleResult().toString();
  }

  /** Runs a native DML/DDL statement in its own transaction. */
  protected int exec(String sql, Object... params) {
    return new TransactionTemplate(txm).execute(s -> query(sql, params).executeUpdate());
  }

  /** Inserts a loan row directly (any status), bypassing the service. */
  protected void insertLoan(UUID id, UUID customerId, String status) {
    exec("INSERT INTO loan(id, customer_id, amount, term_months, purpose, declared_monthly_income, currency, status) "
        + "VALUES (?, ?, 15000000, 12, 'Mua xe may di lam', 20000000, 'VND', ?)", id, customerId, status);
  }

  protected long historyRows(UUID loanId, String toStatus) {
    return count("SELECT count(*) FROM loan_status_history WHERE loan_id = ? AND to_status = ?", loanId, toStatus);
  }

  protected long rejections(UUID loanId) {
    return count("SELECT count(*) FROM loan_event_rejection WHERE loan_id = ?", loanId);
  }

  protected EventEnvelope scoringCompleted(UUID loanId, String band) {
    ObjectNode p = codec.mapper().createObjectNode();
    p.put("loanId", loanId.toString());
    p.put("customerId", customerId().toString());
    p.put("score", 987654);
    p.put("band", band);
    p.put("rulesetVersion", 1);
    p.put("assessedAt", Instant.now().toString());
    p.put("amount", 15_000_000L);
    p.put("termMonths", 12);
    p.put("purpose", "Mua xe may di lam");
    p.put("declaredMonthlyIncome", 20_000_000L);
    return EventEnvelope.of("ScoringCompleted", loanId, "scoring-service", "trace-" + loanId, p);
  }

  protected EventEnvelope approval(UUID loanId, boolean approved) {
    ObjectNode p = codec.mapper().createObjectNode();
    p.put("loanId", loanId.toString());
    p.put("customerId", customerId().toString());
    p.put("decidedBy", UUID.randomUUID().toString());
    p.put("decidedAt", Instant.now().toString());
    if (approved) {
      p.put("amount", 15_000_000L);
    } else {
      p.put("rejectReasonCode", "POLICY");
    }
    return EventEnvelope.of(approved ? "ApprovalApproved" : "ApprovalRejected", loanId, "approval-service",
        "trace-" + loanId, p);
  }

  /** ScoringFailed (scoring-results) or ApprovalEnqueueFailed (approval-decisions): schema-valid failure signal. */
  protected EventEnvelope failureSignal(String type, UUID loanId) {
    ObjectNode p = codec.mapper().createObjectNode();
    p.put("loanId", loanId.toString());
    p.put("reason", "test: exhausted");
    p.put("attempts", 5);
    p.put("failedAt", Instant.now().toString());
    return EventEnvelope.of(type, loanId, type.startsWith("Scoring") ? "scoring-service" : "approval-service",
        "trace-" + loanId, p);
  }

  protected EventEnvelope disbursement(String type, UUID loanId) {
    ObjectNode p = codec.mapper().createObjectNode();
    p.put("loanId", loanId.toString());
    p.put("customerId", customerId().toString());
    String now = Instant.now().toString();
    switch (type) {
      case "DisbursementSucceeded" -> p.put("amount", 15_000_000L).put("disbursedAt", now);
      case "DisbursementFailed" -> p.put("amount", 15_000_000L).put("reason", "test").put("failedAt", now);
      default -> p.put("compensatedAt", now);
    }
    p.put("simulated", true);
    return EventEnvelope.of(type, loanId, "disbursement-service", "trace-" + loanId, p);
  }

  protected long outboxEvents(UUID loanId, String eventType) {
    return count("SELECT count(*) FROM outbox_event WHERE message_key = ? AND event_type = ?", loanId.toString(),
        eventType);
  }

  protected Resp cancel(UUID id) {
    return send("POST", "/api/v1/loans/" + id + "/cancel", customerToken(), null, null);
  }

  /** Frees the customer's active-loan slot after a test loan so the same customer can submit again. */
  protected void detachFromCustomer(UUID loanId) {
    exec("UPDATE loan SET customer_id = ? WHERE id = ?", UUID.randomUUID(), loanId);
  }

  protected void publish(String topic, EventEnvelope e, String... headers) {
    try {
      ProducerRecord<String, String> rec = new ProducerRecord<>(topic, e.aggregateId().toString(), codec.serialize(e));
      for (int i = 0; i + 1 < headers.length; i += 2) {
        rec.headers().add(headers[i], headers[i + 1].getBytes());
      }
      kafka.send(rec).get();
    } catch (Exception ex) {
      throw new IllegalStateException(ex);
    }
  }

  /**
   * The partition is ordered: once a sentinel event for an unknown loan produced its rejection row, every earlier
   * record of the topic has been consumed (and acked).
   */
  protected void awaitScoringTopicDrained() {
    UUID sentinel = UUID.randomUUID();
    publish("scoring-results", scoringCompleted(sentinel, "ELIGIBLE"));
    await().atMost(Duration.ofSeconds(20)).until(() -> rejections(sentinel) == 1);
  }

  protected void awaitApprovalTopicDrained() {
    UUID sentinel = UUID.randomUUID();
    publish("approval-decisions", approval(sentinel, true));
    await().atMost(Duration.ofSeconds(20)).until(() -> rejections(sentinel) == 1);
  }

  protected static List<String> fieldNames(JsonNode errorBody) {
    return errorBody.has("fieldErrors")
        ? errorBody.get("fieldErrors").findValuesAsText("field") : List.of();
  }
}
