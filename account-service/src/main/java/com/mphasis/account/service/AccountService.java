package com.mphasis.account.service;

import com.mphasis.account.metrics.AccountMetrics;
import com.mphasis.account.model.Transaction;
import com.mphasis.account.model.TransactionRequest;
import com.mphasis.account.repository.TransactionRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class AccountService {

    private static final Logger log = LoggerFactory.getLogger(AccountService.class);

    private final TransactionRepository transactionRepository;
    private final AccountMetrics metrics;

    @Transactional
    public Transaction applyTransaction(String accountId, TransactionRequest request) {
        // Idempotency check at account service level as well
        Optional<Transaction> existing = transactionRepository.findByEventId(request.getEventId());
        if (existing.isPresent()) {
            log.info("Idempotent: transaction already applied eventId={}", request.getEventId());
            metrics.recordDuplicate();
            return existing.get();
        }

        Transaction tx = Transaction.builder()
            .eventId(request.getEventId())
            .accountId(accountId)
            .type(request.getType())
            .amount(request.getAmount())
            .currency(request.getCurrency())
            .eventTimestamp(Instant.parse(request.getEventTimestamp()))
            .appliedAt(Instant.now())
            .build();

        transactionRepository.save(tx);
        metrics.recordTransactionApplied();

        log.info("Transaction applied: eventId={} accountId={} type={} amount={}",
            tx.getEventId(), accountId, tx.getType(), tx.getAmount());

        return tx;
    }

    public BigDecimal getBalance(String accountId) {
        BigDecimal balance = transactionRepository.calculateBalance(accountId);
        log.info("Balance computed for accountId={}: {}", accountId, balance);
        return balance;
    }

    public Map<String, Object> getAccountDetails(String accountId) {
        List<Transaction> transactions =
            transactionRepository.findByAccountIdOrderByEventTimestampAsc(accountId);
        BigDecimal balance = transactionRepository.calculateBalance(accountId);

        return Map.of(
            "accountId", accountId,
            "balance", balance,
            "currency", transactions.isEmpty() ? "N/A" : transactions.get(0).getCurrency(),
            "transactionCount", transactions.size(),
            "transactions", transactions
        );
    }
}
