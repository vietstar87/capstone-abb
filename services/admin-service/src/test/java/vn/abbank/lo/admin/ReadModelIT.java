package vn.abbank.lo.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.test.InfraTestBase;

/**
 * The read model is built from Kafka alone: no Loan, Approval or any other service runs in this test, yet the loans
 * list answers (it can never depend on a live call, exam 7.7). Also covers DLT ingestion and replay (BR-12, BR-14).
 */
@Tag("BR-12")
@Tag("BR-14")
class ReadModelIT extends AdminITSupport {

  private static final Duration WAIT = Duration.ofSeconds(30);

  private JsonNode loan(String token, UUID loan) {
    JsonNode rows = get("/api/v1/admin/loans", token).body();
    for (JsonNode n : rows) {
      if (loan.toString().equals(n.path("loanId").asText())) {
        return n;
      }
    }
    return null;
  }

  private void awaitStatus(UUID loan, String status) {
    await().atMost(WAIT).until(() -> status.equals(statusOf(loan)));
  }

  private long failedEventIdFor(String topic, UUID loan) {
    await().atMost(WAIT).until(() -> failedEventRow(topic, loan) != null);
    return failedEventRow(topic, loan);
  }

  private Long failedEventRow(String topic, UUID loan) {
    return jdbc.sql("SELECT max(id) FROM failed_event WHERE topic = :t AND loan_id = :l")
        .param("t", topic).param("l", loan).query(Long.class).optional().orElse(null);
  }

  private long outboxRows(String topic, UUID loan) {
    return jdbc.sql("SELECT count(*) FROM outbox_event WHERE topic = :t AND message_key = :k")
        .param("t", topic).param("k", loan.toString()).query(Long.class).single();
  }

  @Test
  void loansAreAnsweredFromTheOwnReadModelWhileEverySourceServiceIsDown() {
    UUID loan = UUID.randomUUID();
    UUID customer = UUID.randomUUID();
    UUID officer = UUID.randomUUID();
    publish("loan-applications", loanSubmitted(loan, customer, 120_000_000L));
    awaitStatus(loan, "PENDING");
    publish("scoring-results", scoringCompleted(loan, customer, 640, "MANUAL_REVIEW"));
    awaitStatus(loan, "WAITING_APPROVAL");
    publish("approval-decisions", approvalApproved(loan, customer, officer));
    awaitStatus(loan, "APPROVED");
    // a late/duplicate-looking LoanSubmitted (new eventId) must not drag the status back
    publish("loan-applications", loanSubmitted(loan, customer, 120_000_000L));
    UUID sentinel = UUID.randomUUID();
    publish("loan-applications", loanSubmitted(sentinel, customer, 50_000_000L));
    awaitStatus(sentinel, "PENDING");

    JsonNode row = loan(admin1(), loan);
    assertThat(row).isNotNull();
    assertThat(row.path("status").asText()).isEqualTo("APPROVED");
    assertThat(row.path("score").asInt()).isEqualTo(640);
    assertThat(row.path("band").asText()).isEqualTo("MANUAL_REVIEW");
    assertThat(row.path("decidedBy").asText()).isEqualTo(officer.toString());
    assertThat(row.path("customerId").asText()).isEqualTo(customer.toString());
    assertThat(row.path("amount").asLong()).isEqualTo(120_000_000L);
    assertThat(row.path("termMonths").asInt()).isEqualTo(24);
    assertThat(row.path("failureClaim").isNull()).isTrue();

    Resp filtered = get("/api/v1/admin/loans?status=APPROVED", admin1());
    assertThat(filtered.status()).isEqualTo(200);
    filtered.body().forEach(n -> assertThat(n.path("status").asText()).isEqualTo("APPROVED"));
    assertThat(get("/api/v1/admin/loans?status=BOGUS", admin1()).status()).isEqualTo(400);
  }

  @Test
  void aScoringFailedClaimNeverChangesStatusAndCancelledStaysCancelled() {
    UUID loan = UUID.randomUUID();
    UUID customer = UUID.randomUUID();
    // the claim reaches the Admin before anything else about the loan: it is only a claim
    publish("scoring-results", scoringFailed(loan));
    await().atMost(WAIT).until(() -> statusOf(loan) != null);
    assertThat(statusOf(loan)).isEqualTo("PENDING");
    publish("loan-applications", loanSubmitted(loan, customer, 80_000_000L));
    publish("loan-applications", loanCancelled(loan, customer));
    awaitStatus(loan, "CANCELLED");
    // later arrivals of any kind do not move a terminal state
    publish("loan-applications", loanFailed(loan, customer));
    publish("scoring-results", scoringCompleted(loan, customer, 700, "ELIGIBLE"));
    UUID sentinel = UUID.randomUUID();
    publish("scoring-results", scoringCompleted(sentinel, customer, 500, "NOT_ELIGIBLE"));
    awaitStatus(sentinel, "WAITING_APPROVAL");
    await().atMost(WAIT).until(() -> loan(admin1(), loan).path("score").asInt() == 700);

    JsonNode row = loan(admin1(), loan);
    assertThat(row.path("status").asText()).isEqualTo("CANCELLED");
    assertThat(row.path("failureClaim").asText()).isEqualTo("SCORING_FAILED");
  }

