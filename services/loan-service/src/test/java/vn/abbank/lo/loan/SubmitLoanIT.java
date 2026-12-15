package vn.abbank.lo.loan;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import vn.abbank.lo.common.test.TokenFactory;

@Tag("BR-01")
@Tag("BR-02")
@Tag("BR-08")
@Tag("BR-09")
@Tag("T-05")
class SubmitLoanIT extends LoanITBase {

  private void expectField(String body, String field) {
    Resp r = submit(newKey(), body);
    assertThat(r.status()).as(body + " -> " + r.body()).isEqualTo(400);
    assertThat(r.json().get("code").asText()).isEqualTo("VALIDATION_FAILED");
    assertThat(fieldNames(r.json())).as(body).containsExactly(field);
    assertThat(count("SELECT count(*) FROM loan")).isZero();
    assertThat(count("SELECT count(*) FROM idempotency_key")).isZero();
  }

  @Test
  void outOfRangeValuesAreRejectedAndNameTheWrongField() {
    String p = "Mua xe may di lam";
    expectField(body(9_999_999, 12, p, 20_000_000, "VND"), "amount");
    expectField(body(2_000_000_001L, 12, p, 20_000_000, "VND"), "amount");
    expectField(body(15_000_000, 5, p, 20_000_000, "VND"), "termMonths");
    expectField(body(15_000_000, 61, p, 20_000_000, "VND"), "termMonths");
    expectField(body(15_000_000, 12, "ngan ngan", 20_000_000, "VND"), "purpose");
    expectField(body(15_000_000, 12, "x".repeat(501), 20_000_000, "VND"), "purpose");
    expectField(body(15_000_000, 12, p, 4_999_999, "VND"), "declaredMonthlyIncome");
    expectField(body(15_000_000, 12, p, 500_000_001L, "VND"), "declaredMonthlyIncome");
    expectField(body(15_000_000, 12, p, 20_000_000, "USD"), "currency");
    expectField("{\"termMonths\":12,\"purpose\":\"" + p + "\",\"declaredMonthlyIncome\":20000000,\"currency\":\"VND\"}", "amount");
    expectField("{\"amount\":15000000,\"purpose\":\"" + p + "\",\"declaredMonthlyIncome\":20000000,\"currency\":\"VND\"}", "termMonths");
    assertThat(CustomerStub.get().calls()).as("validation happens before any Customer call").isZero();
  }

  @Test
  void boundaryValuesAreAccepted() {
    Resp lo = submit(newKey(), body(10_000_000, 6, "0123456789", 5_000_000, "VND"));
    assertThat(lo.status()).as(lo.body()).isEqualTo(201);
    closeLoan(UUID.fromString(lo.json().get("id").asText()), "CANCELLED");
    Resp hi = submit(newKey(), body(2_000_000_000L, 60, "x".repeat(500), 500_000_000L, "VND"));
    assertThat(hi.status()).as(hi.body()).isEqualTo(201);
  }

  @Test
  void idempotencyKeyFormatIsValidated() {
    assertThat(fieldNames(submit("short", validBody()).json())).containsExactly("Idempotency-Key");
    assertThat(submit("bad key with spaces!!!", validBody()).status()).isEqualTo(400);
    Resp none = send("POST", "/api/v1/loans", customerToken(), null, validBody());
    assertThat(none.status()).isEqualTo(400);
    assertThat(fieldNames(none.json())).containsExactly("Idempotency-Key");
  }

  @Test
  void idsAreUniqueUuidV7AndSortableByCreation() {
    List<UUID> ids = new ArrayList<>();
    for (int i = 0; i < 4; i++) {
      UUID id = submitOk(15_000_000L);
      ids.add(id);
      closeLoan(id, "CANCELLED");
    }
    assertThat(ids).doesNotHaveDuplicates().isSorted();
    assertThat(ids).allSatisfy(id -> assertThat(id.version()).isEqualTo(7));
    Resp list = send("GET", "/api/v1/loans", customerToken(), null, null);
    assertThat(list.status()).isEqualTo(200);
    List<String> listed = list.json().findValuesAsText("id");
    assertThat(listed).containsExactlyElementsOf(ids.reversed().stream().map(UUID::toString).toList());
  }

