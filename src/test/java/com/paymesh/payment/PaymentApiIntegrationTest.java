package com.paymesh.payment;

import com.paymesh.payment.controller.PaymentController;
import com.paymesh.payment.dto.CreatePaymentRequest;
import com.paymesh.payment.util.PaymentRequestHasher;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;

import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:5433/paymesh_test",
        "spring.jpa.hibernate.ddl-auto=validate",
        "paymesh.demo.payment-api-enabled=true"
})
class PaymentApiIntegrationTest {

    @Autowired
    private WebApplicationContext webContext;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PaymentRequestHasher hasher;

    private MockMvc mvc;

    private UUID senderId;

    private UUID receiverId;

    @BeforeEach
    void setUp() {

        assertEquals(
                "paymesh_test",
                jdbc.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        mvc = MockMvcBuilders
                .webAppContextSetup(webContext)
                .build();

        senderId = createAccount(
                "API Test Sender",
                "1000.00"
        );

        receiverId = createAccount(
                "API Test Receiver",
                "500.00"
        );
    }

    private UUID createAccount(
            String holderName,
            String balance) {

        UUID accountId = UUID.randomUUID();

        jdbc.update(
                """
                INSERT INTO accounts (
                    account_id,
                    vpa,
                    holder_name,
                    balance,
                    currency,
                    status,
                    version
                )
                VALUES (?, ?, ?, ?, 'INR', 'ACTIVE', 0)
                """,
                accountId,
                "api-test-" + accountId + "@paymesh",
                holderName,
                new BigDecimal(balance)
        );

        return accountId;
    }

    @AfterEach
    void cleanUp() {

        if (senderId != null && receiverId != null) {

            jdbc.update(
                    """
                    DELETE FROM ledger_entries
                    WHERE transaction_id IN (
                        SELECT transaction_id
                        FROM payment_transactions
                        WHERE sender_account_id IN (?, ?)
                           OR receiver_account_id IN (?, ?)
                    )
                    """,
                    senderId,
                    receiverId,
                    senderId,
                    receiverId
            );

            jdbc.update(
                    """
                    DELETE FROM payment_transactions
                    WHERE sender_account_id IN (?, ?)
                       OR receiver_account_id IN (?, ?)
                    """,
                    senderId,
                    receiverId,
                    senderId,
                    receiverId
            );
        }

        if (senderId != null) {

            jdbc.update(
                    "DELETE FROM accounts WHERE account_id = ?",
                    senderId
            );
        }

        if (receiverId != null) {

            jdbc.update(
                    "DELETE FROM accounts WHERE account_id = ?",
                    receiverId
            );
        }
    }

    private String body(
            UUID clientId,
            UUID sender,
            UUID receiver,
            String amount) {

        return """
                {
                    "clientPaymentId": "%s",
                    "senderAccountId": "%s",
                    "receiverAccountId": "%s",
                    "amount": %s,
                    "currency": "INR"
                }
                """.formatted(
                        clientId,
                        sender,
                        receiver,
                        amount
                );
    }

    private ResultActions submit(
            UUID clientId,
            UUID sender,
            UUID receiver,
            String amount) throws Exception {

        return mvc.perform(
                post("/api/payments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(
                                clientId,
                                sender,
                                receiver,
                                amount
                        ))
        );
    }

    private ResultActions submit(
            UUID clientId,
            String amount) throws Exception {

        return submit(
                clientId,
                senderId,
                receiverId,
                amount
        );
    }

    private UUID transactionId(UUID clientId) {

        return jdbc.queryForObject(
                """
                SELECT transaction_id
                FROM payment_transactions
                WHERE sender_account_id = ?
                  AND client_payment_id = ?
                """,
                UUID.class,
                senderId,
                clientId
        );
    }

    private long paymentCount(UUID clientId) {

        return jdbc.queryForObject(
                """
                SELECT COUNT(*)
                FROM payment_transactions
                WHERE sender_account_id = ?
                  AND client_payment_id = ?
                """,
                Long.class,
                senderId,
                clientId
        );
    }

    private long ledgerCount(UUID transactionId) {

        return jdbc.queryForObject(
                """
                SELECT COUNT(*)
                FROM ledger_entries
                WHERE transaction_id = ?
                """,
                Long.class,
                transactionId
        );
    }