  @Test
  void approvalEnqueueFailedIsAlsoOnlyAClaim() {
    UUID loan = UUID.randomUUID();
    UUID customer = UUID.randomUUID();
    publish("loan-applications", loanSubmitted(loan, customer, 80_000_000L));
    publish("scoring-results", scoringCompleted(loan, customer, 700, "ELIGIBLE"));
    awaitStatus(loan, "WAITING_APPROVAL");
    var p = M.createObjectNode().put("loanId", loan.toString()).put("reason", "X").put("attempts", 5)
        .put("failedAt", java.time.Instant.now().toString());
    publish("approval-decisions", EventEnvelope.of("ApprovalEnqueueFailed", loan, "approval-service", TRACE, p));
    await().atMost(WAIT).until(() -> "APPROVAL_ENQUEUE_FAILED".equals(loan(admin1(), loan).path("failureClaim").asText()));
    assertThat(statusOf(loan)).isEqualTo("WAITING_APPROVAL");
    publish("loan-applications", loanFailed(loan, customer));
    awaitStatus(loan, "FAILED");
  }

  @Test
  void replayOfALoanAdvancingEventOnAFailedLoanIsRefusedAndNeverResurrectsIt() {
    UUID loan = UUID.randomUUID();
    UUID customer = UUID.randomUUID();
    publish("loan-applications", loanSubmitted(loan, customer, 90_000_000L));
    publish("loan-applications", loanFailed(loan, customer));
    awaitStatus(loan, "FAILED");

    // a ScoringCompleted that Loan once failed to apply sits in the DLT
    publish("scoring-results.DLT", scoringCompleted(loan, customer, 710, "ELIGIBLE"),
        "x-consumer-group", "loan-service", "x-exception", "IllegalStateException: boom");
    long id = failedEventIdFor("scoring-results.DLT", loan);

    String token = admin1();
    Resp refused = post("/api/v1/admin/failed-events/" + id + "/replay", token, null);
    assertThat(refused.status()).isEqualTo(409);
    assertThat(refused.code()).isEqualTo("REPLAY_NOT_ALLOWED");
    assertThat(outboxRows("scoring-results", loan)).isZero();
    assertThat(statusOf(loan)).isEqualTo("FAILED");

    JsonNode newest = get("/api/v1/admin/replay-log", token).body().get(0);
    assertThat(newest.path("failedEventId").asLong()).isEqualTo(id);
    assertThat(newest.path("result").asText()).isEqualTo("REFUSED");
    assertThat(newest.path("loanId").asText()).isEqualTo(loan.toString());

    // it is visible in the failed-events list with who failed it and why
    JsonNode listed = null;
    for (JsonNode n : get("/api/v1/admin/failed-events", token).body()) {
      if (n.path("id").asLong() == id) {
        listed = n;
      }
    }
    assertThat(listed).isNotNull();
    assertThat(listed.path("consumerGroup").asText()).isEqualTo("loan-service");
    assertThat(listed.path("exception").asText()).contains("boom");
    assertThat(listed.path("topic").asText()).isEqualTo("scoring-results.DLT");
    assertThat(listed.path("payload").path("eventType").asText()).isEqualTo("ScoringCompleted");
  }

