package vn.abbank.lo.common.kafka;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.BackOff;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;
import org.springframework.util.backoff.FixedBackOff;
import vn.abbank.lo.common.event.PoisonMessageException;

/**
 * Consumer error handling (research A2): message-specific errors retry 4 times with 1s,2s,4s,8s; infrastructure
 * errors pause 5s up to 10 minutes; poison messages are never retried. After that the atomic recoverer runs.
 * Container properties (manual ack, concurrency, observation) are set in {@code common-defaults.yml}.
 */
@Configuration
public class KafkaConfig {

  @Bean
  DefaultErrorHandler kafkaErrorHandler(AtomicDeadLetterRecoverer recoverer, ErrorClassifier classifier) {
    DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, messageBackOff());
    handler.setBackOffFunction((record, ex) -> classifier.isInfrastructure(ex) ? infraBackOff() : messageBackOff());
    handler.setCommitRecovered(true);
    handler.addNotRetryableExceptions(PoisonMessageException.class);
    return handler;
  }

  static BackOff messageBackOff() {
    ExponentialBackOffWithMaxRetries b = new ExponentialBackOffWithMaxRetries(4);
    b.setInitialInterval(1_000);
    b.setMultiplier(2.0);
    b.setMaxInterval(8_000);
    return b;
  }

  static BackOff infraBackOff() {
    return new FixedBackOff(5_000, 120); // 120 x 5s = 10 minutes
  }
}
