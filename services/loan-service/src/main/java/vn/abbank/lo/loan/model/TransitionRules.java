package vn.abbank.lo.loan.model;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;
import vn.abbank.lo.loan.repository.LoanTransitionRuleRepository;

/** From-sets per target status, read once from {@code loan_transition_rule} (the single source of the rules). */
@Component
public class TransitionRules {

  private final LoanTransitionRuleRepository repository;
  private volatile Map<LoanStatus, List<String>> fromByTo;

  public TransitionRules(LoanTransitionRuleRepository repository) {
    this.repository = repository;
  }

  public List<String> fromSet(LoanStatus to) {
    Map<LoanStatus, List<String>> m = fromByTo;
    if (m == null) {
      Map<LoanStatus, List<String>> loaded = new HashMap<>();
      for (LoanTransitionRule r : repository.findAll()) {
        loaded.computeIfAbsent(LoanStatus.valueOf(r.toStatus()), k -> new ArrayList<>()).add(r.fromStatus());
      }
      loaded.replaceAll((k, v) -> List.copyOf(v));
      fromByTo = m = Map.copyOf(loaded);
    }
    List<String> from = m.get(to);
    return from == null ? List.of() : from;
  }
}
