package vn.abbank.lo.notification;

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
import java.util.function.Function;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import vn.abbank.lo.common.event.EnvelopeCodec;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.test.InfraTestBase;
import vn.abbank.lo.common.test.TokenFactory;
import vn.abbank.lo.notification.consumer.LoanFailedConsumer;
import vn.abbank.lo.notification.consumer.NotificationConsumers;
import vn.abbank.lo.notification.repository.NotificationRepository;

/** SIMULATED customer notifications driven only by events, against real PostgreSQL, Kafka and Keycloak. */
@SpringBootTest(classes = NotificationApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(NotificationIT.Topics.class)
@Tag("BR-08")
@Tag("BR-09")
@Tag("BR-11")
class NotificationIT {

  private static final ObjectMapper M = new ObjectMapper();
  private static final HttpClient HTTP = HttpClient.newHttpClient();
  private static final String TRACE = "0af7651916cd43dd8448eb211c80319c";

  @TestConfiguration
  static class Topics {
    @Bean NewTopic approvalDecisions() { return new NewTopic("approval-decisions", 1, (short) 1); }
    @Bean NewTopic disbursements() { return new NewTopic("disbursements", 1, (short) 1); }
    @Bean NewTopic loanApplications() { return new NewTopic("loan-applications", 1, (short) 1); }
    @Bean NewTopic approvalDecisionsDlt() { return new NewTopic("approval-decisions.DLT", 1, (short) 1); }
    @Bean NewTopic disbursementsDlt() { return new NewTopic("disbursements.DLT", 1, (short) 1); }
    @Bean NewTopic loanApplicationsDlt() { return new NewTopic("loan-applications.DLT", 1, (short) 1); }
  }

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    InfraTestBase.registerDatabaseAndKafka(r, "public");
    InfraTestBase.registerKeycloak(r, "notification-service");
  }

  @Value("${local.server.port}") int port;
  @Autowired EntityManager em;
  @Autowired NotificationRepository notificationRepo;
  @Autowired EnvelopeCodec codec;
  @Autowired KafkaTemplate<String, String> kafka;
  @Autowired KafkaListenerEndpointRegistry registry;

  // ---- event builders (all schema-valid, enforced by codec.serialize) -----------------------------------------

  private static ObjectNode base(UUID loan, UUID customer) {
    return M.createObjectNode().put("loanId", loan.toString()).put("customerId", customer.toString());
  }

  private static EventEnvelope env(String type, UUID loan, String producer, ObjectNode p) {
    return EventEnvelope.of(type, loan, producer, TRACE, p);
  }

  private static EventEnvelope approved(UUID loan, UUID c) {
    return env("ApprovalApproved", loan, "approval-service", base(loan, c).put("amount", 100_000_000L)
        .put("decidedBy", UUID.randomUUID().toString()).put("decidedAt", Instant.now().toString()));
  }

  private static EventEnvelope rejected(UUID loan, UUID c, String code) {
    return env("ApprovalRejected", loan, "approval-service", base(loan, c)
        .put("decidedBy", UUID.randomUUID().toString()).put("decidedAt", Instant.now().toString())
        .put("rejectReasonCode", code));
  }

  private static EventEnvelope disbursed(UUID loan, UUID c) {
    return env("DisbursementSucceeded", loan, "disbursement-service", base(loan, c).put("amount", 100_000_000L)
        .put("disbursedAt", Instant.now().toString()).put("simulated", true));
  }

  private static EventEnvelope compensated(UUID loan, UUID c) {
    return env("DisbursementCompensated", loan, "disbursement-service", base(loan, c)
        .put("compensatedAt", Instant.now().toString()).put("simulated", true));
  }

  private static EventEnvelope loanFailed(UUID loan, UUID c) {
    return env("LoanFailed", loan, "loan-service", base(loan, c).put("cause", "SCORING_FAILED")
        .put("previousStatus", "SCORING").put("failedAt", Instant.now().toString()));
  }

  private static EventEnvelope loanCancelled(UUID loan, UUID c) {
    return env("LoanCancelled", loan, "loan-service", base(loan, c).put("cancelledAt", Instant.now().toString())
        .put("previousStatus", "PENDING"));
  }

  private void send(String topic, EventEnvelope e) {
    kafka.send(new ProducerRecord<>(topic, e.aggregateId().toString(), codec.serialize(e)));
  }

  // ---- helpers ---------------------------------------------------------------------------------------------

  /** JPQL count with positional parameters. */
  private long count(String jpql, Object... params) {
    var q = em.createQuery(jpql, Long.class);
    for (int i = 0; i < params.length; i++) {
      q.setParameter(i + 1, params[i]);
    }
    return q.getSingleResult();
  }

  private long notifications(UUID loan, String type) {
    return count("SELECT count(n) FROM Notification n WHERE n.loanId = ?1 AND n.type = ?2", loan, type);
  }

  /** One partition per topic: once the marker's notification exists, every earlier record was consumed. */
  private void barrier(String topic, String type, Function<UUID, EventEnvelope> marker) {
    UUID loan = UUID.randomUUID();
    send(topic, marker.apply(loan));
    await().atMost(Duration.ofSeconds(30)).until(() -> notifications(loan, type) == 1);
  }

  private static String sub(String token) throws Exception {
    return M.readTree(Base64.getUrlDecoder().decode(token.split("\\.")[1])).get("sub").asText();
  }

  private record Resp(int status, JsonNode body) {}

  private Resp call(String method, String path, String token) throws Exception {
    HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
        .method(method, HttpRequest.BodyPublishers.noBody());
    if (token != null) {
      b.header("Authorization", "Bearer " + token);
    }
    HttpResponse<String> r = HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString());
    return new Resp(r.statusCode(), r.body().isBlank() ? null : M.readTree(r.body()));
  }

  private static String verifier() {
    return TokenFactory.service("e2e-verifier", "test-e2e-verifier-secret");
  }

  // ---- tests -----------------------------------------------------------------------------------------------

  @Test
  void eachConsumedEventTypeGivesOneNotificationUnderRedelivery() throws Exception {
    UUID customer = UUID.randomUUID();
    UUID a = UUID.randomUUID(), r = UUID.randomUUID(), d = UUID.randomUUID(), c = UUID.randomUUID(), f = UUID.randomUUID();
    EventEnvelope ea = approved(a, customer), er = rejected(r, customer, "POLICY"), ed = disbursed(d, customer),
        ec = compensated(c, customer), ef = loanFailed(f, customer);
    for (int i = 0; i < 3; i++) { // same eventId three times
      send("approval-decisions", ea);
      send("approval-decisions", er);
      send("disbursements", ed);
      send("disbursements", ec);
      send("loan-applications", ef);
    }
    // same result again under a NEW eventId: the (loan_id, type) constraint is the last line of BR-11
    send("approval-decisions", approved(a, customer));
    send("disbursements", disbursed(d, customer));
    send("loan-applications", loanFailed(f, customer));
    barrier("approval-decisions", "APPROVED", l -> approved(l, UUID.randomUUID()));
    barrier("disbursements", "DISBURSED", l -> disbursed(l, UUID.randomUUID()));
    barrier("loan-applications", "LOAN_FAILED", l -> loanFailed(l, UUID.randomUUID()));

    assertThat(notifications(a, "APPROVED")).isEqualTo(1);
    assertThat(notifications(r, "REJECTED")).isEqualTo(1);
    assertThat(notifications(d, "DISBURSED")).isEqualTo(1);
    assertThat(notifications(c, "DISBURSEMENT_COMPENSATED")).isEqualTo(1);
    assertThat(notifications(f, "LOAN_FAILED")).isEqualTo(1);
    for (UUID loan : List.of(a, r, d, c, f)) {
      assertThat(count("SELECT count(n) FROM Notification n WHERE n.loanId = ?1", loan)).isEqualTo(1);
      Resp internal = call("GET", "/internal/notifications?loanId=" + loan, verifier());
      assertThat(internal.status()).isEqualTo(200);
      assertThat(internal.body()).hasSize(1);
      assertThat(internal.body().get(0).get("simulated").asBoolean()).isTrue();
      assertThat(internal.body().get(0).get("content").asText()).contains("SIMULATED");
    }
  }

  @Test
  void otherEventTypesOnTheTopicsAreIgnored() {
    UUID loan = UUID.randomUUID();
    UUID customer = UUID.randomUUID();
    send("loan-applications", loanCancelled(loan, customer)); // Notification only wants LoanFailed there
    ObjectNode q = base(loan, customer).put("queuedAt", Instant.now().toString());
    send("approval-decisions", env("ApprovalQueued", loan, "approval-service", q));
    send("disbursements", env("DisbursementFailed", loan, "disbursement-service", base(loan, customer)
        .put("amount", 1).put("reason", "x").put("failedAt", Instant.now().toString()).put("simulated", true)));
    barrier("approval-decisions", "APPROVED", l -> approved(l, UUID.randomUUID()));
    barrier("disbursements", "DISBURSED", l -> disbursed(l, UUID.randomUUID()));
    barrier("loan-applications", "LOAN_FAILED", l -> loanFailed(l, UUID.randomUUID()));
    assertThat(count("SELECT count(n) FROM Notification n WHERE n.loanId = ?1", loan)).isZero();
  }

  @Test
  void rejectNotificationUsesTheReasonLabelOnly() throws Exception {
    UUID loan = UUID.randomUUID();
    send("approval-decisions", rejected(loan, UUID.randomUUID(), "INSUFFICIENT_INCOME"));
    await().atMost(Duration.ofSeconds(30)).until(() -> notifications(loan, "REJECTED") == 1);
    String content = notificationRepo.findByLoanIdOrderByCreatedAtAscIdAsc(loan).get(0).getContent();
    assertThat(content).contains("thu nhập chưa đáp ứng yêu cầu").contains("SIMULATED");
    assertThat(content.toLowerCase()).doesNotContain("score").doesNotContain("điểm").doesNotContain("ghi chú");
    // the content only ever carries the loan id and the label: no number other than the loan id appears
    assertThat(content.replace(loan.toString(), "")).doesNotContainPattern("\\d");
    // an unknown/forged code can never smuggle free text in: the schema rejects it before it gets here
    Resp internal = call("GET", "/internal/notifications?loanId=" + loan, verifier());
    assertThat(internal.body().get(0).get("content").asText()).isEqualTo(content);
  }

  @Test
  void customersSeeOnlyTheirOwnNotificationsAndMarkOnlyTheirOwnRead() throws Exception {
    String token = TokenFactory.user("customer1", "Customer-pass-1");
    UUID me = UUID.fromString(sub(token));
    UUID other = UUID.randomUUID();
    UUID mine1 = UUID.randomUUID(), mine2 = UUID.randomUUID(), theirs = UUID.randomUUID();
    send("approval-decisions", approved(mine1, me));
    send("approval-decisions", rejected(mine2, me, "POLICY"));
    send("approval-decisions", approved(theirs, other));
    await().atMost(Duration.ofSeconds(30)).until(() -> notifications(theirs, "APPROVED") == 1
        && notifications(mine1, "APPROVED") == 1 && notifications(mine2, "REJECTED") == 1);

    Resp list = call("GET", "/api/v1/notifications", token);
    assertThat(list.status()).isEqualTo(200);
    List<String> loans = list.body().get("items").findValuesAsText("loanId");
    assertThat(loans).contains(mine1.toString(), mine2.toString()).doesNotContain(theirs.toString());
    assertThat(list.body().get("unreadCount").asLong())
        .isEqualTo(notificationRepo.countByCustomerIdAndReadAtIsNull(me));
    assertThat(list.body().get("items").findValuesAsText("customerId")).isEmpty(); // not echoed

    UUID theirId = notificationRepo.findByLoanIdOrderByCreatedAtAscIdAsc(theirs).get(0).getId();
    Resp denied = call("POST", "/api/v1/notifications/" + theirId + "/read", token);
    assertThat(denied.status()).isEqualTo(404);
    assertThat(denied.body().get("code").asText()).isEqualTo("NOT_FOUND");
    assertThat(count("SELECT count(n) FROM Notification n WHERE n.id = ?1 AND n.readAt IS NOT NULL", theirId)).isZero();

    UUID myId = notificationRepo.findByLoanIdOrderByCreatedAtAscIdAsc(mine1).get(0).getId();
    long before = list.body().get("unreadCount").asLong();
    Resp read = call("POST", "/api/v1/notifications/" + myId + "/read", token);
    assertThat(read.status()).isEqualTo(200);
    assertThat(read.body().get("readAt").isNull()).isFalse();
    String firstReadAt = read.body().get("readAt").asText();
    assertThat(call("POST", "/api/v1/notifications/" + myId + "/read", token).body().get("readAt").asText())
        .isEqualTo(firstReadAt);
    assertThat(call("GET", "/api/v1/notifications", token).body().get("unreadCount").asLong()).isEqualTo(before - 1);

    assertThat(call("GET", "/api/v1/notifications", null).status()).isEqualTo(401);
    assertThat(call("GET", "/internal/notifications?loanId=" + mine1, token).status()).isIn(401, 403);
    assertThat(call("GET", "/internal/notifications?loanId=" + mine1, null).status()).isEqualTo(401);
  }

  @Test
  void decisionsMadeWhileNotificationIsStoppedAreDeliveredOnceItIsBack() {
    UUID customer = UUID.randomUUID();
    UUID before = UUID.randomUUID();
    send("approval-decisions", approved(before, customer));
    await().atMost(Duration.ofSeconds(30)).until(() -> notifications(before, "APPROVED") == 1);

    MessageListenerContainer decisions = registry.getListenerContainer(NotificationConsumers.DECISIONS_LISTENER);
    MessageListenerContainer others = registry.getListenerContainer(NotificationConsumers.DISBURSEMENTS_LISTENER);
    decisions.stop();
    try {
      assertThat(decisions.isRunning()).isFalse();
      UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID();
      EventEnvelope replayed = approved(before, customer); // a redelivery of an already-handled result
      send("approval-decisions", approved(a, customer));
      send("approval-decisions", rejected(b, customer, "HIGH_DEBT_RATIO"));
      send("approval-decisions", replayed);
      send("approval-decisions", approved(c, customer));
      // the other listeners keep working while this one is down
      barrier("disbursements", "DISBURSED", l -> disbursed(l, UUID.randomUUID()));
      assertThat(others.isRunning()).isTrue();
      await().during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(5)).until(
          () -> notifications(a, "APPROVED") + notifications(b, "REJECTED") + notifications(c, "APPROVED") == 0);

      decisions.start();
      await().atMost(Duration.ofSeconds(60)).until(() -> notifications(a, "APPROVED") == 1
          && notifications(b, "REJECTED") == 1 && notifications(c, "APPROVED") == 1);
      assertThat(notifications(before, "APPROVED")).as("handled before the stop, not sent twice").isEqualTo(1);
    } finally {
      if (!decisions.isRunning()) {
        decisions.start();
      }
    }
  }

  @Test
  void loanFailedListenerIsADistinctContainerOnTheSameGroup() {
    MessageListenerContainer c = registry.getListenerContainer(LoanFailedConsumer.LISTENER_ID);
    assertThat(c).isNotNull();
    assertThat(c.getGroupId()).isEqualTo(NotificationConsumers.CONSUMER);
  }
}
