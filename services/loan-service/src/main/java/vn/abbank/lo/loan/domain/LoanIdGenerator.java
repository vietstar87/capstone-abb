package vn.abbank.lo.loan.domain;

import com.github.f4b6a3.uuid.UuidCreator;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** UUIDv7 loan ids (BR-01): time-ordered, monotonic within one instance, no count leakage. */
@Component
public class LoanIdGenerator {
  public UUID next() {
    return UuidCreator.getTimeOrderedEpochPlus1();
  }
}
