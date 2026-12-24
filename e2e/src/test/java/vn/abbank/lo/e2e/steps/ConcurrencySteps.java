package vn.abbank.lo.e2e.steps;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.restassured.response.Response;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.awaitility.Awaitility;
import vn.abbank.lo.e2e.support.KafkaTestProducer;
import vn.abbank.lo.e2e.support.LoanWorld;
import vn.abbank.lo.e2e.support.LoanWorld.Actor;

/** US5: idempotency, real parallel requests and event redelivery (no database access). */
public class ConcurrencySteps {

  private static List<Response> parallelResponses = new ArrayList<>();
  private static Map<String, Object> snapshot = new java.util.HashMap<>();

  // ------------------------------------------------------------ idempotent retry

  @When("{string} sends the same valid loan application again with the same Idempotency-Key")
  public void retrySameKey(String alias) {
    Actor a = LoanWorld.actor(alias);
    Response first = a.last;
    a.last = LoanWorld.postLoan(a.token, LoanWorld.validBody(), a.lastKey);
    snapshot.put("first", first);
  }

  @When("{string} sends a different loan application with the Idempotency-Key already used")
  public void sameKeyDifferentBody(String alias) {
    Actor a = LoanWorld.actor(alias);
    a.last = LoanWorld.postLoan(a.token, LoanWorld.loanBody(200_000_000L, 36, 30_000_000L), a.lastKey);
  }

  @Then("the retry of {string} returns the very loan id created first")
  public void retryReturnsSameId(String alias) {
    Actor a = LoanWorld.actor(alias);
    Response first = (Response) snapshot.get("first");
    assertThat(first.statusCode()).isEqualTo(201);
    assertThat(a.last.<String>path("id")).as(a.last.asString()).isEqualTo(first.<String>path("id"));
  }

  // ------------------------------------------------------------ parallel submissions

  @When("{string} fires {int} loan submissions at the same instant, each with its own Idempotency-Key")
  public void parallelDifferentKeys(String alias, int n) {
    Actor a = LoanWorld.actor(alias);
    List<Callable<Response>> tasks = new ArrayList<>();
    for (int i = 0; i < n; i++) {
      String key = LoanWorld.newKey();
      tasks.add(() -> LoanWorld.postLoan(a.token, LoanWorld.validBody(), key));
    }
    parallelResponses = LoanWorld.parallel(tasks);
  }

  @When("{string} fires {int} identical loan submissions at the same instant with one shared Idempotency-Key")
  public void parallelSameKey(String alias, int n) {
    Actor a = LoanWorld.actor(alias);
    String key = LoanWorld.newKey();
    List<Callable<Response>> tasks = new ArrayList<>();
    for (int i = 0; i < n; i++) {
      tasks.add(() -> LoanWorld.postLoan(a.token, LoanWorld.validBody(), key));
    }
    parallelResponses = LoanWorld.parallel(tasks);
  }

  @Then("exactly one of the parallel submissions was created and every other one was refused with 409 ACTIVE_LOAN_EXISTS")
  public void oneWinner() {
    List<Integer> codes = parallelResponses.stream().map(Response::statusCode).collect(Collectors.toList());
    assertThat(codes.stream().filter(c -> c == 201).count()).as("statuses " + codes).isEqualTo(1);
    for (Response r : parallelResponses) {
      if (r.statusCode() != 201) {
        assertThat(r.statusCode()).as(r.asString()).isEqualTo(409);
        assertThat(r.<String>path("code")).isEqualTo("ACTIVE_LOAN_EXISTS");
      }
    }
  }

  @Then("every parallel submission answered with the same loan id")
  public void sameIdEverywhere() {
    List<String> ids = parallelResponses.stream().map(r -> {
      assertThat(r.statusCode()).as(r.asString()).isIn(200, 201);
      return r.<String>path("id");
    }).distinct().collect(Collectors.toList());
    assertThat(ids).hasSize(1);
  }

  // ------------------------------------------------------------ concurrent decisions

  @When("officers {string} and {string} decide the loan of {string} at the same instant, one approving and one rejecting")
  public void parallelDecisions(String o1, String o2, String owner) {
    Actor a = LoanWorld.actor(o1);
    Actor b = LoanWorld.actor(o2);
    String id = LoanWorld.actor(owner).loanId;
    LoanWorld.awaitDecidable(LoanWorld.actor(owner));
    List<Response> rs = LoanWorld.parallel(List.of(
        () -> LoanWorld.decide(a.token, id, Map.of("outcome", "APPROVED")),
        () -> LoanWorld.decide(b.token, id, Map.of("outcome", "REJECTED", "reasonCode", "POLICY"))));
    a.last = rs.get(0);
    b.last = rs.get(1);
  }

  @When("officers {string} and {string} both approve the loan of {string} at the same instant")
  public void parallelApprovals(String o1, String o2, String owner) {
    Actor a = LoanWorld.actor(o1);
    Actor b = LoanWorld.actor(o2);
    String id = LoanWorld.actor(owner).loanId;
    LoanWorld.awaitDecidable(LoanWorld.actor(owner));
    List<Response> rs = LoanWorld.parallel(List.of(
        () -> LoanWorld.decide(a.token, id, Map.of("outcome", "APPROVED")),
        () -> LoanWorld.decide(b.token, id, Map.of("outcome", "APPROVED"))));
    a.last = rs.get(0);
    b.last = rs.get(1);
  }

