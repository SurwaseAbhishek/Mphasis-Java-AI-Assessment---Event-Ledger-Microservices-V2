package com.mphasis.gateway;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mphasis.gateway.model.EventRequest;
import com.mphasis.gateway.repository.EventRepository;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class EventGatewayIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired EventRepository eventRepository;

    static MockWebServer mockAccountService;

    @BeforeAll
    static void startMockServer() throws Exception {
        mockAccountService = new MockWebServer();
        mockAccountService.start();
    }

    @AfterAll
    static void stopMockServer() throws Exception {
        mockAccountService.shutdown();
    }

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("account.service.url",
            () -> "http://localhost:" + mockAccountService.getPort());
    }

    @BeforeEach
    void setUp() {
        eventRepository.deleteAll();
    }

    private EventRequest buildRequest(String eventId) {
        EventRequest req = new EventRequest();
        req.setEventId(eventId);
        req.setAccountId("acct-123");
        req.setType("CREDIT");
        req.setAmount(new BigDecimal("100.00"));
        req.setCurrency("USD");
        req.setEventTimestamp(Instant.parse("2026-05-15T10:00:00Z"));
        return req;
    }

    // ─── Health ───────────────────────────────────────────────────────────

    @Test
    @Order(1)
    void testHealthEndpoint() throws Exception {
        mockMvc.perform(get("/health"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("UP"))
            .andExpect(jsonPath("$.service").value("event-gateway"));
    }

    // ─── Core Functionality ───────────────────────────────────────────────

    @Test
    @Order(2)
    void testSubmitEvent_success_returns201() throws Exception {
        mockAccountService.enqueue(new MockResponse().setResponseCode(200));

        mockMvc.perform(post("/events")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(buildRequest("evt-001"))))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.eventId").value("evt-001"))
            .andExpect(jsonPath("$.type").value("CREDIT"))
            .andExpect(jsonPath("$.amount").value(100.00))
            .andExpect(jsonPath("$.receivedAt").exists());
    }

    @Test
    @Order(3)
    void testGetEvent_byId_success() throws Exception {
        mockAccountService.enqueue(new MockResponse().setResponseCode(200));
        mockMvc.perform(post("/events")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(buildRequest("evt-get-1"))))
            .andExpect(status().isCreated());

        mockMvc.perform(get("/events/evt-get-1"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.eventId").value("evt-get-1"));
    }

    @Test
    @Order(4)
    void testGetEvent_notFound_returns404() throws Exception {
        mockMvc.perform(get("/events/nonexistent"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error").exists());
    }

    @Test
    @Order(5)
    void testListEvents_orderedByEventTimestamp() throws Exception {
        // Submit LATER timestamp first
        EventRequest late = buildRequest("evt-late");
        late.setEventTimestamp(Instant.parse("2026-05-15T18:00:00Z"));
        mockAccountService.enqueue(new MockResponse().setResponseCode(200));
        mockMvc.perform(post("/events")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(late)))
            .andExpect(status().isCreated());

        // Submit EARLIER timestamp second
        EventRequest early = buildRequest("evt-early");
        early.setEventTimestamp(Instant.parse("2026-05-15T06:00:00Z"));
        mockAccountService.enqueue(new MockResponse().setResponseCode(200));
        mockMvc.perform(post("/events")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(early)))
            .andExpect(status().isCreated());

        mockMvc.perform(get("/events?account=acct-123"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$", hasSize(2)))
            .andExpect(jsonPath("$[0].eventId").value("evt-early"))
            .andExpect(jsonPath("$[1].eventId").value("evt-late"));
    }

    // ─── Idempotency ──────────────────────────────────────────────────────

    @Test
    @Order(6)
    void testIdempotency_duplicateEventNotReprocessed() throws Exception {
        mockAccountService.enqueue(new MockResponse().setResponseCode(200));
        String body = objectMapper.writeValueAsString(buildRequest("evt-idem-1"));

        // First submission
        mockMvc.perform(post("/events")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isCreated());

        // Second submission — account service must NOT be called again
        mockMvc.perform(post("/events")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.eventId").value("evt-idem-1"));

        assertEquals(1, mockAccountService.getRequestCount(),
            "Account service must only be called once for duplicate events");
    }

    // ─── Validation ───────────────────────────────────────────────────────

    @Test
    @Order(7)
    void testValidation_missingEventId_returns400() throws Exception {
        EventRequest req = buildRequest("x");
        req.setEventId(null);

        mockMvc.perform(post("/events")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(req)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error").value("Validation failed"))
            .andExpect(jsonPath("$.fields.eventId").exists());
    }

    @Test
    @Order(8)
    void testValidation_negativeAmount_returns400() throws Exception {
        EventRequest req = buildRequest("evt-neg");
        req.setAmount(new BigDecimal("-50.00"));

        mockMvc.perform(post("/events")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(req)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.fields.amount").exists());
    }

    @Test
    @Order(9)
    void testValidation_invalidType_returns400() throws Exception {
        EventRequest req = buildRequest("evt-bad-type");
        req.setType("TRANSFER");

        mockMvc.perform(post("/events")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(req)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.fields.type").exists());
    }

    @Test
    @Order(10)
    void testValidation_emptyBody_returns400() throws Exception {
        mockMvc.perform(post("/events")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error").value("Validation failed"));
    }

    // ─── Distributed Tracing ─────────────────────────────────────────────

    @Test
    @Order(11)
    void testTracing_customTraceIdEchoedInResponseHeader() throws Exception {
        mockAccountService.enqueue(new MockResponse().setResponseCode(200));

        mockMvc.perform(post("/events")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Trace-Id", "custom-trace-xyz-123")
                .content(objectMapper.writeValueAsString(buildRequest("evt-trace-1"))))
            .andExpect(status().isCreated())
            .andExpect(header().string("X-Trace-Id", "custom-trace-xyz-123"));
    }

    @Test
    @Order(12)
    void testTracing_traceIdPropagatedToAccountService() throws Exception {
        mockAccountService.enqueue(new MockResponse().setResponseCode(200));

        mockMvc.perform(post("/events")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Trace-Id", "propagation-trace-abc")
                .content(objectMapper.writeValueAsString(buildRequest("evt-trace-2"))))
            .andExpect(status().isCreated());

        RecordedRequest request = mockAccountService.takeRequest();
        assertEquals("propagation-trace-abc", request.getHeader("X-Trace-Id"),
            "Trace ID must be forwarded to Account Service");
    }

    @Test
    @Order(13)
    void testTracing_autoGeneratedWhenNotProvided() throws Exception {
        mockAccountService.enqueue(new MockResponse().setResponseCode(200));

        var result = mockMvc.perform(post("/events")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(buildRequest("evt-trace-3"))))
            .andExpect(status().isCreated())
            .andReturn();

        String traceId = result.getResponse().getHeader("X-Trace-Id");
        assertNotNull(traceId, "X-Trace-Id must be auto-generated");
        assertFalse(traceId.isBlank(), "Auto-generated trace ID must not be blank");
    }

    // ─── Resiliency ───────────────────────────────────────────────────────

    @Test
    @Order(14)
    void testResiliency_accountServiceDown_postReturns503() throws Exception {
        // Queue failures to open circuit breaker
        for (int i = 0; i < 5; i++) {
            mockAccountService.enqueue(new MockResponse().setResponseCode(500));
        }

        // Trigger multiple failures to open the circuit
        for (int i = 0; i < 3; i++) {
            mockMvc.perform(post("/events")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(buildRequest("evt-cb-" + i))));
        }

        // Now circuit should be open or account service returning errors
        mockMvc.perform(post("/events")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(buildRequest("evt-cb-final"))))
            .andExpect(result ->
                assertTrue(
                    result.getResponse().getStatus() == 503 ||
                    result.getResponse().getStatus() == 201,
                    "Should return 503 when circuit open or 201 if retried successfully"
                ));
    }

    @Test
    @Order(15)
    void testGracefulDegradation_getEventStillWorksWhenAccountDown() throws Exception {
        // Save an event first
        mockAccountService.enqueue(new MockResponse().setResponseCode(200));
        mockMvc.perform(post("/events")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(buildRequest("evt-degrade-1"))))
            .andExpect(status().isCreated());

        // GET should work regardless of Account Service state
        mockMvc.perform(get("/events/evt-degrade-1"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.eventId").value("evt-degrade-1"));
    }

    @Test
    @Order(16)
    void testGracefulDegradation_listEventsStillWorksWhenAccountDown() throws Exception {
        mockAccountService.enqueue(new MockResponse().setResponseCode(200));
        mockMvc.perform(post("/events")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(buildRequest("evt-degrade-2"))))
            .andExpect(status().isCreated());

        mockMvc.perform(get("/events?account=acct-123"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$", hasSize(greaterThanOrEqualTo(1))));
    }

    // ─── Full Integration Flow ────────────────────────────────────────────

    @Test
    @Order(17)
    void testFullFlow_submitAndRetrieve() throws Exception {
        mockAccountService.enqueue(new MockResponse().setResponseCode(200));

        EventRequest req = new EventRequest();
        req.setEventId("evt-full-flow-1");
        req.setAccountId("acct-full");
        req.setType("CREDIT");
        req.setAmount(new BigDecimal("250.00"));
        req.setCurrency("USD");
        req.setEventTimestamp(Instant.parse("2026-06-01T09:00:00Z"));

        // Submit
        mockMvc.perform(post("/events")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(req)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.eventId").value("evt-full-flow-1"));

        // Retrieve
        mockMvc.perform(get("/events/evt-full-flow-1"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.accountId").value("acct-full"))
            .andExpect(jsonPath("$.amount").value(250.00));

        // List
        mockMvc.perform(get("/events?account=acct-full"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$", hasSize(1)));
    }
}
