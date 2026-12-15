package vn.abbank.lo.loan;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("BR-03")
@Tag("T-04")
class ActiveLoanConcurrencyIT extends LoanITBase {

  private List<Resp> parallelSubmits(int n) throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(n);
    CountDownLatch ready = new CountDownLatch(n);
    CountDownLatch go = new CountDownLatch(1);
    try {
      List<Future<Resp>> fs = new ArrayList<>();
      for (int i = 0; i < n; i++) {
        String key = newKey();
        Callable<Resp> c = () -> {
          ready.countDown();
          go.await();
          return submit(key, validBody());
        };
        fs.add(pool.submit(c));
      }
      assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
      go.countDown();
      List<Resp> out = new ArrayList<>();
      for (Future<Resp> f : fs) {
        out.add(f.get(60, TimeUnit.SECONDS));
      }
      return out;
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void parallelSubmitsWithDifferentKeysCreateExactlyOneLoan() throws Exception {
    List<Resp> results = parallelSubmits(2);
    assertThat(results.stream().filter(r -> r.status() == 201).count()).isEqualTo(1);
    Resp loser = results.stream().filter(r -> r.status() != 201).findFirst().orElseThrow();
    assertThat(loser.status()).isEqualTo(409);
    assertThat(loser.json().get("code").asText()).isEqualTo("ACTIVE_LOAN_EXISTS");
    assertThat(count("SELECT count(*) FROM loan")).isEqualTo(1);
    assertThat(count("SELECT count(*) FROM outbox_event WHERE event_type = 'LoanSubmitted'")).isEqualTo(1);
    assertThat(count("SELECT count(*) FROM idempotency_key")).as("loser's key rolled back with it").isEqualTo(1);
  }

  @Test
  void manyParallelSubmitsStillCreateOne() throws Exception {
    List<Resp> results = parallelSubmits(6);
    assertThat(results.stream().filter(r -> r.status() == 201).count()).isEqualTo(1);
    assertThat(results.stream().filter(r -> r.status() == 409).count()).isEqualTo(5);
    assertThat(count("SELECT count(*) FROM loan")).isEqualTo(1);
  }

  @Test
  void newLoanIsAcceptedOnceTheActiveOneIsTerminal() {
    UUID first = submitOk(15_000_000L);
    Resp blocked = submit(newKey(), validBody());
    assertThat(blocked.status()).isEqualTo(409);
    assertThat(blocked.json().get("code").asText()).isEqualTo("ACTIVE_LOAN_EXISTS");
    closeLoan(first, "CANCELLED");
    Resp again = submit(newKey(), validBody());
    assertThat(again.status()).isEqualTo(201);
    assertThat(again.json().get("id").asText()).isNotEqualTo(first.toString());
  }
}
