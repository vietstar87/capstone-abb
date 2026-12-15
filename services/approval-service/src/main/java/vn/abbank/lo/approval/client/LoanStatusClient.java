package vn.abbank.lo.approval.client;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadConfig;
import io.github.resilience4j.bulkhead.BulkheadFullException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import vn.abbank.lo.common.error.ApiException;
import vn.abbank.lo.common.resilience.ResilienceConfig.ResilientCaller;
import vn.abbank.lo.common.security.ServiceTokenProvider;

/**
 * Approval -> Loan status check (D-1), the only synchronous call Approval makes. 2s timeout, retry and circuit
 * breaker from the shared {@link ResilientCaller}, plus a bulkhead. There is no fallback that invents a status:
 * every failure becomes {@code 503 DEPENDENCY_UNAVAILABLE}.
 */
@Component
public class LoanStatusClient {

  private static final Logger log = LoggerFactory.getLogger(LoanStatusClient.class);
  private static final String BREAKER = "loan-status";

  private final RestClient http;
  private final ServiceTokenProvider tokens;
  private final ResilientCaller caller;
  private final String baseUrl;
  private final Bulkhead bulkhead =
      Bulkhead.of(BREAKER, BulkheadConfig.custom().maxConcurrentCalls(20).maxWaitDuration(Duration.ofMillis(200)).build());

  public LoanStatusClient(
      RestClient.Builder builder,
      ServiceTokenProvider tokens,
      ResilientCaller caller,
      @Value("${lo.loan-service.base-url}") String baseUrl) {
    this.http = builder.build();
    this.tokens = tokens;
    this.caller = caller;
    this.baseUrl = baseUrl;
  }

  /** Status per loan id as Loan reports it; ids Loan does not know are absent from the result. */
  public Map<UUID, String> statuses(Collection<UUID> loanIds) {
    if (loanIds.isEmpty()) {
      return Map.of();
    }
    try {
      return bulkhead.executeSupplier(() -> caller.call(BREAKER, () -> fetch(loanIds)));
    } catch (BulkheadFullException e) {
      throw unavailable(e);
    } catch (RuntimeException e) {
      throw unavailable(e);
    }
  }

  private Map<UUID, String> fetch(Collection<UUID> loanIds) {
    try {
      JsonNode body = http.post().uri(baseUrl + "/internal/loans/status")
          .header("Authorization", "Bearer " + tokens.bearer())
          .contentType(MediaType.APPLICATION_JSON)
          .body(Map.of("loanIds", loanIds))
          .retrieve().body(JsonNode.class);
      Map<UUID, String> out = new HashMap<>();
      if (body != null) {
        body.forEach(n -> out.put(UUID.fromString(n.get("loanId").asText()), n.get("status").asText()));
      }
      return out;
    } catch (HttpClientErrorException e) {
      if (e.getStatusCode().value() == 401) {
        tokens.invalidate();
      }
      throw e;
    }
  }

  private static ApiException unavailable(RuntimeException cause) {
    log.warn("loan status check failed: {}", cause.toString());
    return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "DEPENDENCY_UNAVAILABLE",
        "Hệ thống hồ sơ vay tạm thời không phản hồi, vui lòng thử lại sau");
  }
}
