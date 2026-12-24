package vn.abbank.lo.common.testconfig;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

@TestConfiguration
public class TestKafkaConfig {
  @Bean NewTopic loanApplications() { return new NewTopic("loan-applications", 1, (short) 1); }
  @Bean NewTopic loanApplicationsDlt() { return new NewTopic("loan-applications.DLT", 1, (short) 1); }
}
