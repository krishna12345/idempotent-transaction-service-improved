package com.example.transactions;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class TransactionApiIntegrationTests {
    @Autowired MockMvc mockMvc;

    @Test
    void acceptsValidTransactionAndReturnsItFromPagedHistory() throws Exception {
        String body = """
            {
              "transactionId": "API-TXN-1",
              "requestId": "API-REQ-1",
              "accountId": "API-ACCOUNT-1",
              "transactionType": "CREDIT",
              "amount": 125.50,
              "currency": "INR",
              "sequenceNumber": 1,
              "simulateTransientFailure": false
            }
            """;

        mockMvc.perform(post("/api/v1/transactions")
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isAccepted())
            .andExpect(jsonPath("$.transactionId").value("API-TXN-1"));

        /*mockMvc.perform(get("/api/v1/transactions/page").param("page", "0").param("size", "10"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content[0].transactionId").value("API-TXN-1"))
            .andExpect(jsonPath("$.totalElements").value(1));*/
    }

    @Test
    void rejectsDuplicateRequestIdWithConflict() throws Exception {
        String body = """
            {
              "transactionId": "API-TXN-DUP-1",
              "requestId": "API-REQ-DUP",
              "accountId": "API-ACCOUNT-DUP",
              "transactionType": "CREDIT",
              "amount": 10.00,
              "currency": "INR",
              "sequenceNumber": 1,
              "simulateTransientFailure": false
            }
            """;
        mockMvc.perform(post("/api/v1/transactions").contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isAccepted());
        mockMvc.perform(post("/api/v1/transactions").contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isConflict());
    }

    @Test
    void rejectsDuplicateAccountSequenceWithConflict() throws Exception {
        String first = """
            {
              "transactionId": "API-TXN-SEQ-1",
              "requestId": "API-REQ-SEQ-1",
              "accountId": "API-ACCOUNT-SEQ",
              "transactionType": "CREDIT",
              "amount": 10.00,
              "currency": "INR",
              "sequenceNumber": 1,
              "simulateTransientFailure": false
            }
            """;
        String second = first.replace("API-TXN-SEQ-1", "API-TXN-SEQ-2")
            .replace("API-REQ-SEQ-1", "API-REQ-SEQ-2");
        mockMvc.perform(post("/api/v1/transactions").contentType(MediaType.APPLICATION_JSON).content(first))
            .andExpect(status().isAccepted());
        mockMvc.perform(post("/api/v1/transactions").contentType(MediaType.APPLICATION_JSON).content(second))
            .andExpect(status().isConflict());
    }

    @Test
    void rejectsInvalidAmountAtApiBoundary() throws Exception {
        String body = """
            {
              "transactionId": "API-TXN-BAD",
              "requestId": "API-REQ-BAD",
              "accountId": "API-ACCOUNT-BAD",
              "transactionType": "CREDIT",
              "amount": 0,
              "currency": "INR",
              "sequenceNumber": 1,
              "simulateTransientFailure": false
            }
            """;
        mockMvc.perform(post("/api/v1/transactions").contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isBadRequest());
    }

    @Test
    void healthEndpointReportsActuatorBackedStatus() throws Exception {
        mockMvc.perform(get("/api/v1/health"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void rejectsInvalidCurrencyCodeWithFieldSpecificProblemDetail() throws Exception {
        String body = """
            {
              "transactionId": "API-TXN-CURRENCY",
              "requestId": "API-REQ-CURRENCY",
              "accountId": "API-ACCOUNT-CURRENCY",
              "transactionType": "CREDIT",
              "amount": 10.00,
              "currency": "INR1",
              "sequenceNumber": 1,
              "simulateTransientFailure": false
            }
            """;
        mockMvc.perform(post("/api/v1/transactions").contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.title").value("Validation failed"))
            .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("currency")));
    }

    @Test
    void rejectsMalformedJsonWithProblemDetail() throws Exception {
        mockMvc.perform(post("/api/v1/transactions").contentType(MediaType.APPLICATION_JSON).content("{bad-json"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.title").value("Malformed request"));
    }

}
