package vn.abbank.lo.common.inbox;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Native statements: {@code ON CONFLICT DO NOTHING} has no JPQL equivalent. */
public interface InboxEventRepository extends JpaRepository<InboxEvent, InboxEvent.Key> {

  @Modifying
  @Query(value = "INSERT INTO inbox_event(event_id, consumer, outcome) VALUES (:eventId, :consumer, :outcome) "
      + "ON CONFLICT (event_id, consumer) DO NOTHING", nativeQuery = true)
  int insertIfAbsent(@Param("eventId") String eventId, @Param("consumer") String consumer,
      @Param("outcome") String outcome);

  @Modifying
  @Query(value = "UPDATE inbox_event SET outcome = 'PROCESSED', processed_at = now() "
      + "WHERE event_id = :eventId AND consumer = :consumer AND outcome = 'DEAD_LETTERED'", nativeQuery = true)
  int reopenDeadLettered(@Param("eventId") String eventId, @Param("consumer") String consumer);
}
