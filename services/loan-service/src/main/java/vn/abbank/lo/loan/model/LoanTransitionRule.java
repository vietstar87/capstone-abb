package vn.abbank.lo.loan.model;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.io.Serializable;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

/** One allowed move (from -> to) of the loan state machine; reference data owned by the migration. */
@Entity
@Immutable
@Table(name = "loan_transition_rule")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LoanTransitionRule {

  @Embeddable
  public record Id(@Column(name = "from_status") String fromStatus, @Column(name = "to_status") String toStatus)
      implements Serializable {}

  @EmbeddedId private Id id;

  public String fromStatus() { return id.fromStatus(); }
  public String toStatus() { return id.toStatus(); }
}
