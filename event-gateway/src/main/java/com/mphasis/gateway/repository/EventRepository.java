package com.mphasis.gateway.repository;

import com.mphasis.gateway.model.EventRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface EventRepository extends JpaRepository<EventRecord, String> {
    Optional<EventRecord> findByEventId(String eventId);
    List<EventRecord> findByAccountIdOrderByEventTimestampAsc(String accountId);
}
