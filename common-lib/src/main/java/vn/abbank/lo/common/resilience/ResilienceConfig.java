package vn.abbank.lo.common.resilience;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.function.Supplier;
import org.springframework.boot.web.client.ClientHttpRequestFactories;
import org.springframework.boot.web.client.ClientHttpRequestFactorySettings;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/**
 * Shared Resilience4j defaults for internal REST calls (research A2): timeout 2s, retry 3 times (200ms x2),
 * circuit breaker at 50% failures over 10 calls, half-open after 10s.
 */
@Configuration
public class ResilienceConfig {

  public static final Duration TIMEOUT = Duration.ofSeconds(2);

  @Bean
  @org.springframework.context.annotation.Primary
  CircuitBreakerRegistry loCircuitBreakerRegistry() {
    return CircuitBreakerRegistry.of(
        CircuitBreakerConfig.custom()
            .failureRateThreshold(50)
            .slidingWindowSize(10)
            .minimumNumberOfCalls(10)
            .waitDurationInOpenState(Duration.ofSeconds(10))
            .build());
  }

  @Bean
  @org.springframework.context.annotation.Primary
  RetryRegistry loRetryRegistry() {
    return RetryRegistry.of(
        RetryConfig.custom()
            .maxAttempts(3)
            .intervalFunction(io.github.resilience4j.core.IntervalFunction.ofExponentialBackoff(200, 2.0))
            .retryExceptions(ResourceAccessException.class, HttpTimeoutException.class)
            .build());
  }

  /** RestClient builder with the 2s connect/read timeout; services add base URL and auth. */
  @Bean
  @org.springframework.context.annotation.Primary
  @org.springframework.context.annotation.Scope("prototype")
  RestClient.Builder internalRestClientBuilder() {
    ClientHttpRequestFactory factory =
        ClientHttpRequestFactories.get(
            ClientHttpRequestFactorySettings.DEFAULTS.withConnectTimeout(TIMEOUT).withReadTimeout(TIMEOUT));
    return RestClient.builder().requestFactory(factory);
  }

  /** Executes {@code call} with the shared retry + circuit breaker named {@code name}. */
  @Bean
  ResilientCaller resilientCaller(CircuitBreakerRegistry cb, RetryRegistry retry) {
    return new ResilientCaller(cb, retry);
  }

  public static class ResilientCaller {
    private final CircuitBreakerRegistry cb;
    private final RetryRegistry retry;

    ResilientCaller(CircuitBreakerRegistry cb, RetryRegistry retry) {
      this.cb = cb;
      this.retry = retry;
    }

    public <T> T call(String name, Supplier<T> call) {
      CircuitBreaker breaker = cb.circuitBreaker(name);
      Retry r = retry.retry(name);
      return Retry.decorateSupplier(r, CircuitBreaker.decorateSupplier(breaker, call)).get();
    }
  }
}
