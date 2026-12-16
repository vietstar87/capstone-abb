package vn.abbank.lo.notification.service;

import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.abbank.lo.notification.channel.SimulatedChannel;

/** One notification per {@code (loan_id, type)} (BR-11): the unique constraint is the last line after the inbox. */
@Service
public class NotificationService {

  private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

  private final JdbcClient jdbc;
  private final SimulatedChannel channel;

  public NotificationService(JdbcClient jdbc, SimulatedChannel channel) {
    this.jdbc = jdbc;
    this.channel = channel;
  }

  /** @return true when a new notification was stored (and handed to the simulated channel). */
  @Transactional
  public boolean notifyOnce(UUID customerId, UUID loanId, String type, String content) {
    int inserted = jdbc.sql("INSERT INTO notification(id, customer_id, loan_id, type, content) "
            + "VALUES (:id, :c, :l, :t, :content) ON CONFLICT (loan_id, type) DO NOTHING")
        .param("id", UUID.randomUUID()).param("c", customerId).param("l", loanId).param("t", type)
        .param("content", content).update();
    if (inserted == 0) {
      log.info("notification {} for loan {} exists, nothing sent", type, loanId);
      return false;
    }
    channel.deliver(customerId, loanId, type, content);
    return true;
  }
}
