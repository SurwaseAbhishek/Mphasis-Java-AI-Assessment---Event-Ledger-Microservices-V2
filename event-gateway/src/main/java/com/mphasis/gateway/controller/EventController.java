package com.mphasis.gateway.controller;

import com.mphasis.gateway.metrics.GatewayMetrics;
import com.mphasis.gateway.model.EventRecord;
import com.mphasis.gateway.model.EventRequest;
import com.mphasis.gateway.service.AccountServiceClient;
import com.mphasis.gateway.service.EventService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequiredArgsConstructor
public class EventController {

    private static final Logger log = LoggerFactory.getLogger(EventController.class);

    private final EventService eventService;
    private final GatewayMetrics metrics;

    @PostMapping("/events")
    public ResponseEntity<?> submitEvent(@Valid @RequestBody EventRequest request) {
        long start = System.currentTimeMillis();
        log.info("POST /events received eventId={} accountId={}", request.getEventId(), request.getAccountId());

        try {
            EventRecord record = eventService.submitEvent(request);
            metrics.recordProcessingTime(System.currentTimeMillis() - start);
            return ResponseEntity.status(HttpStatus.CREATED).body(record);
        } catch (AccountServiceClient.AccountServiceUnavailableException e) {
            metrics.recordEventError();
            log.error("Account service unavailable for eventId={}: {}", request.getEventId(), e.getMessage());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of(
                    "error", "Account Service Unavailable",
                    "message", e.getMessage(),
                    "eventId", request.getEventId()
                ));
        }
    }

    @GetMapping("/events/{id}")
    public ResponseEntity<?> getEvent(@PathVariable String id) {
        log.info("GET /events/{}", id);
        return eventService.getEvent(id)
            .map(event -> ResponseEntity.ok().body((Object) event))
            .orElse(ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(Map.of("error", "Event not found", "eventId", id)));
    }

    @GetMapping("/events")
    public ResponseEntity<List<EventRecord>> listEvents(
            @RequestParam(name = "account") String accountId) {
        log.info("GET /events?account={}", accountId);
        return ResponseEntity.ok(eventService.getEventsByAccount(accountId));
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, String>> health() {
        return ResponseEntity.ok(Map.of(
            "status", "UP",
            "service", "event-gateway"
        ));
    }
}
