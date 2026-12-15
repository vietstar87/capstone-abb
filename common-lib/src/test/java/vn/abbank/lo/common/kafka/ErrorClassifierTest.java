package vn.abbank.lo.common.kafka;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DeadlockLoserDataAccessException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.util.backoff.BackOffExecution;

@Tag("BR-14")
class ErrorClassifierTest {

  private final ErrorClassifier classifier = new ErrorClassifier();

  @Test
  void connectionLossAndDbShutdownAreInfrastructure() {
    assertThat(classifier.isInfrastructure(new CannotGetJdbcConnectionException("pool", new SQLException("x", "08006")))).isTrue();
    assertThat(classifier.isInfrastructure(new RuntimeException(new SQLException("shutdown", "57P01")))).isTrue();
    assertThat(classifier.isInfrastructure(new RuntimeException(new SQLException("too many", "53300")))).isTrue();
    assertThat(classifier.isInfrastructure(new DataAccessResourceFailureException("db down"))).isTrue();
  }

  @Test
  void timeoutsDeadlocksAndConstraintViolationsCountAgainstTheBudget() {
    assertThat(classifier.isInfrastructure(new QueryTimeoutException("slow", new SQLException("x", "57014")))).isFalse();
    assertThat(classifier.isInfrastructure(new DeadlockLoserDataAccessException("deadlock", new SQLException("x", "40P01")))).isFalse();
    assertThat(classifier.isInfrastructure(new CannotAcquireLockException("lock", new SQLException("x", "55P03")))).isFalse();
    assertThat(classifier.isInfrastructure(new RuntimeException(new SQLException("dup", "23505")))).isFalse();
    assertThat(classifier.isInfrastructure(new IllegalStateException("business"))).isFalse();
  }

  @Test
  void messageBackoffIsOneTwoFourEightSecondsThenStops() {
    BackOffExecution exec = KafkaConfig.messageBackOff().start();
    List<Long> waits = new ArrayList<>();
    long next;
    while ((next = exec.nextBackOff()) != BackOffExecution.STOP) {
      waits.add(next);
    }
    assertThat(waits).containsExactly(1000L, 2000L, 4000L, 8000L);
  }

  @Test
  void infrastructureBackoffLastsTenMinutes() {
    BackOffExecution exec = KafkaConfig.infraBackOff().start();
    long total = 0;
    long next;
    while ((next = exec.nextBackOff()) != BackOffExecution.STOP) {
      total += next;
    }
    assertThat(total).isEqualTo(10 * 60 * 1000L);
  }
}
