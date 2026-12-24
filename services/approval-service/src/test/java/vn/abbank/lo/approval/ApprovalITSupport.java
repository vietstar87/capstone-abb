package vn.abbank.lo.approval;

import static org.awaitility.Awaitility.await;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import vn.abbank.lo.common.event.EnvelopeCodec;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.test.InfraTestBase;
import vn.abbank.lo.common.test.TokenFactory;

/**
 * One Spring context for every approval IT: real PostgreSQL, Kafka and Keycloak; Loan is the in-test
 * {@link LoanStub}; the Keycloak Admin API is reached through a {@link TcpProxy} that can be cut.
 */
@SpringBootTest(classes = vn.abbank.lo.approval.ApprovalApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(ApprovalITSupport.Topics.class)
abstract class ApprovalITSupport {

  static final LoanStub LOAN = new LoanStub();
  static final TcpProxy KEYCLOAK_ADMIN;
  static final ObjectMapper M = new ObjectMapper();
  private static final HttpClient HTTP = HttpClient.newHttpClient();

  static {
    var kc = InfraTestBase.keycloak();
    KEYCLOAK_ADMIN = new TcpProxy(kc.getHost(), kc.getMappedPort(8080));
  }

  @TestConfiguration
  static class Topics {
    @Bean NewTopic scoringResults() { return new NewTopic("scoring-results", 1, (short) 1); }
    @Bean NewTopic scoringResultsDlt() { return new NewTopic("scoring-results.DLT", 1, (short) 1); }
    @Bean NewTopic approvalDecisions() { return new NewTopic("approval-decisions", 1, (short) 1); }
  }

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    InfraTestBase.registerDatabaseAndKafka(r, "public");
    InfraTestBase.registerKeycloak(r, "approval-service");
    r.add("lo.loan-service.base-url", LOAN::baseUrl);
    r.add("lo.keycloak.base-url", KEYCLOAK_ADMIN::baseUrl);
    // Keycloak checks the token issuer against the request host: token and admin call must use the same host:port
    r.add("lo.service-auth.token-uri", () -> KEYCLOAK_ADMIN.baseUrl() + "/realms/loan/protocol/openid-connect/token");
    r.add("lo.service-auth.client-secret", () -> "test-approval-service-secret");
  }

  @Value("${local.server.port}") int port;
  @Autowired EntityManager em;
  @Autowired TransactionTemplate tx;
  @Autowired EnvelopeCodec codec;
  @Autowired KafkaTemplate<String, String> kafka;
  @Autowired CircuitBreakerRegistry breakers;

  record Resp(int status, JsonNode body) {
    String code() {
      return body.path("code").asText();
    }
  }

  @BeforeEach
  void healthyDependencies() {
    LOAN.start();
    KEYCLOAK_ADMIN.start();
    breakers.circuitBreaker("loan-status").reset();
  }

  // ---- HTTP -----------------------------------------------------------------------------------------------

  Resp get(String path, String token) {
    return send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)), token);
  }

  Resp post(String path, String token, String json) {
    return send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
        .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json)), token);
  }

  Resp decide(String token, UUID loanId, String json) {
    return post("/api/v1/approvals/" + loanId + "/decision", token, json);
  }

  static String approve() {
    return "{\"outcome\":\"APPROVED\"}";
  }

  static String reject(String note) {
    return "{\"outcome\":\"REJECTED\",\"reasonCode\":\"POLICY\",\"note\":\"" + note + "\"}";
  }

  private static Resp send(HttpRequest.Builder b, String token) {
    try {
      if (token != null) {
        b.header("Authorization", "Bearer " + token);
      }
      HttpResponse<String> res = HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString());
      JsonNode body = res.body() == null || res.body().isBlank() ? M.createObjectNode() : M.readTree(res.body());
      return new Resp(res.statusCode(), body);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  static String officer1() {
    return TokenFactory.user("officer1", "Officer-pass-1");
  }

  static String verifier() {
    return TokenFactory.service("e2e-verifier", "test-e2e-verifier-secret");
  }

  // ---- events and data ------------------------------------------------------------------------------------

  EventEnvelope scoringCompleted(UUID loanId, UUID customerId, int score, String band) {
    ObjectNode p = M.createObjectNode();
    p.put("loanId", loanId.toString());
    p.put("customerId", customerId.toString());
    p.put("score", score);
    p.put("band", band);
    p.put("rulesetVersion", 1);
    p.put("assessedAt", Instant.now().toString());
    p.put("amount", 120_000_000L);
    p.put("termMonths", 24);
    p.put("purpose", "Mua xe oto");
    p.put("declaredMonthlyIncome", 25_000_000L);
    return EventEnvelope.of("ScoringCompleted", loanId, "scoring-service", "0af7651916cd43dd8448eb211c80319c", p);
  }

  void send(EventEnvelope e, String... headerKeyValue) {
    ProducerRecord<String, String> rec = new ProducerRecord<>("scoring-results", e.aggregateId().toString(), codec.serialize(e));
    for (int i = 0; i < headerKeyValue.length; i += 2) {
      rec.headers().add(headerKeyValue[i], headerKeyValue[i + 1].getBytes());
    }
    kafka.send(rec);
  }

  /** Publishes a ScoringCompleted, waits until it is queued, and tells the Loan stub the loan status. */
  UUID queued(UUID customerId, String band, String loanStatus) {
    UUID loanId = UUID.randomUUID();
    send(scoringCompleted(loanId, customerId, 640, band));
    await().atMost(Duration.ofSeconds(30)).until(() -> entryState(loanId) != null);
    LOAN.set(loanId, loanStatus);
    return loanId;
  }

  String entryState(UUID loanId) {
    return text("SELECT state FROM approval_queue_entry WHERE loan_id = ?", loanId);
  }

  private Query nativeQuery(String sql, Object... params) {
    Query q = em.createNativeQuery(sql);
    for (int i = 0; i < params.length; i++) {
      q.setParameter(i + 1, params[i]);
    }
    return q;
  }

  /** First column of the single row, or null when there is none; positional `?` parameters. */
  String text(String sql, Object... params) {
    var rows = nativeQuery(sql, params).getResultList();
    return rows.isEmpty() ? null : (String) rows.get(0);
  }

  long count(String sql, Object... params) {
    return ((Number) nativeQuery(sql, params).getSingleResult()).longValue();
  }

  void execute(String sql, Object... params) {
    tx.executeWithoutResult(s -> nativeQuery(sql, params).executeUpdate());
  }
}
