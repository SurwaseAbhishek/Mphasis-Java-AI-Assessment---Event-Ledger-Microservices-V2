package com.mphasis.account.controller;

import com.mphasis.account.model.Transaction;
import com.mphasis.account.model.TransactionRequest;
import com.mphasis.account.service.AccountService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequiredArgsConstructor
public class AccountController {

    private static final Logger log = LoggerFactory.getLogger(AccountController.class);

    private final AccountService accountService;

    @PostMapping("/accounts/{accountId}/transactions")
    public ResponseEntity<Transaction> applyTransaction(
            @PathVariable String accountId,
            @Valid @RequestBody TransactionRequest request) {
        log.info("POST /accounts/{}/transactions eventId={}", accountId, request.getEventId());
        Transaction tx = accountService.applyTransaction(accountId, request);
        return ResponseEntity.ok(tx);
    }

    @GetMapping("/accounts/{accountId}/balance")
    public ResponseEntity<Map<String, Object>> getBalance(@PathVariable String accountId) {
        log.info("GET /accounts/{}/balance", accountId);
        return ResponseEntity.ok(Map.of(
            "accountId", accountId,
            "balance", accountService.getBalance(accountId)
        ));
    }

    @GetMapping("/accounts/{accountId}")
    public ResponseEntity<Map<String, Object>> getAccount(@PathVariable String accountId) {
        log.info("GET /accounts/{}", accountId);
        return ResponseEntity.ok(accountService.getAccountDetails(accountId));
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, String>> health() {
        return ResponseEntity.ok(Map.of(
            "status", "UP",
            "service", "account-service"
        ));
    }
}
