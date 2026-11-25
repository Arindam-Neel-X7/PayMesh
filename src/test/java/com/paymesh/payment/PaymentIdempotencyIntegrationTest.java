package com.paymesh.payment;

import com.paymesh.payment.dto.CreatePaymentRequest;
import com.paymesh.payment.entity.PaymentStatus;
import com.paymesh.payment.exception.IdempotencyConflictException;
import com.paymesh.payment.repository.PaymentTransactionRepository;
import com.paymesh.payment.service.PaymentIdempotencyService;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.UUID;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:5433/paymesh_test",
        "spring.jpa.hibernate.ddl-auto=validate"
})
class PaymentIdempotencyIntegrationTest {

    @Autowired
    private PaymentIdempotencyService idempotency;

    @Autowired
    private PaymentTransactionRepository payments;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private TransactionTemplate transactionTemplate;

    private UUID senderId;

    private UUID receiverId;

    @BeforeEach
    void setUp() {

        String databaseName = jdbc.queryForObject(
                "SELECT current_database()",
                String.class
        );

        assertEquals(
                "paymesh_test",
                databaseName,
                "Idempotency tests must use paymesh_test"
        );

        transactionTemplate =
                new TransactionTemplate(transactionManager);

        transactionTemplate.setIsolationLevel(
                TransactionDefinition.ISOLATION_READ_COMMITTED
        );

        transactionTemplate.setTimeout(10);

        senderId = createAccount("Idempotency Sender");

        receiverId = createAccount("Idempotency Receiver");
    }