  @Then("exactly one of officers {string} and {string} succeeded and the other got 409 ALREADY_DECIDED")
  public void oneDecisionWins(String o1, String o2) {
    Response a = LoanWorld.actor(o1).last;
    Response b = LoanWorld.actor(o2).last;
    List<Integer> codes = List.of(a.statusCode(), b.statusCode());
    assertThat(codes).as(a.asString() + " | " + b.asString()).containsExactlyInAnyOrder(200, 409);
    Response loser = a.statusCode() == 409 ? a : b;
    assertThat(loser.<String>path("code")).isEqualTo("ALREADY_DECIDED");
  }

  @Then("the final status of the loan of {string} matches the single recorded decision")
  public void finalMatchesDecision(String owner) {
    Actor a = LoanWorld.actor(owner);
    String outcome = LoanWorld.decisionRecord(a.loanId).path("outcome");
    LoanWorld.awaitLoanStatus(a, a.loanId, outcome);
  }

  // ------------------------------------------------------------ redelivery

  @When("the original record of the loan of {string} on topic {string} is read back and resent twice")
  public void resend(String owner, String topic) {
    String id = LoanWorld.actor(owner).loanId;
    List<ConsumerRecord<String, String>> records = new ArrayList<>();
    Awaitility.await("original record on " + topic).atMost(LoanWorld.CAP).pollInterval(Duration.ofSeconds(1)).until(() -> {
      records.clear();
      records.addAll(KafkaTestProducer.readByKey(topic, id, Duration.ofSeconds(4)));
      return !records.isEmpty();
    });
    for (int round = 0; round < 2; round++) {
      for (ConsumerRecord<String, String> r : records) {
        KafkaTestProducer.resend(topic, r.key(), r.value());
      }
    }
    snapshot.put("resent-" + topic, records.size());
  }

  @When("the assessment of the loan of {string} is noted")
  public void noteAssessment(String owner) {
    Response r = LoanWorld.assessment(LoanWorld.actor(owner).loanId);
    assertThat(r.statusCode()).as(r.asString()).isEqualTo(200);
    snapshot.put("assessedAt", r.path("assessedAt"));
    snapshot.put("score", r.path("score"));
  }

  @Then("the assessment of the loan of {string} is unchanged and the loan is in the queue exactly once")
  public void assessmentUnchanged(String owner) {
    Actor o = LoanWorld.actor("redeliver-officer");
    String id = LoanWorld.actor(owner).loanId;
    Awaitility.await("redelivery changes nothing").during(Duration.ofSeconds(8)).atMost(Duration.ofSeconds(30))
        .pollInterval(Duration.ofSeconds(1)).until(() -> {
          Response r = LoanWorld.assessment(id);
          return r.statusCode() == 200
              && String.valueOf(snapshot.get("assessedAt")).equals(String.valueOf(r.<Object>path("assessedAt")))
              && String.valueOf(snapshot.get("score")).equals(String.valueOf(r.<Object>path("score")))
              && LoanWorld.queueOccurrences(o.token, id) == 1
              && "WAITING_APPROVAL".equals(LoanWorld.getLoan(LoanWorld.actor(owner).token, id).path("status"));
        });
  }

  @When("the disbursement and notifications of the loan of {string} are noted")
  public void noteDisbursement(String owner) {
    String id = LoanWorld.actor(owner).loanId;
    Response d = LoanWorld.disbursementRecord(id);
    assertThat(d.statusCode()).as(d.asString()).isEqualTo(200);
    snapshot.put("disbursementId", d.path("id"));
    snapshot.put("disbursementCreated", d.path("createdAt"));
    snapshot.put("notificationIds", LoanWorld.notificationsOfLoan(id).stream().map(n -> n.get("id")).sorted().collect(Collectors.toList()));
  }

  @Then("after the redelivery the loan of {string} still has one decision, one disbursement and one notification per outcome")
  public void afterRedelivery(String owner) {
    Actor a = LoanWorld.actor(owner);
    String id = a.loanId;
    Awaitility.await("redelivery is idempotent").during(Duration.ofSeconds(8)).atMost(Duration.ofSeconds(30))
        .pollInterval(Duration.ofSeconds(1)).until(() -> {
          Response d = LoanWorld.disbursementRecord(id);
          List<Object> ids = LoanWorld.notificationsOfLoan(id).stream().map(n -> n.get("id")).sorted().collect(Collectors.toList());
          return d.statusCode() == 200
              && snapshot.get("disbursementId").equals(d.path("id"))
              && snapshot.get("disbursementCreated").equals(d.path("createdAt"))
              && snapshot.get("notificationIds").equals(ids)
              && LoanWorld.notificationCount(id, "APPROVED") == 1
              && LoanWorld.notificationCount(id, "DISBURSED") == 1
              && "APPROVED".equals(LoanWorld.decisionRecord(id).path("outcome"))
              && "APPROVED".equals(LoanWorld.getLoan(a.token, id).path("status"));
        });
  }
}
