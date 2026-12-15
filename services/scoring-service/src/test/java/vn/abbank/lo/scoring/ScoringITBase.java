package vn.abbank.lo.scoring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.RetryListener;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import vn.abbank.lo.common.event.EnvelopeCodec;
import vn.abbank.lo.common.test.InfraTestBase;
import vn.abbank.lo.common.test.TestEvents;

/**
 * The one Spring context shared by every scoring IT (profile {@code sim}, so amount % 1000 == 999 fails). It must be
 * one context: a second one would join the same consumer group and steal records from the first.
 */
@SpringBootTest(classes = ScoringApplication.class)
@ActiveProfiles("sim")
@Import(ScoringITBase.Topics.class)
abstract class ScoringITBase {

  /** Failed delivery attempts per record key (loan id), recorded by the error handler's retry listener. */
  static final Map<String, List<Integer>> FAILED_ATTEMPTS = new ConcurrentHashMap<>();

  @TestConfiguration
  static class Topics {
    @Bean NewTopic loanApplications() { return new NewTopic("loan-applications", 1, (short) 1); }
    @Bean NewTopic loanApplicationsDlt() { return new NewTopic("loan-applications.DLT", 1, (short) 1); }
    @Bean NewTopic scoringResults() { return new NewTopic("scoring-results", 1, (short) 1); }
    @Bean NewTopic scoringResultsDlt() { return new NewTopic("scoring-results.DLT", 1, (short) 1); }

    @Bean
    static BeanPostProcessor attemptRecorder() {
      return new BeanPostProcessor() {
        @Override
        public Object postProcessBeforeInitialization(Object bean, String name) throws BeansException {
          if (bean instanceof DefaultErrorHandler h) {
            h.setRetryListeners(new RetryListener() {
              @Override
              public void failedDelivery(ConsumerRecord<?, ?> record, Exception ex, int deliveryAttempt) {
                FAILED_ATTEMPTS.computeIfAbsent(String.valueOf(record.key()), k -> new CopyOnWriteArrayList<>())
                    .add(deliveryAttempt);
              }
            });
          }
          return bean;
        }
      };
    }
  }

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    InfraTestBase.registerDatabaseAndKafka(r, "public");
    r.add("lo.security.jwk-set-uri", () -> "http://localhost:1/unused");
    r.add("lo.security.issuer", () -> "http://localhost:1/realms/unused");
  }

  @Autowired KafkaTemplate<String, String> kafka;
  @Autowired EnvelopeCodec codec;
  @Autowired JdbcClient jdbc;

  long assessments(UUID loan) {
    return jdbc.sql("SELECT count(*) FROM credit_assessment WHERE loan_id = :l").param("l", loan).query(Long.class).single();
  }

  void send(UUID loan, String json, boolean replay) throws Exception {
    ProducerRecord<String, String> rec = new ProducerRecord<>("loan-applications", loan.toString(), json);
    if (replay) {
      rec.headers().add("x-replay", "true".getBytes());
    }
    kafka.send(rec).get();
  }

  /** The topic has one partition, so once the sentinel is scored everything sent before it was consumed. */
  void drain() throws Exception {
    UUID sentinel = UUID.randomUUID();
    send(sentinel, codec.serialize(TestEvents.loanSubmitted(sentinel)), false);
    await().atMost(Duration.ofSeconds(60)).until(() -> assessments(sentinel) == 1);
    assertThat(assessments(sentinel)).isEqualTo(1);
  }
}
