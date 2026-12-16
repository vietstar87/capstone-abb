package vn.abbank.lo.notification.service;

import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.abbank.lo.notification.channel.SimulatedChannel;
import vn.abbank.lo.notification.repository.NotificationRepository;

/** One notification per {@code (loan_id, type)} (BR-11): the unique constraint is the last line after the inbox. */
@Service
public class NotificationService {

  private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

  private final NotificationRepository repo;
  private final SimulatedChannel channel;

  public NotificationService(NotificationRepository repo, SimulatedChannel channel) {
    this.repo = repo;
    this.channel = channel;
  }

  /** @return true when a new notification was stored (and handed to the simulated channel). */
  @Transactional
  public boolean notifyOnce(UUID customerId, UUID loanId, String type, String content) {
    int inserted = repo.insertIfAbsent(UUID.randomUUID(), customerId, loanId, type, content);
    if (inserted == 0) {
      log.info("notification {} for loan {} exists, nothing sent", type, loanId);
      return false;
    }
    channel.deliver(customerId, loanId, type, content);
    return true;
  }
}