    private UUID createAccount(String holderName) {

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
                VALUES (?, ?, ?, 0.00, 'INR', 'ACTIVE', 0)
                """,
                accountId,
                "idem-test-" + accountId + "@paymesh",
                holderName
        );

        return accountId;
    }

    @AfterEach
    void cleanUp() {

        if (senderId != null && receiverId != null) {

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

    private CreatePaymentRequest request(
            UUID clientId,
            UUID sender,
            UUID receiver,
            String amount) {

        return new CreatePaymentRequest(
                clientId,
                sender,
                receiver,
                new BigDecimal(amount),
                "INR"
        );
    }

    private CreatePaymentRequest defaultRequest() {

        return request(
                UUID.randomUUID(),
                senderId,
                receiverId,
                "250.00"
        );
    }

    /**
     * Finalize a new registration as a rejected fixture.
     *
     * Accounts have zero balance. No financial settlement
     * or ledger posting is performed in this test.
     */
    private PaymentIdempotencyService.Resolution
    resolveAndFinalize(CreatePaymentRequest request) {

        return transactionTemplate.execute(
                status -> {

                    var result = idempotency.resolve(request);

                    if (result instanceof
                            PaymentIdempotencyService.NewPayment created) {

                        created.payment().markRejected(
                                "INSUFFICIENT_FUNDS"
                        );
                    }

                    return result;
                }
        );
    }

    private long countRegistrations(
            UUID sender,
            UUID clientId) {

        return jdbc.queryForObject(
                """
                SELECT COUNT(*)
                FROM payment_transactions
                WHERE sender_account_id = ?
                  AND client_payment_id = ?
                """,
                Long.class,
                sender,
                clientId
        );
    }

    // T01: Existing transaction is mandatory.

    @Test
    void shouldRequireExistingTransaction() {

        assertThrows(
                IllegalTransactionStateException.class,
                () -> idempotency.resolve(defaultRequest())
        );
    }

    // T02: New payment registration.

    @Test
    void shouldRegisterNewPayment() {

        var request = defaultRequest();

        transactionTemplate.executeWithoutResult(
                status -> {

                    var result =
                            idempotency.resolve(request);

                    var created = assertInstanceOf(
                            PaymentIdempotencyService.NewPayment.class,
                            result
                    );

                    assertNotNull(
                            created.payment().getTransactionId()
                    );

                    assertEquals(
                            PaymentStatus.PENDING,
                            created.payment().getStatus()
                    );

                    assertNotNull(
                            created.lockedAccounts().sender()
                    );

                    assertNotNull(
                            created.lockedAccounts().receiver()
                    );

                    assertEquals(
                            request.clientPaymentId(),
                            created.payment().getClientPaymentId()
                    );

                    status.setRollbackOnly();
                }
        );
    }

    // T03: Durable replay across separate transactions.

    @Test
    void shouldReplayIdenticalPaymentAcrossTransactions() {

        var original = defaultRequest();

        var first = resolveAndFinalize(original);

        assertInstanceOf(
                PaymentIdempotencyService.NewPayment.class,
                first
        );

        var retry = request(
                original.clientPaymentId(),
                senderId,
                receiverId,
                "250"
        );

        var replay = resolveAndFinalize(retry);

        assertInstanceOf(
                PaymentIdempotencyService.Replay.class,
                replay
        );

        assertEquals(
                first.payment().getTransactionId(),
                replay.payment().getTransactionId()
        );

        assertEquals(
                PaymentStatus.REJECTED,
                replay.payment().getStatus()
        );

        assertEquals(
                "INSUFFICIENT_FUNDS",
                replay.payment().getRejectionCode()
        );

        assertEquals(
                1L,
                countRegistrations(
                        senderId,
                        original.clientPaymentId()
                )
        );
    }

    // T04: Same payment ID with modified amount.

    @Test
    void shouldRejectConflictingAmount() {

        var original = defaultRequest();

        resolveAndFinalize(original);

        var modified = request(
                original.clientPaymentId(),
                senderId,
                receiverId,
                "251.00"
        );

        var error = assertThrows(
                IdempotencyConflictException.class,
                () -> resolveAndFinalize(modified)
        );

        assertEquals(
                original.clientPaymentId(),
                error.getClientPaymentId()
        );

        assertEquals(
                1L,
                countRegistrations(
                        senderId,
                        original.clientPaymentId()
                )
        );
    }

    // T05: Same payment ID with modified receiver.

    @Test
    void shouldRejectConflictingReceiver() {

        var original = defaultRequest();

        resolveAndFinalize(original);

        var modified = request(
                original.clientPaymentId(),
                senderId,
                UUID.randomUUID(),
                "250.00"
        );

        assertThrows(
                IdempotencyConflictException.class,
                () -> resolveAndFinalize(modified)
        );

        assertEquals(
                1L,
                countRegistrations(
                        senderId,
                        original.clientPaymentId()
                )
        );
    }

    // T06: Payment identity is scoped to the sender.

    @Test
    void shouldAllowSameClientIdForDifferentSenders() {

        UUID clientId = UUID.randomUUID();

        var first = resolveAndFinalize(
                request(
                        clientId,
                        senderId,
                        receiverId,
                        "250.00"
                )
        );

        var second = resolveAndFinalize(
                request(
                        clientId,
                        receiverId,
                        senderId,
                        "250.00"
                )
        );

        assertInstanceOf(
                PaymentIdempotencyService.NewPayment.class,
                first
        );

        assertInstanceOf(
                PaymentIdempotencyService.NewPayment.class,
                second
        );

        assertNotEquals(
                first.payment().getTransactionId(),
                second.payment().getTransactionId()
        );

        assertEquals(
                1L,
                countRegistrations(senderId, clientId)
        );

        assertEquals(
                1L,
                countRegistrations(receiverId, clientId)
        );
    }

    // T07: A rolled-back registration can be retried.

    @Test
    void shouldAllowRetryAfterRollback() {

        var request = defaultRequest();

        transactionTemplate.executeWithoutResult(
                status -> {

                    var result =
                            idempotency.resolve(request);

                    assertInstanceOf(
                            PaymentIdempotencyService.NewPayment.class,
                            result
                    );

                    status.setRollbackOnly();
                }
        );

        assertFalse(
                payments.existsBySenderAccountIdAndClientPaymentId(
                        senderId,
                        request.clientPaymentId()
                )
        );

        var retry = resolveAndFinalize(request);

        assertInstanceOf(
                PaymentIdempotencyService.NewPayment.class,
                retry
        );

        assertEquals(
                1L,
                countRegistrations(
                        senderId,
                        request.clientPaymentId()
                )
        );
    }

    // T08: Concurrent duplicate payment registration.

    @Test
    void shouldRegisterConcurrentDuplicateOnlyOnce()
            throws Exception {

        var request = defaultRequest();

        CountDownLatch ready = new CountDownLatch(2);

        CountDownLatch start = new CountDownLatch(1);

        try (ExecutorService executor =
                     Executors.newFixedThreadPool(2)) {

            Future<PaymentIdempotencyService.Resolution> first =
                    executor.submit(
                            () -> {

                                ready.countDown();

                                if (!start.await(
                                        5, TimeUnit.SECONDS)) {

                                    throw new IllegalStateException(
                                            "Start signal timed out"
                                    );
                                }

                                return resolveAndFinalize(request);
                            }
                    );

            Future<PaymentIdempotencyService.Resolution> second =
                    executor.submit(
                            () -> {

                                ready.countDown();

                                if (!start.await(
                                        5, TimeUnit.SECONDS)) {

                                    throw new IllegalStateException(
                                            "Start signal timed out"
                                    );
                                }

                                return resolveAndFinalize(request);
                            }
                    );

            boolean workersReady =
                    ready.await(5, TimeUnit.SECONDS);

            start.countDown();

            assertTrue(workersReady);

            var firstResult =
                    first.get(15, TimeUnit.SECONDS);

            var secondResult =
                    second.get(15, TimeUnit.SECONDS);

            int newRegistrations = 0;

            if (firstResult instanceof
                    PaymentIdempotencyService.NewPayment) {

                newRegistrations++;
            }

            if (secondResult instanceof
                    PaymentIdempotencyService.NewPayment) {

                newRegistrations++;
            }

            assertEquals(1, newRegistrations);

            assertEquals(
                    firstResult.payment().getTransactionId(),
                    secondResult.payment().getTransactionId()
            );

            assertEquals(
                    PaymentStatus.REJECTED,
                    firstResult.payment().getStatus()
            );

            assertEquals(
                    PaymentStatus.REJECTED,
                    secondResult.payment().getStatus()
            );

            assertEquals(
                    1L,
                    countRegistrations(
                            senderId,
                            request.clientPaymentId()
                    )
            );
        }
    }

    // T09: Existing PENDING records must not
    // be registered again or falsely finalized.

    @Test
    void shouldReplayExistingPendingWithoutFinalizingIt() {

        var request = defaultRequest();

        // Deliberately commit a PENDING record
        // to simulate an incomplete historical fixture.

        var first = transactionTemplate.execute(
                status -> idempotency.resolve(request)
        );

        assertInstanceOf(
                PaymentIdempotencyService.NewPayment.class,
                first
        );

        var replay = resolveAndFinalize(request);

        assertInstanceOf(
                PaymentIdempotencyService.Replay.class,
                replay
        );

        assertEquals(
                PaymentStatus.PENDING,
                replay.payment().getStatus()
        );

        assertNull(
                replay.payment().getCompletedAt()
        );

        assertEquals(
                first.payment().getTransactionId(),
                replay.payment().getTransactionId()
        );

        assertEquals(
                1L,
                countRegistrations(
                        senderId,
                        request.clientPaymentId()
                )
        );
    }
}