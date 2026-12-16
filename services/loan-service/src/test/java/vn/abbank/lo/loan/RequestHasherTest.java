package vn.abbank.lo.loan;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Locale;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import vn.abbank.lo.loan.dto.SubmitLoanRequest;
import vn.abbank.lo.loan.service.RequestHasher;

@Tag("BR-10")
class RequestHasherTest {

  private static SubmitLoanRequest req() {
    return new SubmitLoanRequest(15_000_000L, 12, "Mua xe may di lam", 20_000_000L, "VND");
  }

  @Test
  void canonicalFormIsFixedOrderAndLocaleFree() {
    Locale old = Locale.getDefault();
    try {
      Locale.setDefault(Locale.forLanguageTag("vi-VN"));
      assertThat(RequestHasher.canonical(req())).isEqualTo(
          "amount=15000000\ncurrency=VND\ndeclaredMonthlyIncome=20000000\ntermMonths=12\npurpose=Mua xe may di lam");
    } finally {
      Locale.setDefault(old);
    }
  }

  @Test
  void hashIsStable64LowerHexAndPinned() {
    String h = RequestHasher.hash(req());
    assertThat(h).hasSize(64).matches("[0-9a-f]{64}");
    assertThat(h).isEqualTo("c2f9c36457e830efef250b2552b90bdc07bee217d7c8e286c14089043d93c72d");
    assertThat(RequestHasher.hash(req())).isEqualTo(h);
  }

  @Test
  void anyFieldChangeChangesTheHash() {
    String h = RequestHasher.hash(req());
    assertThat(RequestHasher.hash(new SubmitLoanRequest(15_000_001L, 12, "Mua xe may di lam", 20_000_000L, "VND"))).isNotEqualTo(h);
    assertThat(RequestHasher.hash(new SubmitLoanRequest(15_000_000L, 13, "Mua xe may di lam", 20_000_000L, "VND"))).isNotEqualTo(h);
    assertThat(RequestHasher.hash(new SubmitLoanRequest(15_000_000L, 12, "Mua xe may di lam!", 20_000_000L, "VND"))).isNotEqualTo(h);
    assertThat(RequestHasher.hash(new SubmitLoanRequest(15_000_000L, 12, "Mua xe may di lam", 20_000_001L, "VND"))).isNotEqualTo(h);
  }

  @Test
  void freeTextCannotImpersonateAnotherField() {
    SubmitLoanRequest a = new SubmitLoanRequest(15_000_000L, 12, "Mua xe may\ntermMonths=6", 20_000_000L, "VND");
    SubmitLoanRequest b = new SubmitLoanRequest(15_000_000L, 6, "Mua xe may", 20_000_000L, "VND");
    assertThat(RequestHasher.hash(a)).isNotEqualTo(RequestHasher.hash(b));
  }
}
