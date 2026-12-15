package vn.abbank.lo.common.inbox;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Inbox dedup (BR-11). Must be called inside the business transaction. Plain SQL via JdbcClient because
 * {@code ON CONFLICT} has no JPA equivalent; it shares the JPA transaction.
 */
@Component
public class InboxService {

  private final JdbcClient jdbc;

  public InboxService(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * @return true when this (eventId, consumer) has not been processed before and the caller must now apply the
   *     event; false when it is a duplicate. A row left as {@code DEAD_LETTERED} may be processed once more when
   *     {@code replay} is true (Admin replay with header {@code x-replay=true}).
   */
  public boolean begin(String eventId, String consumer, boolean replay) {
    int inserted = jdbc.sql(
            "INSERT INTO inbox_event(event_id, consumer, outcome) VALUES (:e, :c, 'PROCESSED') "
                + "ON CONFLICT (event_id, consumer) DO NOTHING")
        .param("e", eventId).param("c", consumer).update();
    if (inserted == 1) {
      return true;
    }
    if (replay) {
      return jdbc.sql(
              "UPDATE inbox_event SET outcome='PROCESSED', processed_at=now() "
                  + "WHERE event_id=:e AND consumer=:c AND outcome='DEAD_LETTERED'")
          .param("e", eventId).param("c", consumer).update() == 1;
    }
    return false;
  }

  /** @return true if the row was inserted now (first dead-lettering of this record by this consumer). */
  public boolean markDeadLettered(String eventId, String consumer) {
    return jdbc.sql(
            "INSERT INTO inbox_event(event_id, consumer, outcome) VALUES (:e, :c, 'DEAD_LETTERED') "
                + "ON CONFLICT (event_id, consumer) DO NOTHING")
        .param("e", eventId).param("c", consumer).update() == 1;
  }
}
