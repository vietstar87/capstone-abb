package vn.abbank.lo.loan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** The database refuses moves that are not in loan_transition_rule, even for hand-written SQL. */
@Tag("BR-12")
class TransitionTriggerIT extends LoanITBase {

  @Test
  void illegalTransitionsAreRejectedByTheDatabase() {
    UUID id = submitOk(15_000_000L);
    assertThatThrownBy(() -> closeLoan(id, "APPROVED")).hasMessageContaining("illegal loan transition");
    closeLoan(id, "CANCELLED");
    assertThatThrownBy(() -> closeLoan(id, "PENDING")).hasMessageContaining("illegal loan transition");
    assertThatThrownBy(() -> closeLoan(id, "FAILED")).hasMessageContaining("illegal loan transition");
    assertThat(status(id)).isEqualTo("CANCELLED");
  }
}
