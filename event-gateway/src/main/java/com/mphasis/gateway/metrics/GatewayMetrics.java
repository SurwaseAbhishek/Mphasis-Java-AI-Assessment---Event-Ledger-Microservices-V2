package com.mphasis.gateway.metrics;

import io.micrometer.core.instrument.*;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

@Component
public class GatewayMetrics {

    private final Counter eventsSubmittedCounter;
    private final Counter eventsDuplicateCounter;
    private final Counter eventsErrorCounter;
    private final Timer eventProcessingTimer;
    private final Counter accountServiceCallCounter;
    private final Counter accountServiceFailureCounter;

    public GatewayMetrics(MeterRegistry registry) {
        this.eventsSubmittedCounter = Counter.builder("gateway.events.submitted")
            .description("Total number of events submitted")
            .register(registry);

        this.eventsDuplicateCounter = Counter.builder("gateway.events.duplicate")
            .description("Total number of duplicate events received")
            .register(registry);

        this.eventsErrorCounter = Counter.builder("gateway.events.error")
            .description("Total number of event submission errors")
            .register(registry);

        this.eventProcessingTimer = Timer.builder("gateway.events.processing.duration")
            .description("Time taken to process an event submission")
            .register(registry);

        this.accountServiceCallCounter = Counter.builder("gateway.account_service.calls")
            .description("Total calls made to the account service")
            .register(registry);

        this.accountServiceFailureCounter = Counter.builder("gateway.account_service.failures")
            .description("Total failed calls to the account service")
            .register(registry);
    }

    public void recordEventSubmitted() {
        eventsSubmittedCounter.increment();
    }

    public void recordDuplicateEvent() {
        eventsDuplicateCounter.increment();
    }

    public void recordEventError() {
        eventsErrorCounter.increment();
    }

    public void recordProcessingTime(long milliseconds) {
        eventProcessingTimer.record(milliseconds, TimeUnit.MILLISECONDS);
    }

    public void recordAccountServiceCall() {
        accountServiceCallCounter.increment();
    }

    public void recordAccountServiceFailure() {
        accountServiceFailureCounter.increment();
    }
}
