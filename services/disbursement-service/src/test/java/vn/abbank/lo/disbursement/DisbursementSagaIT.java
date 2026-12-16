package vn.abbank.lo.disbursement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.persistence.EntityManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import vn.abbank.lo.common.event.EnvelopeCodec;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.kafka.AtomicDeadLetterRecoverer;
import vn.abbank.lo.common.test.InfraTestBase;
import vn.abbank.lo.common.test.TokenFactory;
import vn.abbank.lo.disbursement.model.Disbursement;
import vn.abbank.lo.disbursement.repository.DisbursementCompensationRepository;
import vn.abbank.lo.disbursement.repository.DisbursementRepository;
import vn.abbank.lo.disbursement.service.CompensationService;

/**
 * SIMULATED disbursement saga against real PostgreSQL, Kafka and Keycloak. Profile {@code sim} turns on the forced
 * failure for {@code amount % 1000 == 666}.
 */
@SpringBootTest(classes = DisbursementApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("sim")
@Import(DisbursementSagaIT.Topics.class)
@Tag("BR-15")
@Tag("BR-16")
@Tag("BR-11")
@Tag("T-02")
class DisbursementSagaIT {

  private static final ObjectMapper M = new ObjectMapper();
  private static final HttpClient HTTP = HttpClient.newHttpClient();
  private static final String TRACE = "0af7651916cd43dd8448eb211c80319c";

  @TestConfiguration
  static class Topics {
    @Bean NewTopic approvalDecisions() { return new NewTopic("approval-decisions", 1, (short) 1); }
    @Bean NewTopic approvalDecisionsDlt() { return new NewTopic("approval-decisions.DLT", 1, (short) 1); }
    @Bean NewTopic disbursements() { return new NewTopic("disbursements", 1, (short) 1); }
    @Bean NewTopic disbursementsDlt() { return new NewTopic("disbursements.DLT", 1, (short) 1); }
  }

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    InfraTestBase.registerDatabaseAndKafka(r, "public");
    InfraTestBase.registerKeycloak(r, "disbursement-service");
  }

  @Value("${local.server.port}") int port;
  @Autowired EntityManager em;
  @Autowired DisbursementRepository disbursementRepo;
  @Autowired DisbursementCompensationRepository compensationRepo;
  @Autowired EnvelopeCodec codec;
  @Autowired KafkaTemplate<String, String> kafka;
  @Autowired CompensationService compensation;
  @Autowired AtomicDeadLetterRecoverer recoverer;

  // ---- helpers ---------------------------------------------------------------------------------------------

  private EventEnvelope approved(UUID loanId, UUID customerId, long amount) {
    ObjectNode p = M.createObjectNode();
    p.put("loanId", loanId.toString()).put("customerId", customerId.toString()).put("amount", amount)
        .put("decidedBy", UUID.randomUUID().toString()).put("decidedAt", Instant.now().toString());
    return EventEnvelope.of("ApprovalApproved", loanId, "approval-service", TRACE, p);
  }

  private EventEnvelope rejected(UUID loanId, UUID customerId) {
    ObjectNode p = M.createObjectNode();
    p.put("loanId", loanId.toString()).put("customerId", customerId.toString())
        .put("decidedBy", UUID.randomUUID().toString()).put("decidedAt", Instant.now().toString())
        .put("rejectReasonCode", "POLICY");
    return EventEnvelope.of("ApprovalRejected", loanId, "approval-service", TRACE, p);
  }

  private void send(EventEnvelope e) {
    kafka.send(new ProducerRecord<>("approval-decisions", e.aggregateId().toString(), codec.serialize(e)));
  }

  private boolean inboxHas(EventEnvelope e) {
    return count("SELECT count(i) FROM InboxEvent i WHERE i.eventId = ?1", e.eventId().toString()) == 1;
  }

  /** One partition: once the marker's inbox row exists, every earlier record was consumed. */
  private void barrier() {
    EventEnvelope marker = approved(UUID.randomUUID(), UUID.randomUUID(), 100_000_000L);
    send(marker);
    await().atMost(Duration.ofSeconds(30)).until(() -> inboxHas(marker));
  }

  /** JPQL count with positional parameters. */
  private long count(String jpql, Object... params) {
    var q = em.createQuery(jpql, Long.class);
    for (int i = 0; i < params.length; i++) {
      q.setParameter(i + 1, params[i]);
    }
    return q.getSingleResult();
  }

  private String status(UUID loanId) {
    return disbursementRepo.findByLoanId(loanId).map(Disbursement::getStatus).orElse(null);
  }

  private long events(UUID loanId, String type) {
    return count("SELECT count(o) FROM OutboxEvent o WHERE o.messageKey = ?1 AND o.eventType = ?2", loanId.toString(), type);
  }

  private long disbursements(UUID loanId) {
    return disbursementRepo.findByLoanId(loanId).isPresent() ? 1 : 0;
  }

  private long compensations(UUID loanId) {
    return compensationRepo.existsById(loanId) ? 1 : 0;
  }

  private void assertSchemaValid(UUID loanId) {
    List<String> payloads = em.createQuery(
        "SELECT o.payload FROM OutboxEvent o WHERE o.messageKey = ?1 AND o.topic = 'disbursements'", String.class)
        .setParameter(1, loanId.toString()).getResultList();
    assertThat(payloads).isNotEmpty();
    payloads.forEach(codec::parse); // throws on any schema violation
  }

  private static String sub(String token) throws Exception {
    return M.readTree(Base64.getUrlDecoder().decode(token.split("\\.")[1])).get("sub").asText();
  }

  private record Resp(int status, JsonNode body) {}

  private Resp get(String path, String token) throws Exception {
    HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
    if (token != null) {
      b.header("Authorization", "Bearer " + token);
    }
    HttpResponse<String> r = HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString());
    return new Resp(r.statusCode(), r.body().isBlank() ? null : M.readTree(r.body()));
  }

  // ---- tests -----------------------------------------------------------------------------------------------

  @Test
  void approvedLoanIsDisbursedOnceAndTheCustomerSeesIt() throws Exception {
    String customerToken = TokenFactory.user("customer1", "Customer-pass-1");
    UUID customer = UUID.fromString(sub(customerToken));
    UUID loanId = UUID.randomUUID();
    EventEnvelope e = approved(loanId, customer, 100_000_000L);
    send(e);
    await().atMost(Duration.ofSeconds(30)).until(() -> "SUCCEEDED".equals(status(loanId)));

    assertThat(events(loanId, "DisbursementSucceeded")).isEqualTo(1);
    assertThat(events(loanId, "DisbursementFailed")).isZero();
    assertThat(events(loanId, "DisbursementCompensated")).isZero();
    assertThat(compensations(loanId)).isZero();
    assertSchemaValid(loanId);

    Resp mine = get("/api/v1/disbursements?loanId=" + loanId, customerToken);
    assertThat(mine.status()).isEqualTo(200);
    assertThat(mine.body().get("status").asText()).isEqualTo("SUCCEEDED");
    assertThat(mine.body().get("simulated").asBoolean()).isTrue();
    assertThat(mine.body().get("label").asText()).contains("SIMULATED");

    Resp internal = get("/internal/disbursements/" + loanId, TokenFactory.service("e2e-verifier", "test-e2e-verifier-secret"));
    assertThat(internal.status()).isEqualTo(200);
    assertThat(internal.body().get("amount").asLong()).isEqualTo(100_000_000L);
    assertThat(get("/internal/disbursements/" + loanId, customerToken).status()).isIn(401, 403);
    assertThat(get("/internal/disbursements/" + loanId, null).status()).isEqualTo(401);
    assertThat(get("/internal/disbursements/" + UUID.randomUUID(),
        TokenFactory.service("e2e-verifier", "test-e2e-verifier-secret")).status()).isEqualTo(404);
  }

  @Test
  void anotherCustomersLoanIsNotFoundAndNoTokenIsRejected() throws Exception {
    String customerToken = TokenFactory.user("customer1", "Customer-pass-1");
    UUID loanId = UUID.randomUUID();
    send(approved(loanId, UUID.randomUUID(), 100_000_000L)); // belongs to somebody else
    await().atMost(Duration.ofSeconds(30)).until(() -> "SUCCEEDED".equals(status(loanId)));
    Resp r = get("/api/v1/disbursements?loanId=" + loanId, customerToken);
    assertThat(r.status()).isEqualTo(404);
    assertThat(r.body().get("code").asText()).isEqualTo("NOT_FOUND");
    assertThat(get("/api/v1/disbursements?loanId=" + loanId, null).status()).isEqualTo(401);
  }

  @Test
  void forcedFailureEndsCompensatedInOneStepWithBothEventsAndNothingElse() throws Exception {
    UUID customer = UUID.randomUUID();
    UUID loanId = UUID.randomUUID();
    send(approved(loanId, customer, 100_000_666L));
    await().atMost(Duration.ofSeconds(30)).until(() -> "COMPENSATED".equals(status(loanId)));

    assertThat(compensations(loanId)).isEqualTo(1);
    assertThat(events(loanId, "DisbursementFailed")).isEqualTo(1);
    assertThat(events(loanId, "DisbursementCompensated")).isEqualTo(1);
    assertThat(events(loanId, "DisbursementSucceeded")).isZero();
    // The disbursement service has no way to touch the loan: its only output is on the disbursements topic.
    assertThat(count("SELECT count(o) FROM OutboxEvent o WHERE o.messageKey = ?1 AND o.topic <> 'disbursements'",
        loanId.toString())).isZero();
    assertThat(disbursementRepo.findByLoanId(loanId).orElseThrow().getFailureReason()).contains("SIMULATED");
    assertSchemaValid(loanId);
  }

  @Test
  void compensationIsIdempotent() {
    UUID loanId = UUID.randomUUID();
    UUID customer = UUID.randomUUID();
    assertThat(compensation.compensate(loanId, customer, 50_000_000L, "first", TRACE)).isTrue();
    assertThat(compensation.compensate(loanId, customer, 50_000_000L, "second", TRACE)).isFalse();
    assertThat(compensation.compensate(loanId, customer, 50_000_000L, "third", TRACE)).isFalse();
    assertThat(compensations(loanId)).isEqualTo(1);
    assertThat(disbursements(loanId)).isEqualTo(1);
    assertThat(status(loanId)).isEqualTo("COMPENSATED");
    assertThat(events(loanId, "DisbursementFailed")).isEqualTo(1);
    assertThat(events(loanId, "DisbursementCompensated")).isEqualTo(1);
  }

  @Test
  void compensationNeverUndoesASuccessfulDisbursement() {
    UUID loanId = UUID.randomUUID();
    EventEnvelope e = approved(loanId, UUID.randomUUID(), 100_000_000L);
    send(e);
    await().atMost(Duration.ofSeconds(30)).until(() -> "SUCCEEDED".equals(status(loanId)));
    assertThat(compensation.compensate(loanId, UUID.randomUUID(), 100_000_000L, "late", TRACE)).isFalse();
    assertThat(status(loanId)).isEqualTo("SUCCEEDED");
    assertThat(compensations(loanId)).isZero();
  }

  @Test
  void redeliveredApprovalApprovedGivesOneDisbursementAndOneEvent() {
    UUID loanId = UUID.randomUUID();
    UUID customer = UUID.randomUUID();
    EventEnvelope original = approved(loanId, customer, 100_000_000L);
    send(original);
    send(original); // same eventId: redelivery
    send(approved(loanId, customer, 100_000_000L)); // new eventId, same loan: unique loan_id is the last line
    barrier();
    assertThat(disbursements(loanId)).isEqualTo(1);
    assertThat(events(loanId, "DisbursementSucceeded")).isEqualTo(1);
    assertThat(count("SELECT count(i) FROM InboxEvent i WHERE i.eventId = ?1", original.eventId().toString())).isEqualTo(1);
  }

  @Test
  void redeliveredForcedFailureStillCompensatesOnce() {
    UUID loanId = UUID.randomUUID();
    EventEnvelope e = approved(loanId, UUID.randomUUID(), 200_000_666L);
    send(e);
    send(e);
    barrier();
    assertThat(status(loanId)).isEqualTo("COMPENSATED");
    assertThat(compensations(loanId)).isEqualTo(1);
    assertThat(events(loanId, "DisbursementCompensated")).isEqualTo(1);
    assertThat(events(loanId, "DisbursementFailed")).isEqualTo(1);
  }

  @Test
  void rejectedAndQueuedDecisionsDoNotDisburse() {
    UUID rejectedLoan = UUID.randomUUID();
    send(rejected(rejectedLoan, UUID.randomUUID()));
    ObjectNode q = M.createObjectNode();
    UUID queuedLoan = UUID.randomUUID();
    q.put("loanId", queuedLoan.toString()).put("customerId", UUID.randomUUID().toString())
        .put("queuedAt", Instant.now().toString());
    send(EventEnvelope.of("ApprovalQueued", queuedLoan, "approval-service", TRACE, q));
    barrier();
    assertThat(disbursements(rejectedLoan)).isZero();
    assertThat(disbursements(queuedLoan)).isZero();
    assertThat(events(rejectedLoan, "DisbursementSucceeded")).isZero();
  }

  @Test
  void exhaustedRetriesFailThenCompensateInOneTransaction() {
    UUID loanId = UUID.randomUUID();
    EventEnvelope e = approved(loanId, UUID.randomUUID(), 100_000_000L);
    ConsumerRecord<String, String> record =
        new ConsumerRecord<>("approval-decisions", 0, 42L, loanId.toString(), codec.serialize(e));
    recoverer.accept(record, new IllegalStateException("boom"));

    assertThat(status(loanId)).isEqualTo("COMPENSATED");
    assertThat(compensations(loanId)).isEqualTo(1);
    assertThat(events(loanId, "DisbursementFailed")).isEqualTo(1);
    assertThat(events(loanId, "DisbursementCompensated")).isEqualTo(1);
    assertThat(count("SELECT count(o) FROM OutboxEvent o WHERE o.topic = 'approval-decisions.DLT' AND o.messageKey = ?1",
        loanId.toString())).isEqualTo(1);
    assertThat(em.createQuery("SELECT i.outcome FROM InboxEvent i WHERE i.eventId = ?1 AND i.consumer = 'disbursement-service'",
        String.class).setParameter(1, e.eventId().toString()).getSingleResult()).isEqualTo("DEAD_LETTERED");
    assertSchemaValid(loanId);

    recoverer.accept(record, new IllegalStateException("boom")); // second recovery: nothing more
    assertThat(compensations(loanId)).isEqualTo(1);
    assertThat(events(loanId, "DisbursementCompensated")).isEqualTo(1);
  }

  @Test
  void deadLetteredEventOfAnotherTypeOrTopicIsNotCompensated() {
    UUID loanId = UUID.randomUUID();
    EventEnvelope e = rejected(loanId, UUID.randomUUID());
    recoverer.accept(new ConsumerRecord<>("approval-decisions", 0, 43L, loanId.toString(), codec.serialize(e)),
        new IllegalStateException("boom"));
    assertThat(disbursements(loanId)).isZero();
  }
}
