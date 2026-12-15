package vn.abbank.lo.common.kafka;

import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.function.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.abbank.lo.common.event.EnvelopeCodec;
import vn.abbank.lo.common.event.EventEnvelope;
import vn.abbank.lo.common.inbox.InboxService;
import vn.abbank.lo.common.observability.EnvelopeTraceContext;

/**
 * The one way services consume events: parse + validate, ignore other event types explicitly, then ONE
 * transaction (inbox dedup + business change + outbox), and only after commit the manual offset ack (BR-11).
 */
@Component
public class EnvelopeProcessor {

  private static final Logger log = LoggerFactory.getLogger(EnvelopeProcessor.class);

  private final EnvelopeCodec codec;
  private final InboxService inbox;
  private final TransactionTemplate tx;

  public EnvelopeProcessor(EnvelopeCodec codec, InboxService inbox, PlatformTransactionManager txm) {
    this.codec = codec;
    this.inbox = inbox;
    this.tx = new TransactionTemplate(txm);
  }

  /**
   * @param consumer logical consumer name stored in the inbox, unique per listener
   * @param handled event types this listener acts on; any other type is acknowledged and skipped
   * @param handler business logic, runs inside the transaction
   */
  public void process(
      ConsumerRecord<String, String> record,
      Acknowledgment ack,
      String consumer,
      Set<String> handled,
      Consumer<EventEnvelope> handler) {
    EventEnvelope envelope = codec.parse(record.value());
    EnvelopeTraceContext.bind(envelope.traceId(), envelope.eventId().toString());
    try {
      if (!handled.contains(envelope.eventType())) {
        log.debug("ignoring {} on {}", envelope.eventType(), record.topic());
        ack.acknowledge();
        return;
      }
      boolean replay = isReplay(record);
      tx.executeWithoutResult(status -> {
        if (inbox.begin(envelope.eventId().toString(), consumer, replay)) {
          handler.accept(envelope);
        } else {
          log.info("duplicate {} for {}, no effect", envelope.eventId(), consumer);
        }
      });
      ack.acknowledge();
    } finally {
      EnvelopeTraceContext.unbind();
    }
  }

  private static boolean isReplay(ConsumerRecord<String, String> record) {
    Header h = record.headers().lastHeader("x-replay");
    return h != null && "true".equals(new String(h.value(), StandardCharsets.UTF_8));
  }
}