  @Test
  void someoneElsesLoanIsNotFoundAndRoleIsEnforced() {
    UUID other = UUID.randomUUID();
    UUID foreign = UUID.randomUUID();
    jdbc.sql("INSERT INTO loan(id, customer_id, amount, term_months, purpose, declared_monthly_income, currency, status) "
        + "VALUES (:i, :c, 15000000, 12, 'Mua xe may di lam', 20000000, 'VND', 'PENDING')")
        .param("i", foreign).param("c", other).update();
    Resp r = getLoan(foreign);
    assertThat(r.status()).isEqualTo(404);
    assertThat(r.json().get("code").asText()).isEqualTo("NOT_FOUND");
    assertThat(getLoan(UUID.randomUUID()).status()).as("same answer as non-existent").isEqualTo(404);
    assertThat(send("GET", "/api/v1/loans", customerToken(), null, null).body()).doesNotContain(foreign.toString());
    String officer = TokenFactory.user("officer1", "Officer-pass-1");
    assertThat(send("GET", "/api/v1/loans/" + foreign, officer, null, null).status()).isEqualTo(403);
    assertThat(send("GET", "/api/v1/loans/" + foreign, null, null, null).status()).isEqualTo(401);
  }

  @Test
  void scoreNeverAppearsInAnyResponse() {
    Resp created = submit(newKey(), validBody());
    UUID id = UUID.fromString(created.json().get("id").asText());
    publish("scoring-results", scoringCompleted(id, "MANUAL_REVIEW"));
    awaitStatus(id, "WAITING_APPROVAL");
    List<String> bodies = List.of(created.body(), getLoan(id).body(),
        send("GET", "/api/v1/loans", customerToken(), null, null).body());
    for (String b : bodies) {
      assertThat(b.toLowerCase()).doesNotContain("score").doesNotContain("band").doesNotContain("987654");
    }
    JsonNode detail = getLoan(id).json();
    assertThat(detail.get("status").asText()).isEqualTo("WAITING_APPROVAL");
    assertThat(detail.get("customerId").asText()).isEqualTo(customerId().toString());
  }

  @Test
  void inactiveCustomerIsRefusedBeforeAnyRowExists() {
    CustomerStub.get().mode(CustomerStub.Mode.INACTIVE);
    Resp r = submit(newKey(), validBody());
    assertThat(r.status()).isEqualTo(403);
    assertThat(r.json().get("code").asText()).isEqualTo("CUSTOMER_INACTIVE");
    assertThat(count("SELECT count(*) FROM loan")).isZero();
    assertThat(count("SELECT count(*) FROM idempotency_key")).isZero();
    assertThat(count("SELECT count(*) FROM outbox_event")).isZero();
    assertThat(CustomerStub.get().calls()).isEqualTo(1);
    assertThat(CustomerStub.get().everyCallCarriedAServiceToken()).isTrue();
  }

  @Test
  void customerDownGivesDependencyUnavailableWithoutRows() {
    CustomerStub.get().mode(CustomerStub.Mode.DOWN);
    Resp r = submit(newKey(), validBody());
    assertThat(r.status()).isEqualTo(503);
    assertThat(r.json().get("code").asText()).isEqualTo("DEPENDENCY_UNAVAILABLE");
    assertThat(r.body()).doesNotContain("Exception");
    assertThat(count("SELECT count(*) FROM loan")).isZero();
    assertThat(count("SELECT count(*) FROM idempotency_key")).isZero();
  }

  @Test
  void unauthenticatedSubmitIsRefused() {
    assertThat(send("POST", "/api/v1/loans", null, newKey(), validBody()).status()).isEqualTo(401);
  }
}
