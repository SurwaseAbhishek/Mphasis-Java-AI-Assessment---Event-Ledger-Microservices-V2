package com.mphasis.gateway.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mphasis.gateway.metrics.GatewayMetrics;
import com.mphasis.gateway.model.EventRecord;
import com.mphasis.gateway.model.EventRequest;
import com.mphasis.gateway.repository.EventRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class EventService {

    private static final Logger log = LoggerFactory.getLogger(EventService.class);

    private final EventRepository eventRepository;
    private final AccountServiceClient accountServiceClient;
    private final GatewayMetrics metrics;
    private final ObjectMapper objectMapper;

    @Transactional
    public EventRecord submitEvent(EventRequest request) {
        // Idempotency check - return existing if already processed
        Optional<EventRecord> existing = eventRepository.findByEventId(request.getEventId());
        if (existing.isPresent()) {
            log.info("Duplicate event detected, skipping reprocessing: eventId={}", request.getEventId());
            metrics.recordDuplicateEvent();
            return existing.get();
        }

        // Serialize metadata
        String metadataJson = null;
        if (request.getMetadata() != null) {
            try {
                metadataJson = objectMapper.writeValueAsString(request.getMetadata());
            } catch (JsonProcessingException e) {
                log.warn("Failed to serialize metadata for eventId={}", request.getEventId());
            }
        }

        // Persist event in Gateway DB
        EventRecord record = EventRecord.builder()
            .eventId(request.getEventId())
            .accountId(request.getAccountId())
            .type(request.getType())
            .amount(request.getAmount())
            .currency(request.getCurrency())
            .eventTimestamp(request.getEventTimestamp())
            .receivedAt(Instant.now())
            .metadata(metadataJson)
            .build();

        eventRepository.save(record);
        metrics.recordEventSubmitted();

        log.info("Event persisted: eventId={} accountId={} type={} amount={}",
            record.getEventId(), record.getAccountId(), record.getType(), record.getAmount());

        // Forward to Account Service
        accountServiceClient.applyTransaction(
            request.getAccountId(),
            request.getEventId(),
            request.getType(),
            request.getAmount(),
            request.getCurrency(),
            request.getEventTimestamp()
        );

        return record;
    }

    public Optional<EventRecord> getEvent(String eventId) {
        return eventRepository.findByEventId(eventId);
    }

    public List<EventRecord> getEventsByAccount(String accountId) {
        return eventRepository.findByAccountIdOrderByEventTimestampAsc(accountId);
    }
}
