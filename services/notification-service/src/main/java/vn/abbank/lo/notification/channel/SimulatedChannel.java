package vn.abbank.lo.notification.channel;

import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * SIMULATED delivery channel: the "send" is a log line, no SMS or email provider is ever called. It runs inside the
 * consumer transaction, so a failure here rolls the notification back and the message is retried, then dead-lettered
 * (BR-14), instead of being swallowed.
 */
@Component
public class SimulatedChannel {

  private static final Logger log = LoggerFactory.getLogger("notification.simulated-channel");

  public void deliver(UUID customerId, UUID loanId, String type, String content) {
    log.info("[SIMULATED notification] to={} loan={} type={} content={}", customerId, loanId, type, content);
  }
}
