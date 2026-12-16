package vn.abbank.lo.common.inbox;

import org.springframework.stereotype.Component;

/**
 * Inbox dedup (BR-11). Must be called inside the business transaction. Uses native statements through the
 * JPA repository because {@code ON CONFLICT} has no JPQL equivalent; they share the caller's transaction.
 */
@Component
public class InboxService {

  private final InboxEventRepository repository;

  public InboxService(InboxEventRepository repository) {
    this.repository = repository;
  }

  /**
   * @return true when this (eventId, consumer) has not been processed before and the caller must now apply the
   *     event; false when it is a duplicate. A row left as {@code DEAD_LETTERED} may be processed once more when
   *     {@code replay} is true (Admin replay with header {@code x-replay=true}).
   */
  public boolean begin(String eventId, String consumer, boolean replay) {
    if (repository.insertIfAbsent(eventId, consumer, "PROCESSED") == 1) {
      return true;
    }
    return replay && repository.reopenDeadLettered(eventId, consumer) == 1;
  }

  /** @return true if the row was inserted now (first dead-lettering of this record by this consumer). */
  public boolean markDeadLettered(String eventId, String consumer) {
    return repository.insertIfAbsent(eventId, consumer, "DEAD_LETTERED") == 1;
  }
}
