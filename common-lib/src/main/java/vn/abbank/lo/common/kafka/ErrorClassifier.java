package vn.abbank.lo.common.kafka;

import java.sql.SQLException;
import java.util.Set;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.CannotCreateTransactionException;

/**
 * Decides whether a failure counts against the retry budget (research A2). Infrastructure outages (DB/Kafka
 * unreachable) are retried with a pause for at most 10 minutes without consuming the 4 message retries;
 * everything else (timeouts, deadlocks, constraint violations, business errors) is message-specific.
 */
@Component
public class ErrorClassifier {

  private static final Set<String> INFRA_SQLSTATES = Set.of("57P01", "57P02", "57P03", "53300");

  public boolean isInfrastructure(Throwable error) {
    for (Throwable t = error; t != null; t = t.getCause() == t ? null : t.getCause()) {
      if (t instanceof CannotGetJdbcConnectionException
          || t instanceof CannotCreateTransactionException
          || t instanceof DataAccessResourceFailureException) {
        return true;
      }
      if (t instanceof SQLException sql) {
        String state = sql.getSQLState();
        if (state != null && (state.startsWith("08") || INFRA_SQLSTATES.contains(state))) {
          return true;
        }
      }
    }
    return false;
  }
}
