package vn.abbank.lo.loan;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import vn.abbank.lo.common.test.TokenFactory;

@Tag("BR-06")
class InternalLoanStatusIT extends LoanITBase {

  private static String approvalToken() {
    return TokenFactory.service("approval-service-client", "test-approval-service-secret");
  }

  @Test
  void approvalServiceGetsStatusesAndUnknownIdsAreAbsent() {
    UUID id = submitOk(15_000_000L);
    UUID unknown = UUID.randomUUID();
    Resp r = send("POST", "/internal/loans/status", approvalToken(), null,
        "{\"loanIds\":[\"" + id + "\",\"" + unknown + "\"]}");
    assertThat(r.status()).isEqualTo(200);
    assertThat(r.json()).hasSize(1);
    assertThat(r.json().get(0).get("loanId").asText()).isEqualTo(id.toString());
    assertThat(r.json().get(0).get("status").asText()).isIn("PENDING", "SCORING");
    assertThat(r.body().toLowerCase()).doesNotContain("score");
  }

  @Test
  void emptyListIsABadRequest() {
    Resp r = send("POST", "/internal/loans/status", approvalToken(), null, "{\"loanIds\":[]}");
    assertThat(r.status()).isEqualTo(400);
    assertThat(fieldNames(r.json())).containsExactly("loanIds");
  }

  @Test
  void onlyTheApprovalServiceClientMayCall() {
    String body = "{\"loanIds\":[\"" + UUID.randomUUID() + "\"]}";
    assertThat(send("POST", "/internal/loans/status", null, null, body).status()).isEqualTo(401);
    assertThat(send("POST", "/internal/loans/status", customerToken(), null, body).status()).isIn(401, 403);
    String verifier = TokenFactory.service("e2e-verifier", "test-e2e-verifier-secret");
    assertThat(send("POST", "/internal/loans/status", verifier, null, body).status()).isIn(401, 403);
  }
}
