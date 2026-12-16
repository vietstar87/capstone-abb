package vn.abbank.lo.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.UUID;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import vn.abbank.lo.admin.repository.LoanOverviewRepository;
import vn.abbank.lo.common.event.EnvelopeCodec;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.test.InfraTestBase;
import vn.abbank.lo.common.test.TokenFactory;

/**
 * One Spring context for every Admin IT: real PostgreSQL, Kafka and Keycloak. No other service runs: the read model
 * only needs the Admin's own database and the broker.
 */
@SpringBootTest(classes = AdminApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(AdminITSupport.Topics.class)
abstract class AdminITSupport {

  static final ObjectMapper M = new ObjectMapper();
  private static final HttpClient HTTP = HttpClient.newHttpClient();
  static final String TRACE = "0af7651916cd43dd8448eb211c80319c";

  @TestConfiguration
  static class Topics {
    @Bean NewTopic loanApplications() { return new NewTopic("loan-applications", 1, (short) 1); }
    @Bean NewTopic scoringResults() { return new NewTopic("scoring-results", 1, (short) 1); }
    @Bean NewTopic approvalDecisions() { return new NewTopic("approval-decisions", 1, (short) 1); }
    @Bean NewTopic disbursements() { return new NewTopic("disbursements", 1, (short) 1); }
    @Bean NewTopic loanApplicationsDlt() { return new NewTopic("loan-applications.DLT", 1, (short) 1); }
    @Bean NewTopic scoringResultsDlt() { return new NewTopic("scoring-results.DLT", 1, (short) 1); }
    @Bean NewTopic approvalDecisionsDlt() { return new NewTopic("approval-decisions.DLT", 1, (short) 1); }
    @Bean NewTopic disbursementsDlt() { return new NewTopic("disbursements.DLT", 1, (short) 1); }
  }

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    InfraTestBase.registerDatabaseAndKafka(r, "public");
    InfraTestBase.registerKeycloak(r, "admin-service");
    r.add("lo.keycloak.base-url", InfraTestBase::authServerUrl);
    r.add("lo.service-auth.token-uri", () -> InfraTestBase.issuer() + "/protocol/openid-connect/token");
    r.add("lo.service-auth.client-secret", () -> "test-admin-service-secret");
  }

  @Value("${local.server.port}") int port;
  @Autowired LoanOverviewRepository loanOverviews;
  @PersistenceContext EntityManager em;
  @Autowired EnvelopeCodec codec;
  @Autowired KafkaTemplate<String, String> kafka;

  record Resp(int status, JsonNode body) {
    String code() {
      return body.path("code").asText();
    }
  }

  // ---- HTTP -----------------------------------------------------------------------------------------------

  Resp get(String path, String token) {
    return send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)), token);
  }

  Resp post(String path, String token, String json) {
    return send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
        .header("Content-Type", "application/json")
        .POST(json == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json)), token);
  }

  Resp delete(String path, String token) {
    return send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).DELETE(), token);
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

  static String admin1() {
    return TokenFactory.user("admin1", "Admin-pass-1");
  }

  // ---- events ---------------------------------------------------------------------------------------------

  EventEnvelope loanSubmitted(UUID loan, UUID customer, long amount) {
    ObjectNode p = payload(loan, customer);
    p.put("amount", amount).put("termMonths", 24).put("purpose", "Mua xe oto").put("declaredMonthlyIncome", 25_000_000L)
        .put("currency", "VND").put("submittedAt", Instant.now().toString());
    return EventEnvelope.of("LoanSubmitted", loan, "loan-service", TRACE, p);
  }

  EventEnvelope scoringCompleted(UUID loan, UUID customer, int score, String band) {
    ObjectNode p = payload(loan, customer);
    p.put("score", score).put("band", band).put("rulesetVersion", 1).put("assessedAt", Instant.now().toString())
        .put("amount", 120_000_000L).put("termMonths", 24).put("purpose", "Mua xe oto")
        .put("declaredMonthlyIncome", 25_000_000L);
    return EventEnvelope.of("ScoringCompleted", loan, "scoring-service", TRACE, p);
  }

  EventEnvelope scoringFailed(UUID loan) {
    ObjectNode p = M.createObjectNode().put("loanId", loan.toString());
    p.put("reason", "IllegalStateException").put("attempts", 5).put("failedAt", Instant.now().toString());
    return EventEnvelope.of("ScoringFailed", loan, "scoring-service", TRACE, p);
  }

  EventEnvelope approvalApproved(UUID loan, UUID customer, UUID officer) {
    ObjectNode p = payload(loan, customer);
    p.put("amount", 120_000_000L).put("decidedBy", officer.toString()).put("decidedAt", Instant.now().toString());
    return EventEnvelope.of("ApprovalApproved", loan, "approval-service", TRACE, p);
  }

  EventEnvelope loanCancelled(UUID loan, UUID customer) {
    ObjectNode p = payload(loan, customer);
    p.put("cancelledAt", Instant.now().toString()).put("previousStatus", "PENDING");
    return EventEnvelope.of("LoanCancelled", loan, "loan-service", TRACE, p);
  }

  EventEnvelope loanFailed(UUID loan, UUID customer) {
    ObjectNode p = payload(loan, customer);
    p.put("cause", "SCORING_FAILED").put("previousStatus", "SCORING").put("failedAt", Instant.now().toString());
    return EventEnvelope.of("LoanFailed", loan, "loan-service", TRACE, p);
  }

  private static ObjectNode payload(UUID loan, UUID customer) {
    return M.createObjectNode().put("loanId", loan.toString()).put("customerId", customer.toString());
  }

  void publish(String topic, EventEnvelope e, String... headerKeyValue) {
    publishRaw(topic, e.aggregateId().toString(), codec.serialize(e), headerKeyValue);
  }

  void publishRaw(String topic, String key, String value, String... headerKeyValue) {
    ProducerRecord<String, String> rec = new ProducerRecord<>(topic, key, value);
    for (int i = 0; i < headerKeyValue.length; i += 2) {
      rec.headers().add(headerKeyValue[i], headerKeyValue[i + 1].getBytes());
    }
    try {
      kafka.send(rec).get();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  String statusOf(UUID loan) {
    return loanOverviews.findStatus(loan).orElse(null);
  }

  /** Single JPQL value (aggregate or id) read outside any test transaction; {@code params} are name/value pairs. */
  <T> T scalar(Class<T> type, String jpql, Object... params) {
    var q = em.createQuery(jpql, type);
    for (int i = 0; i < params.length; i += 2) {
      q.setParameter((String) params[i], params[i + 1]);
    }
    return q.getSingleResult();
  }
}
