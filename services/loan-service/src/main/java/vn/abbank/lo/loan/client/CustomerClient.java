package vn.abbank.lo.loan.client;

import vn.abbank.lo.loan.model.Loan;

import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadConfig;
import java.time.Duration;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import vn.abbank.lo.common.error.ApiException;
import vn.abbank.lo.common.resilience.ResilienceConfig.ResilientCaller;
import vn.abbank.lo.common.security.ServiceTokenProvider;

/**
 * Loan to Customer eligibility call (D-1: the only other synchronous hop). Timeout 2s, retry, circuit breaker via
 * {@link ResilientCaller}, plus a bulkhead. Any failure is reported as 503; it never fabricates an answer.
 */
@Component
public class CustomerClient {

  private static final Logger log = LoggerFactory.getLogger(CustomerClient.class);

  public record Eligibility(boolean exists, boolean active, UUID customerId) {}

  private final RestClient http;
  private final ServiceTokenProvider tokens;
  private final ResilientCaller caller;
  private final Bulkhead bulkhead = Bulkhead.of("customer-eligibility",
      BulkheadConfig.custom().maxConcurrentCalls(20).maxWaitDuration(Duration.ofMillis(200)).build());

  public CustomerClient(
      RestClient.Builder builder,
      ServiceTokenProvider tokens,
      ResilientCaller caller,
      @Value("${lo.customer.base-url}") String baseUrl) {
    this.http = builder.clone().baseUrl(baseUrl).build();
    this.tokens = tokens;
    this.caller = caller;
  }

  public Eligibility eligibility(UUID customerId) {
    try {
      Eligibility e = bulkhead.executeSupplier(() -> caller.call("customer-eligibility", () -> fetch(customerId)));
      if (e == null) {
        throw new IllegalStateException("empty eligibility response");
      }
      return e;
    } catch (RuntimeException e) {
      log.warn("customer eligibility unavailable: {}", e.toString());
      throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "DEPENDENCY_UNAVAILABLE",
          "Dịch vụ khách hàng tạm thời không phản hồi, vui lòng thử lại sau");
    }
  }

  private Eligibility fetch(UUID customerId) {
    try {
      return http.get().uri("/internal/customers/{sub}/eligibility", customerId)
          .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokens.bearer())
          .retrieve().body(Eligibility.class);
    } catch (HttpClientErrorException.Unauthorized e) {
      tokens.invalidate();
      throw e;
    }
  }
}
