package com.mphasis.account.metrics;

import io.micrometer.core.instrument.*;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

@Component
public class AccountMetrics {

    private final Counter transactionsAppliedCounter;
    private final Counter transactionsDuplicateCounter;
    private final Counter transactionsErrorCounter;
    private final Timer transactionProcessingTimer;

    public AccountMetrics(MeterRegistry registry) {
        this.transactionsAppliedCounter = Counter.builder("account.transactions.applied")
            .description("Total transactions successfully applied")
            .register(registry);

        this.transactionsDuplicateCounter = Counter.builder("account.transactions.duplicate")
            .description("Total duplicate transactions skipped")
            .register(registry);

        this.transactionsErrorCounter = Counter.builder("account.transactions.error")
            .description("Total transaction errors")
            .register(registry);

        this.transactionProcessingTimer = Timer.builder("account.transactions.processing.duration")
            .description("Time taken to process a transaction")
            .register(registry);
    }

    public void recordTransactionApplied() { transactionsAppliedCounter.increment(); }
    public void recordDuplicate() { transactionsDuplicateCounter.increment(); }
    public void recordError() { transactionsErrorCounter.increment(); }
    public void recordProcessingTime(long ms) {
        transactionProcessingTimer.record(ms, TimeUnit.MILLISECONDS);
    }
}
