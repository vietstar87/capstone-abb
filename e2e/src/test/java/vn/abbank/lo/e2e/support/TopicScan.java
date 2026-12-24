package vn.abbank.lo.e2e.support;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;

/** Read-only topic scan by payload content (the key is unknown when no loan exists). No database access. */
public final class TopicScan {

  private TopicScan() {}

  /** Reads the topic from the beginning for {@code wait} and returns records whose value contains {@code needle}. */
  public static List<ConsumerRecord<String, String>> valuesContaining(String topic, String needle, Duration wait) {
    Properties p = new Properties();
    p.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, E2eEnv.kafkaBootstrap());
    p.put(ConsumerConfig.GROUP_ID_CONFIG, "e2e-scan-" + UUID.randomUUID());
    p.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
    p.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false");
    p.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
    p.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
    List<ConsumerRecord<String, String>> out = new ArrayList<>();
    try (KafkaConsumer<String, String> c = new KafkaConsumer<>(p)) {
      c.subscribe(List.of(topic));
      long end = System.currentTimeMillis() + wait.toMillis();
      while (System.currentTimeMillis() < end) {
        c.poll(Duration.ofMillis(500)).forEach(r -> {
          if (r.value() != null && r.value().contains(needle)) {
            out.add(r);
          }
        });
      }
    }
    return out;
  }
}
