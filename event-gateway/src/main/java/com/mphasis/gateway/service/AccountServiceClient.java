package com.mphasis.gateway.service;

import com.mphasis.gateway.filter.TraceFilter;
import com.mphasis.gateway.metrics.GatewayMetrics;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class AccountServiceClient {

    private static final Logger log = LoggerFactory.getLogger(AccountServiceClient.class);

    private final RestTemplate restTemplate;
    private final GatewayMetrics metrics;

    @Value("${account.service.url}")
    private String accountServiceUrl;

    @CircuitBreaker(name = "accountService", fallbackMethod = "applyTransactionFallback")
    @Retry(name = "accountService")
    public void applyTransaction(String accountId, String eventId, String type,
                                  BigDecimal amount, String currency, Instant eventTimestamp) {

        String traceId = MDC.get(TraceFilter.TRACE_ID_MDC_KEY);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (traceId != null) {
            headers.set(TraceFilter.TRACE_ID_HEADER, traceId);
        }

        Map<String, Object> body = Map.of(
            "eventId", eventId,
            "type", type,
            "amount", amount,
            "currency", currency,
            "eventTimestamp", eventTimestamp.toString()
        );

        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(body, headers);
        String url = accountServiceUrl + "/accounts/" + accountId + "/transactions";

        metrics.recordAccountServiceCall();
        log.info("Calling account service: POST {} eventId={} traceId={}", url, eventId, traceId);

        restTemplate.postForEntity(url, entity, Void.class);
        log.info("Account service call succeeded for accountId={} eventId={}", accountId, eventId);
    }

    public void applyTransactionFallback(String accountId, String eventId, String type,
                                          BigDecimal amount, String currency, Instant eventTimestamp,
                                          Throwable t) {
        metrics.recordAccountServiceFailure();
        log.error("Circuit breaker OPEN - account service unavailable. accountId={} eventId={} error={}",
            accountId, eventId, t.getMessage());
        throw new AccountServiceUnavailableException(
            "Account Service is currently unavailable. Please try again later.");
    }

    public static class AccountServiceUnavailableException extends RuntimeException {
        public AccountServiceUnavailableException(String message) {
            super(message);
        }
    }
}
