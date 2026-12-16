package vn.abbank.lo.admin.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.abbank.lo.admin.model.FailedEvent;

public interface FailedEventRepository extends JpaRepository<FailedEvent, Long> {

  /**
   * Idempotent on the DLT record coordinates (ON CONFLICT has no JPQL form): returns 1 when inserted, 0 when a row
   * with the same (topic, partition, offset) already exists. Must run inside a transaction.
   */
  @Modifying
  @Query(value = "INSERT INTO failed_event(topic, partition, kafka_offset, event_id, loan_id, event_type, "
      + "consumer_group, payload, raw_value, message_key, headers, exception) "
      + "VALUES (:topic, :partition, :kafkaOffset, CAST(:eventId AS uuid), CAST(:loanId AS uuid), :eventType, "
      + ":consumerGroup, CAST(:payload AS jsonb), :rawValue, :messageKey, :headers, :exception) "
      + "ON CONFLICT (topic, partition, kafka_offset) DO NOTHING", nativeQuery = true)
  int insertIgnoringDuplicate(
      @Param("topic") String topic, @Param("partition") int partition, @Param("kafkaOffset") long kafkaOffset,
      @Param("eventId") UUID eventId, @Param("loanId") UUID loanId, @Param("eventType") String eventType,
      @Param("consumerGroup") String consumerGroup, @Param("payload") String payload,
      @Param("rawValue") String rawValue, @Param("messageKey") String messageKey,
      @Param("headers") String headers, @Param("exception") String exception);

  Optional<FailedEvent> findByTopicAndKafkaPartitionAndKafkaOffset(String topic, int kafkaPartition, long kafkaOffset);

  List<FailedEvent> findAllByOrderByIdDesc(Pageable page);
}
