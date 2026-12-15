package vn.abbank.lo.loan.domain;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** From-sets per target status, read once from {@code loan_transition_rule} (the single source of the rules). */
@Component
public class TransitionRules {

  private final JdbcClient jdbc;
  private volatile Map<LoanStatus, List<String>> fromByTo;

  public TransitionRules(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  public List<String> fromSet(LoanStatus to) {
    Map<LoanStatus, List<String>> m = fromByTo;
    if (m == null) {
      Map<LoanStatus, List<String>> loaded = new HashMap<>();
      jdbc.sql("SELECT from_status, to_status FROM loan_transition_rule").query((rs, i) -> {
        loaded.computeIfAbsent(LoanStatus.valueOf(rs.getString("to_status")), k -> new java.util.ArrayList<>())
            .add(rs.getString("from_status"));
        return null;
      }).list();
      loaded.replaceAll((k, v) -> List.copyOf(v));
      fromByTo = m = Map.copyOf(loaded);
    }
    List<String> from = m.get(to);
    return from == null ? List.of() : from;
  }
}