    private void assertBalance(
            UUID accountId,
            String expected) {

        BigDecimal actual = jdbc.queryForObject(
                """
                SELECT balance
                FROM accounts
                WHERE account_id = ?
                """,
                BigDecimal.class,
                accountId
        );

        assertNotNull(actual);

        assertEquals(
                0,
                new BigDecimal(expected)
                        .compareTo(actual)
        );
    }

    private void assertUnchangedBalances() {

        assertBalance(senderId, "1000.00");
        assertBalance(receiverId, "500.00");
    }

    // T01: Payment settlement and retrieval.

    @Test
    void shouldSettleAndRetrievePayment()
            throws Exception {

        UUID clientId = UUID.randomUUID();

        submit(clientId, "250.00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status")
                        .value("SETTLED"))
                .andExpect(jsonPath("$.transactionId")
                        .exists());

        UUID id = transactionId(clientId);

        mvc.perform(get("/api/payments/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionId")
                        .value(id.toString()))
                .andExpect(jsonPath("$.status")
                        .value("SETTLED"));

        mvc.perform(
                get("/api/payments/{id}/ledger", id)
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()")
                        .value(2))
                .andExpect(jsonPath("$[0].entryType")
                        .value("DEBIT"))
                .andExpect(jsonPath("$[0].accountId")
                        .value(senderId.toString()))
                .andExpect(jsonPath("$[1].entryType")
                        .value("CREDIT"))
                .andExpect(jsonPath("$[1].accountId")
                        .value(receiverId.toString()));

        assertBalance(senderId, "750.00");
        assertBalance(receiverId, "750.00");

