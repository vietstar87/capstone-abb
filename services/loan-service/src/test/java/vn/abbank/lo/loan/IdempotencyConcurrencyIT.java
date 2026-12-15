package vn.abbank.lo.loan;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("BR-10")
@Tag("T-04")
class IdempotencyConcurrencyIT extends LoanITBase {

  protected <T> List<T> parallel(List<Callable<T>> tasks) throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
    CountDownLatch ready = new CountDownLatch(tasks.size());
    CountDownLatch go = new CountDownLatch(1);
    try {
      List<Future<T>> futures = new ArrayList<>();
      for (Callable<T> t : tasks) {
        futures.add(pool.submit(() -> {
          ready.countDown();
          go.await();
          return t.call();
        }));
      }
      assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
      go.countDown();
      List<T> out = new ArrayList<>();
      for (Future<T> f : futures) {
        out.add(f.get(60, TimeUnit.SECONDS));
      }
      return out;
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void sequentialRetryReturnsTheOriginalLoanWithoutCallingCustomer() {
    String key = newKey();
    Resp first = submit(key, validBody());
    assertThat(first.status()).isEqualTo(201);
    int callsAfterFirst = CustomerStub.get().calls();
    Resp retry = submit(key, validBody());
    assertThat(retry.status()).isEqualTo(200);
    assertThat(retry.json().get("id").asText()).isEqualTo(first.json().get("id").asText());
    assertThat(CustomerStub.get().calls()).as("key hit never reaches Customer").isEqualTo(callsAfterFirst);
    assertThat(count("SELECT count(*) FROM loan")).isEqualTo(1);
    assertThat(count("SELECT count(*) FROM outbox_event WHERE event_type = 'LoanSubmitted'")).isEqualTo(1);
  }

  @Test
  void parallelPostsWithTheSameKeyAndBodyAllReturnTheSameLoan() throws Exception {
    String key = newKey();
    List<Callable<Resp>> tasks = new ArrayList<>();
    for (int i = 0; i < 8; i++) {
      tasks.add(() -> submit(key, validBody()));
    }
    List<Resp> results = parallel(tasks);
    assertThat(results).allSatisfy(r -> assertThat(r.status()).as(r.body()).isIn(200, 201));
    assertThat(results.stream().filter(r -> r.status() == 201).count()).isEqualTo(1);
    assertThat(results.stream().map(r -> r.json().get("id").asText()).distinct().count()).isEqualTo(1);
    assertThat(results).noneMatch(r -> r.body().contains("ACTIVE_LOAN_EXISTS"));
    assertThat(count("SELECT count(*) FROM loan")).isEqualTo(1);
    assertThat(count("SELECT count(*) FROM idempotency_key")).isEqualTo(1);
    assertThat(count("SELECT count(*) FROM outbox_event WHERE event_type = 'LoanSubmitted'")).isEqualTo(1);
  }

  @Test
  void sameKeyDifferentBodyIsRefused() {
    String key = newKey();
    assertThat(submit(key, validBody()).status()).isEqualTo(201);
    Resp other = submit(key, validBody(16_000_000));
    assertThat(other.status()).isEqualTo(409);
    assertThat(other.json().get("code").asText()).isEqualTo("IDEMPOTENCY_KEY_REUSED");
    assertThat(count("SELECT count(*) FROM loan")).isEqualTo(1);
  }

  @Test
  void retryWhileCustomerIsDownStillReturnsTheOriginalLoan() {
    String key = newKey();
    Resp first = submit(key, validBody());
    assertThat(first.status()).isEqualTo(201);
    CustomerStub.get().mode(CustomerStub.Mode.DOWN);
    int calls = CustomerStub.get().calls();
    Resp retry = submit(key, validBody());
    assertThat(retry.status()).isEqualTo(200);
    assertThat(retry.json().get("id").asText()).isEqualTo(first.json().get("id").asText());
    assertThat(CustomerStub.get().calls()).isEqualTo(calls);
  }
}
