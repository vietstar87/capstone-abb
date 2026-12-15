package vn.abbank.lo.common.test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.UUID;
import vn.abbank.lo.common.event.EventEnvelope;

public final class TestEvents {
  private static final ObjectMapper M = new ObjectMapper();

  private TestEvents() {}

  /** A schema-valid LoanSubmitted envelope for the given loan id. */
  public static EventEnvelope loanSubmitted(UUID loanId) {
    ObjectNode p = M.createObjectNode();
    p.put("loanId", loanId.toString());
    p.put("customerId", UUID.randomUUID().toString());
    p.put("amount", 100_000_000);
    p.put("termMonths", 24);
    p.put("purpose", "Mua xe oto cho gia dinh");
    p.put("declaredMonthlyIncome", 20_000_000);
    p.put("currency", "VND");
    p.put("submittedAt", Instant.now().toString());
    return EventEnvelope.of("LoanSubmitted", loanId, "loan-service", "0af7651916cd43dd8448eb211c80319c", p);
  }
}
