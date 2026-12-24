package vn.abbank.lo.common.outbox;

import java.time.Duration;
import java.util.List;
import org.apache.kafka.clients.consumer.ConsumerRecord;

public final class OutboxInboxIT_Reader {
  private OutboxInboxIT_Reader() {}

  public static List<ConsumerRecord<String, String>> read(String topic, Duration wait) {
    return OutboxInboxIT.readAll(topic, wait);
  }
}
