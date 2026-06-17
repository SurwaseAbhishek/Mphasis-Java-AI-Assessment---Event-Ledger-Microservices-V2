package com.mphasis.account;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mphasis.account.model.TransactionRequest;
import com.mphasis.account.repository.TransactionRepository;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AccountServiceIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired TransactionRepository transactionRepository;

    @BeforeEach
    void setUp() {
        transactionRepository.deleteAll();
    }

    private TransactionRequest buildTx(String eventId, String type, double amount) {
        TransactionRequest req = new TransactionRequest();
        req.setEventId(eventId);
        req.setType(type);
        req.setAmount(new BigDecimal(String.valueOf(amount)));
        req.setCurrency("USD");
        req.setEventTimestamp("2026-05-15T10:00:00Z");
        return req;
    }

    @Test
    @Order(1)
    void testHealthEndpoint() throws Exception {
        mockMvc.perform(get("/health"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("UP"))
            .andExpect(jsonPath("$.service").value("account-service"));
    }

    @Test
    @Order(2)
    void testApplyTransaction_credit() throws Exception {
        mockMvc.perform(post("/accounts/acct-1/transactions")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(buildTx("evt-1", "CREDIT", 300.0))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.eventId").value("evt-1"))
            .andExpect(jsonPath("$.type").value("CREDIT"))
            .andExpect(jsonPath("$.amount").value(300.0));
    }

    @Test
    @Order(3)
    void testBalance_creditMinusDebit() throws Exception {
        mockMvc.perform(post("/accounts/acct-2/transactions")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(buildTx("evt-c1", "CREDIT", 500.0))))
            .andExpect(status().isOk());

        mockMvc.perform(post("/accounts/acct-2/transactions")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(buildTx("evt-d1", "DEBIT", 150.0))))
            .andExpect(status().isOk());

        mockMvc.perform(get("/accounts/acct-2/balance"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.balance").value(350.0));
    }

    @Test
    @Order(4)
    void testIdempotency_duplicateNotApplied() throws Exception {
        TransactionRequest req = buildTx("evt-idem-1", "CREDIT", 100.0);

        mockMvc.perform(post("/accounts/acct-3/transactions")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(req)))
            .andExpect(status().isOk());

        // Duplicate
        mockMvc.perform(post("/accounts/acct-3/transactions")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(req)))
            .andExpect(status().isOk());

        // Balance must be 100, not 200
        mockMvc.perform(get("/accounts/acct-3/balance"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.balance").value(100.0));
    }

    @Test
    @Order(5)
    void testOutOfOrderTransactions_balanceAlwaysCorrect() throws Exception {
        // Submit LATER event first
        TransactionRequest t2 = buildTx("evt-t2", "CREDIT", 200.0);
        t2.setEventTimestamp("2026-05-15T14:00:00Z");
        mockMvc.perform(post("/accounts/acct-4/transactions")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(t2)))
            .andExpect(status().isOk());

        // Submit EARLIER event second
        TransactionRequest t1 = buildTx("evt-t1", "DEBIT", 50.0);
        t1.setEventTimestamp("2026-05-15T09:00:00Z");
        mockMvc.perform(post("/accounts/acct-4/transactions")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(t1)))
            .andExpect(status().isOk());

        // Balance must be 200 - 50 = 150 regardless of order
        mockMvc.perform(get("/accounts/acct-4/balance"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.balance").value(150.0));
    }

    @Test
    @Order(6)
    void testGetAccountDetails() throws Exception {
        mockMvc.perform(post("/accounts/acct-5/transactions")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(buildTx("evt-d1", "CREDIT", 300.0))))
            .andExpect(status().isOk());

        mockMvc.perform(get("/accounts/acct-5"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.accountId").value("acct-5"))
            .andExpect(jsonPath("$.balance").value(300.0))
            .andExpect(jsonPath("$.transactionCount").value(1))
            .andExpect(jsonPath("$.transactions").isArray());
    }

    @Test
    @Order(7)
    void testTracing_traceIdAcceptedFromHeader() throws Exception {
        mockMvc.perform(post("/accounts/acct-6/transactions")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Trace-Id", "test-trace-from-gateway")
                .content(objectMapper.writeValueAsString(buildTx("evt-trace-1", "CREDIT", 75.0))))
            .andExpect(status().isOk());
    }

    @Test
    @Order(8)
    void testValidation_missingEventId() throws Exception {
        mockMvc.perform(post("/accounts/acct-7/transactions")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\":\"CREDIT\",\"amount\":100,\"currency\":\"USD\",\"eventTimestamp\":\"2026-05-15T10:00:00Z\"}"))
            .andExpect(status().isBadRequest());
    }
}