        assertEquals(2L, ledgerCount(id));
    }

    // T02: Duplicate payment replay.

    @Test
    void shouldReplayWithoutAdditionalDebit()
            throws Exception {

        UUID clientId = UUID.randomUUID();

        submit(clientId, "250.00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status")
                        .value("SETTLED"));

        UUID id = transactionId(clientId);

        submit(clientId, "250")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionId")
                        .value(id.toString()))
                .andExpect(jsonPath("$.status")
                        .value("SETTLED"));

        assertEquals(1L, paymentCount(clientId));

        assertEquals(2L, ledgerCount(id));

        assertBalance(senderId, "750.00");
        assertBalance(receiverId, "750.00");
    }

    // T03: Insufficient funds.

    @Test
    void shouldReturnRejectedBusinessOutcome()
            throws Exception {

        UUID clientId = UUID.randomUUID();

        submit(clientId, "1000.01")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status")
                        .value("REJECTED"))
                .andExpect(jsonPath("$.rejectionCode")
                        .value("INSUFFICIENT_FUNDS"));

        UUID id = transactionId(clientId);

        assertEquals(0L, ledgerCount(id));

        assertUnchangedBalances();
    }

    // T04: Conflicting payment identity.

    @Test
    void shouldReturnConflictForModifiedRetry()
            throws Exception {

        UUID clientId = UUID.randomUUID();

        submit(clientId, "250.00")
                .andExpect(status().isOk());

        submit(clientId, "300.00")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code")
                        .value("IDEMPOTENCY_CONFLICT"));

        assertEquals(1L, paymentCount(clientId));

        assertBalance(senderId, "750.00");
        assertBalance(receiverId, "750.00");
    }

    // T05: Invalid amount.

    @Test
    void shouldRejectInvalidAmount()
            throws Exception {

        UUID clientId = UUID.randomUUID();

        submit(clientId, "0.00")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code")
                        .value("VALIDATION_ERROR"));

        assertEquals(0L, paymentCount(clientId));

        assertUnchangedBalances();
    }

    // T06: Self-transfer.

    @Test
    void shouldRejectSelfTransfer()
            throws Exception {

        UUID clientId = UUID.randomUUID();

        submit(
                clientId,
                senderId,
                senderId,
                "250.00"
        )
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code")
                        .value("INVALID_REQUEST"));

        assertEquals(0L, paymentCount(clientId));

        assertUnchangedBalances();
    }

    // T07: Unknown receiver.

    @Test
    void shouldReturnNotFoundForUnknownReceiver()
            throws Exception {

        UUID clientId = UUID.randomUUID();

        submit(
                clientId,
                senderId,
                UUID.randomUUID(),
                "250.00"
        )
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code")
                        .value("NOT_FOUND"));

        assertEquals(0L, paymentCount(clientId));

        assertUnchangedBalances();
    }

    // T08: Missing transaction and account resources.

    @Test
    void shouldReturnNotFoundForMissingResources()
            throws Exception {

        UUID unknown = UUID.randomUUID();

        mvc.perform(
                get("/api/payments/{id}", unknown)
        ).andExpect(status().isNotFound());

        mvc.perform(
                get("/api/payments/{id}/ledger", unknown)
        ).andExpect(status().isNotFound());

        mvc.perform(
                get("/api/accounts/{id}/payments", unknown)
        ).andExpect(status().isNotFound());

        mvc.perform(
                get("/api/accounts/{id}/ledger", unknown)
        ).andExpect(status().isNotFound());
    }

    // T09: Account history and pagination.

    @Test
    void shouldReturnPaginatedAccountHistory()
            throws Exception {

        submit(UUID.randomUUID(), "100.00")
                .andExpect(status().isOk());

        submit(UUID.randomUUID(), "150.00")
                .andExpect(status().isOk());

        mvc.perform(
                get(
                        "/api/accounts/{id}/payments",
                        senderId
                )
                        .param("direction", "OUTGOING")
                        .param("page", "0")
                        .param("size", "1")
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()")
                        .value(1))
                .andExpect(jsonPath("$.totalElements")
                        .value(2))
                .andExpect(jsonPath("$.totalPages")
                        .value(2))
                .andExpect(jsonPath("$.page")
                        .value(0))
                .andExpect(jsonPath("$.last")
                        .value(false));

        mvc.perform(
                get(
                        "/api/accounts/{id}/payments",
                        receiverId
                )
                        .param("direction", "INCOMING")
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements")
                        .value(2));

        mvc.perform(
                get(
                        "/api/accounts/{id}/ledger",
                        senderId
                )
                        .param("size", "1")
                        .param("page", "1")
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements")
                        .value(2))
                .andExpect(jsonPath("$.content[0].entryType")
                        .value("DEBIT"))
                .andExpect(jsonPath("$.last")
                        .value(true));

        assertBalance(senderId, "750.00");
        assertBalance(receiverId, "750.00");
    }

    // T10: Invalid URL and pagination parameters.

    @Test
    void shouldRejectInvalidQueryParameters()
            throws Exception {

        mvc.perform(
                get("/api/accounts/{id}/payments", senderId)
                        .param("page", "-1")
        ).andExpect(status().isBadRequest());

        mvc.perform(
                get("/api/accounts/{id}/ledger", senderId)
                        .param("size", "101")
        ).andExpect(status().isBadRequest());

        mvc.perform(
                get("/api/accounts/{id}/payments", senderId)
                        .param("direction", "UNKNOWN")
        ).andExpect(status().isBadRequest());

        mvc.perform(
                get("/api/payments/not-a-uuid")
        ).andExpect(status().isBadRequest());
    }

    // T11: Malformed JSON request.

    @Test
    void shouldRejectMalformedJson()
            throws Exception {

        mvc.perform(
                post("/api/payments")
                        .contentType(
                                MediaType.APPLICATION_JSON
                        )
                        .content("{invalid-json")
        )
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code")
                        .value("MALFORMED_REQUEST"));

        assertUnchangedBalances();
    }

    // T12: Previously registered PENDING payment.

    @Test
    void shouldReturnAcceptedForPendingPayment()
            throws Exception {

        UUID clientId = UUID.randomUUID();

        var request = new CreatePaymentRequest(
                clientId,
                senderId,
                receiverId,
                new BigDecimal("250.00"),
                "INR"
        );

        jdbc.update(
                """
                INSERT INTO payment_transactions (
                    client_payment_id,
                    request_hash,
                    sender_account_id,
                    receiver_account_id,
                    amount
                )
                VALUES (?, ?, ?, ?, ?)
                """,
                clientId,
                hasher.hash(request),
                senderId,
                receiverId,
                new BigDecimal("250.00")
        );

        UUID id = transactionId(clientId);

        submit(clientId, "250.00")
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.transactionId")
                        .value(id.toString()))
                .andExpect(jsonPath("$.status")
                        .value("PENDING"));

        assertEquals(1L, paymentCount(clientId));

        assertEquals(0L, ledgerCount(id));

        assertUnchangedBalances();
    }

    // T13: Unauthenticated payment API is opt-in.

    @Test
    void shouldDisablePaymentControllerByDefault() {

        new ApplicationContextRunner()
                .withUserConfiguration(
                        PaymentController.class
                )
                .run(context -> {

                    assertNull(
                            context.getStartupFailure()
                    );

                    assertTrue(
                            context.getBeansOfType(
                                    PaymentController.class
                            ).isEmpty()
                    );
                });
    }
}