  @Test
  void anAllowedReplayRepublishesTheOriginalBytesWithXReplayAndStillNeverResurrectsAFailedLoan() throws Exception {
    UUID loan = UUID.randomUUID();
    UUID customer = UUID.randomUUID();
    publish("loan-applications", loanSubmitted(loan, customer, 90_000_000L));
    publish("loan-applications", loanFailed(loan, customer));
    awaitStatus(loan, "FAILED");

    EventEnvelope original = scoringCompleted(loan, customer, 710, "ELIGIBLE");
    String originalBytes = codec.serialize(original);
    // Admin's own consumer (no inbox row for this eventId yet) is a display-side consumer: replay is allowed
    publishRaw("scoring-results.DLT", loan.toString(), originalBytes,
        "x-consumer-group", "admin-service", "x-exception", "IllegalStateException: boom");
    long id = failedEventIdFor("scoring-results.DLT", loan);

    Resp ok = post("/api/v1/admin/failed-events/" + id + "/replay", admin1(), null);
    assertThat(ok.status()).isEqualTo(200);
    assertThat(ok.body().path("result").asText()).isEqualTo("REPLAYED");

    ConsumerRecord<String, String> replayed = awaitRecord("scoring-results", loan);
    assertThat(replayed.value()).isEqualTo(originalBytes);
    assertThat(new String(replayed.headers().lastHeader("x-replay").value())).isEqualTo("true");
    assertThat(codec.parse(replayed.value()).eventId()).isEqualTo(original.eventId());

    // the Admin read model applied it (score filled in) but the terminal state survived
    await().atMost(WAIT).until(() -> loan(admin1(), loan).path("score").asInt() == 710);
    assertThat(statusOf(loan)).isEqualTo("FAILED");
    assertThat(get("/api/v1/admin/replay-log", admin1()).body().get(0).path("result").asText()).isEqualTo("REPLAYED");
  }

  @Test
  void replayWithoutIdentifiersOrForAnUnknownLoanIsRefused() {
    // not JSON at all: no eventId, key is not a loan id
    publishRaw("approval-decisions.DLT", "not-a-loan-id", "}{ poison", "x-consumer-group", "loan-service",
        "x-exception", "PoisonMessageException: record is not valid JSON");
    await().atMost(WAIT).until(() -> jdbc.sql("SELECT count(*) FROM failed_event WHERE message_key = 'not-a-loan-id'")
        .query(Long.class).single() == 1);
    long poison = jdbc.sql("SELECT id FROM failed_event WHERE message_key = 'not-a-loan-id'").query(Long.class).single();
    Resp r1 = post("/api/v1/admin/failed-events/" + poison + "/replay", admin1(), null);
    assertThat(r1.status()).isEqualTo(409);
    assertThat(r1.code()).isEqualTo("REPLAY_NOT_ALLOWED");

    UUID unknown = UUID.randomUUID();
    publish("scoring-results.DLT", scoringCompleted(unknown, UUID.randomUUID(), 600, "MANUAL_REVIEW"),
        "x-consumer-group", "approval-service", "x-exception", "X");
    long id = failedEventIdFor("scoring-results.DLT", unknown);
    Resp r2 = post("/api/v1/admin/failed-events/" + id + "/replay", admin1(), null);
    assertThat(r2.status()).isEqualTo(409);
    assertThat(r2.code()).isEqualTo("REPLAY_NOT_ALLOWED");
    assertThat(outboxRows("scoring-results", unknown)).isZero();
    assertThat(post("/api/v1/admin/failed-events/999999999/replay", admin1(), null).status()).isEqualTo(404);
  }

  @Test
  void notificationSideReplayOfLoanFailedIsAllowedOnAFailedLoan() {
    UUID loan = UUID.randomUUID();
    UUID customer = UUID.randomUUID();
    publish("loan-applications", loanSubmitted(loan, customer, 90_000_000L));
    publish("loan-applications", loanFailed(loan, customer));
    awaitStatus(loan, "FAILED");
    publish("loan-applications.DLT", loanFailed(loan, customer),
        "x-consumer-group", "notification-service", "x-exception", "X");
    long id = failedEventIdFor("loan-applications.DLT", loan);
    assertThat(post("/api/v1/admin/failed-events/" + id + "/replay", admin1(), null).status()).isEqualTo(200);
    await().atMost(WAIT).until(() -> outboxRows("loan-applications", loan) == 1
        && jdbc.sql("SELECT count(*) FROM outbox_event WHERE sent_at IS NOT NULL AND topic = 'loan-applications' "
            + "AND message_key = :k").param("k", loan.toString()).query(Long.class).single() == 1);
    assertThat(statusOf(loan)).isEqualTo("FAILED");
  }

  /** Reads the replayed record from the source topic with a throw-away consumer group. */
  private ConsumerRecord<String, String> awaitRecord(String topic, UUID key) throws Exception {
    Properties props = new Properties();
    props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, InfraTestBase.kafka().getBootstrapServers());
    props.put(ConsumerConfig.GROUP_ID_CONFIG, "it-" + UUID.randomUUID());
    props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
    props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
    props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
    try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(props)) {
      consumer.assign(List.of(new TopicPartition(topic, 0)));
      consumer.seekToBeginning(consumer.assignment());
      long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
      while (System.nanoTime() < deadline) {
        for (ConsumerRecord<String, String> r : consumer.poll(Duration.ofMillis(500))) {
          if (key.toString().equals(r.key()) && r.headers().lastHeader("x-replay") != null) {
            return r;
          }
        }
      }
    }
    throw new AssertionError("no replayed record for " + key + " on " + topic);
  }
}
