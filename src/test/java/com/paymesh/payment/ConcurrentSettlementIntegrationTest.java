package com.paymesh.payment;

import com.paymesh.payment.dto.CreatePaymentRequest;
import com.paymesh.payment.dto.PaymentResponse;
import com.paymesh.payment.entity.PaymentStatus;
import com.paymesh.payment.exception.IdempotencyConflictException;
import com.paymesh.payment.repository.PaymentTransactionRepository;
import com.paymesh.payment.service.PaymentSettlementService;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:5433/paymesh_test",
        "spring.jpa.hibernate.ddl-auto=validate"
})
@Execution(ExecutionMode.SAME_THREAD)
class ConcurrentSettlementIntegrationTest {

    private static final int MAX_WORKERS = 12;

    @Autowired
    private PaymentSettlementService settlement;

    @Autowired
    private PaymentTransactionRepository payments;

    @Autowired
    private JdbcTemplate jdbc;

    private final List<UUID> fixtureIds =
            new ArrayList<>();

    private UUID alice;
    private UUID bob;
    private UUID carol;
    private UUID dave;

    private record Attempt(
            CreatePaymentRequest request,
            PaymentResponse response,
            boolean conflict
    ) {
    }

    private record AccountState(
            BigDecimal balance,
            long version
    ) {
    }

    @BeforeEach
    void setUp() {

        assertEquals(
                "paymesh_test",
                jdbc.queryForObject(
                        "SELECT current_database()",
                        String.class
                ),
                "Concurrency tests must use paymesh_test"
        );

        fixtureIds.clear();

        alice = createAccount("Alice", "1000.00");

        bob = createAccount("Bob", "500.00");

        carol = createAccount("Carol", "1000.00");

        dave = createAccount("Dave", "500.00");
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
                "concurrent-test-" + accountId + "@paymesh",
                holderName,
                new BigDecimal(balance)
        );

        fixtureIds.add(accountId);

        return accountId;
    }

    @AfterEach
    void cleanUp() {

        // Remove only records belonging to test fixtures.

        for (UUID id : fixtureIds) {

            jdbc.update(
                    """
                    DELETE FROM ledger_entries
                    WHERE transaction_id IN (
                        SELECT transaction_id
                        FROM payment_transactions
                        WHERE sender_account_id = ?
                           OR receiver_account_id = ?
                    )
                    """,
                    id,
                    id
            );
        }

        for (UUID id : fixtureIds) {

            jdbc.update(
                    """
                    DELETE FROM payment_transactions
                    WHERE sender_account_id = ?
                       OR receiver_account_id = ?
                    """,
                    id,
                    id
            );
        }

        for (UUID id : fixtureIds) {

            jdbc.update(
                    "DELETE FROM accounts WHERE account_id = ?",
                    id
            );
        }

        fixtureIds.clear();
    }

    private CreatePaymentRequest request(
            UUID sender,
            UUID receiver,
            String amount) {

        return request(
                UUID.randomUUID(),
                sender,
                receiver,
                amount
        );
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

    /**
     * Executes payment requests concurrently.
     *
     * Every invocation enters the Spring-managed
     * settlement service from a separate worker.
     */
    private List<Attempt> runConcurrent(
            List<CreatePaymentRequest> requests)
            throws Exception {

        List<CreatePaymentRequest> shuffled =
                new ArrayList<>(requests);

        Collections.shuffle(
                shuffled,
                new Random(42)
        );

        int workers = Math.min(
                MAX_WORKERS,
                shuffled.size()
        );

        ExecutorService executor =
                Executors.newFixedThreadPool(workers);

        CountDownLatch ready =
                new CountDownLatch(workers);

        CountDownLatch start =
                new CountDownLatch(1);

        List<Future<Attempt>> futures =
                new ArrayList<>();

        try {

            for (var request : shuffled) {

                futures.add(
                        executor.submit(() -> {

                            ready.countDown();

                            if (!start.await(
                                    10,
                                    TimeUnit.SECONDS)) {

                                throw new IllegalStateException(
                                        "Start gate timed out"
                                );
                            }

                            try {

                                PaymentResponse response =
                                        settlement.settle(request);

                                return new Attempt(
                                        request,
                                        response,
                                        false
                                );

                            } catch (
                                    IdempotencyConflictException ex) {

                                return new Attempt(
                                        request,
                                        null,
                                        true
                                );
                            }
                        })
                );
            }

            assertTrue(
                    ready.await(
                            10,
                            TimeUnit.SECONDS
                    ),
                    "Worker threads did not become ready"
            );

            start.countDown();

            long deadline =
                    System.nanoTime()
                    + TimeUnit.SECONDS.toNanos(60);

            List<Attempt> results =
                    new ArrayList<>();

            for (Future<Attempt> future : futures) {

                long remaining =
                        deadline - System.nanoTime();

                if (remaining <= 0) {

                    throw new TimeoutException(
                            "Concurrent workload timed out"
                    );
                }

                results.add(
                        future.get(
                                remaining,
                                TimeUnit.NANOSECONDS
                        )
                );
            }

            return results;

        } finally {

            start.countDown();

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            45,
                            TimeUnit.SECONDS
                    ),
                    "Worker threads did not terminate"
            );
        }
    }

    private void assertMoney(
            BigDecimal expected,
            BigDecimal actual) {

        assertNotNull(actual);

        assertEquals(
                0,
                expected.compareTo(actual),
                "Expected " + expected
                        + ", actual " + actual
        );
    }

    private AccountState accountState(UUID id) {

        return jdbc.queryForObject(
                """
                SELECT balance, version
                FROM accounts
                WHERE account_id = ?
                """,
                (rs, rowNum) ->
                        new AccountState(
                                rs.getBigDecimal("balance"),
                                rs.getLong("version")
                        ),
                id
        );
    }

    private long scopedCount(String sql) {

        Long result = jdbc.queryForObject(
                sql,
                Long.class,
                fixtureIds.toArray()
        );

        return Objects.requireNonNull(result);
    }

    /**
     * Reconcile the current account balance with
     * the signed sum of its ledger entries.
     */
    private void assertAccount(
            UUID accountId,
            String openingBalance,
            String expectedBalance) {

        AccountState state = accountState(accountId);

        assertNotNull(state);

        assertMoney(
                new BigDecimal(expectedBalance),
                state.balance()
        );

        BigDecimal movement = jdbc.queryForObject(
                """
                SELECT COALESCE(
                    SUM(
                        CASE
                            WHEN entry_type = 'CREDIT'
                            THEN amount
                            ELSE -amount
                        END
                    ),
                    0
                )
                FROM ledger_entries
                WHERE account_id = ?
                """,
                BigDecimal.class,
                accountId
        );

        assertMoney(
                new BigDecimal(openingBalance)
                        .add(movement),
                state.balance()
        );

        Long postingCount = jdbc.queryForObject(
                """
                SELECT COUNT(*)
                FROM ledger_entries
                WHERE account_id = ?
                """,
                Long.class,
                accountId
        );

        assertEquals(
                postingCount.longValue(),
                state.version(),
                "Account version must match committed postings"
        );

        assertTrue(
                state.balance().signum() >= 0,
                "Negative account balance detected"
        );
    }

    private void assertFinalBalances(
            String aliceBalance,
            String bobBalance,
            String carolBalance,
            String daveBalance) {

        assertAccount(
                alice,
                "1000.00",
                aliceBalance
        );

        assertAccount(
                bob,
                "500.00",
                bobBalance
        );

        assertAccount(
                carol,
                "1000.00",
                carolBalance
        );

        assertAccount(
                dave,
                "500.00",
                daveBalance
        );

        BigDecimal total = BigDecimal.ZERO;

        for (UUID id : fixtureIds) {

            total = total.add(
                    accountState(id).balance()
            );
        }

        assertMoney(
                new BigDecimal("3000.00"),
                total
        );
    }

    /**
     * Independently verifies returned payment
     * outcomes against persisted database records.
     */
    private void assertAudit(
            List<Attempt> results,
            long expectedSettled,
            long expectedRejected,
            long expectedConflicts) {

        long conflicts = results.stream()
                .filter(Attempt::conflict)
                .count();

        assertEquals(
                expectedConflicts,
                conflicts
        );

        Map<UUID, PaymentStatus> outcomes =
                new HashMap<>();

        for (Attempt attempt : results) {

            var request = attempt.request();

            var stored = payments
                    .findBySenderAccountIdAndClientPaymentId(
                            request.senderAccountId(),
                            request.clientPaymentId()
                    )
                    .orElseThrow();

            if (attempt.conflict()) {

                assertNull(attempt.response());

                boolean differentAmount =
                        request.amount().compareTo(
                                stored.getAmount()
                        ) != 0;

                boolean differentReceiver =
                        !request.receiverAccountId()
                                .equals(
                                    stored.getReceiverAccountId()
                                );

                assertTrue(
                        differentAmount || differentReceiver,
                        "Unexpected idempotency conflict"
                );

                continue;
            }

            PaymentResponse response =
                    attempt.response();

            assertNotNull(response);

            assertEquals(
                    stored.getTransactionId(),
                    response.transactionId()
            );

            assertEquals(
                    stored.getStatus(),
                    response.status()
            );

            assertEquals(
                    stored.getRejectionCode(),
                    response.rejectionCode()
            );

            assertEquals(
                    request.clientPaymentId(),
                    response.clientPaymentId()
            );

            assertEquals(
                    request.senderAccountId(),
                    response.senderAccountId()
            );

            assertEquals(
                    request.receiverAccountId(),
                    response.receiverAccountId()
            );

            assertMoney(
                    request.amount(),
                    response.amount()
            );

            assertMoney(
                    stored.getAmount(),
                    response.amount()
            );

            assertEquals(
                    request.currency(),
                    stored.getCurrency()
            );

            assertNotNull(
                    stored.getCompletedAt()
            );

            assertNotEquals(
                    PaymentStatus.PENDING,
                    response.status()
            );

            if (response.status()
                    == PaymentStatus.REJECTED) {

                assertEquals(
                        "INSUFFICIENT_FUNDS",
                        response.rejectionCode()
                );
            }

            PaymentStatus previous =
                    outcomes.putIfAbsent(
                            response.transactionId(),
                            response.status()
                    );

            if (previous != null) {

                assertEquals(
                        previous,
                        response.status()
                );
            }
        }

        long settled = outcomes.values()
                .stream()
                .filter(s -> s == PaymentStatus.SETTLED)
                .count();

        long rejected = outcomes.values()
                .stream()
                .filter(s -> s == PaymentStatus.REJECTED)
                .count();

        assertEquals(expectedSettled, settled);

        assertEquals(expectedRejected, rejected);

        assertEquals(
                expectedSettled + expectedRejected,
                outcomes.size()
        );

        // Independently count database transactions.

        assertEquals(
                expectedSettled + expectedRejected,
                scopedCount(
                        """
                        SELECT COUNT(*)
                        FROM payment_transactions
                        WHERE sender_account_id
                            IN (?, ?, ?, ?)
                        """
                )
        );

        // Exactly two postings per settled payment.

        assertEquals(
                expectedSettled * 2,
                scopedCount(
                        """
                        SELECT COUNT(*)
                        FROM ledger_entries
                        WHERE account_id
                            IN (?, ?, ?, ?)
                        """
                )
        );

        // Detect missing, extra, mismatched or
        // incorrect ledger entries per transaction.

        long invalidPayments = scopedCount(
                """
                SELECT COUNT(*)
                FROM (
                    SELECT p.transaction_id
                    FROM payment_transactions p
                    LEFT JOIN ledger_entries l
                        ON l.transaction_id =
                           p.transaction_id
                    WHERE p.sender_account_id
                        IN (?, ?, ?, ?)
                    GROUP BY
                        p.transaction_id,
                        p.status,
                        p.sender_account_id,
                        p.receiver_account_id,
                        p.amount,
                        p.currency
                    HAVING NOT (
                        (
                            p.status = 'SETTLED'
                            AND COUNT(l.ledger_entry_id) = 2
                            AND COUNT(*) FILTER (
                                WHERE l.entry_type = 'DEBIT'
                                  AND l.account_id =
                                      p.sender_account_id
                                  AND l.amount = p.amount
                                  AND l.currency = p.currency
                            ) = 1
                            AND COUNT(*) FILTER (
                                WHERE l.entry_type = 'CREDIT'
                                  AND l.account_id =
                                      p.receiver_account_id
                                  AND l.amount = p.amount
                                  AND l.currency = p.currency
                            ) = 1
                        )
                        OR
                        (
                            p.status = 'REJECTED'
                            AND COUNT(l.ledger_entry_id) = 0
                        )
                    )
                ) invalid
                """
        );

        assertEquals(
                0L,
                invalidPayments,
                "Invalid payment-ledger relationship"
        );

        BigDecimal netMovement =
                jdbc.queryForObject(
                        """
                        SELECT COALESCE(
                            SUM(
                                CASE
                                    WHEN entry_type = 'CREDIT'
                                    THEN amount
                                    ELSE -amount
                                END
                            ),
                            0
                        )
                        FROM ledger_entries
                        WHERE account_id
                            IN (?, ?, ?, ?)
                        """,
                        BigDecimal.class,
                        fixtureIds.toArray()
                );

        assertMoney(
                BigDecimal.ZERO,
                netMovement
        );
    }

    // T01: All distinct affordable payments settle.

    @Test
    void shouldSettleAllConcurrentAffordablePayments()
            throws Exception {

        List<CreatePaymentRequest> requests =
                new ArrayList<>();

        for (int i = 0; i < 30; i++) {

            requests.add(
                    request(
                            alice,
                            bob,
                            "10.00"
                    )
            );
        }

        var results = runConcurrent(requests);

        assertAudit(results, 30, 0, 0);

        assertFinalBalances(
                "700.00",
                "800.00",
                "1000.00",
                "500.00"
        );
    }

    // T02: Competing payments cannot overdraw
    // the sender's available balance.

    @Test
    void shouldRejectUnaffordableConcurrentPayments()
            throws Exception {

        List<CreatePaymentRequest> requests =
                new ArrayList<>();

        for (int i = 0; i < 30; i++) {

            requests.add(
                    request(
                            alice,
                            bob,
                            "100.00"
                    )
            );
        }

        var results = runConcurrent(requests);

        assertAudit(results, 10, 20, 0);

        assertFinalBalances(
                "0.00",
                "1500.00",
                "1000.00",
                "500.00"
        );
    }

    // T03: Forty identical requests must
    // execute only one financial transfer.

    @Test
    void shouldPreventConcurrentDuplicateDebits()
            throws Exception {

        var original = request(
                alice,
                bob,
                "25.00"
        );

        List<CreatePaymentRequest> requests =
                Collections.nCopies(
                        40,
                        original
                );

        var results = runConcurrent(requests);

        assertAudit(results, 1, 0, 0);

        assertFinalBalances(
                "975.00",
                "525.00",
                "1000.00",
                "500.00"
        );
    }

    // T04: Same payment identity with two
    // conflicting monetary amounts.

    @Test
    void shouldResolveConcurrentConflictingRequests()
            throws Exception {

        UUID clientId = UUID.randomUUID();

        List<CreatePaymentRequest> requests =
                new ArrayList<>();

        for (int i = 0; i < 10; i++) {

            requests.add(
                    request(
                            clientId,
                            alice,
                            bob,
                            "25.00"
                    )
            );

            requests.add(
                    request(
                            clientId,
                            alice,
                            bob,
                            "40.00"
                    )
            );
        }

        var results = runConcurrent(requests);

        assertAudit(results, 1, 0, 10);

        var winningPayment = payments
                .findBySenderAccountIdAndClientPaymentId(
                        alice,
                        clientId
                )
                .orElseThrow();

        BigDecimal winningAmount =
                winningPayment.getAmount();

        assertTrue(
                winningAmount.compareTo(
                        new BigDecimal("25.00")
                ) == 0
                ||
                winningAmount.compareTo(
                        new BigDecimal("40.00")
                ) == 0
        );

        assertFinalBalances(
                new BigDecimal("1000.00")
                        .subtract(winningAmount)
                        .toPlainString(),
                new BigDecimal("500.00")
                        .add(winningAmount)
                        .toPlainString(),
                "1000.00",
                "500.00"
        );
    }

    // T05: Opposite-direction concurrent transfers
    // must follow consistent account lock ordering.

    @Test
    void shouldSettleConcurrentBidirectionalTransfers()
            throws Exception {

        List<CreatePaymentRequest> requests =
                new ArrayList<>();

        for (int i = 0; i < 20; i++) {

            requests.add(
                    request(
                            alice,
                            bob,
                            "10.00"
                    )
            );

            requests.add(
                    request(
                            bob,
                            alice,
                            "5.00"
                    )
            );
        }

        var results = runConcurrent(requests);

        assertAudit(results, 40, 0, 0);

        assertFinalBalances(
                "900.00",
                "600.00",
                "1000.00",
                "500.00"
        );
    }

    // T06: Unrelated account pairs can settle
    // their respective payment workloads.

    @Test
    void shouldSettleIndependentAccountPairs()
            throws Exception {

        List<CreatePaymentRequest> requests =
                new ArrayList<>();

        for (int i = 0; i < 20; i++) {

            requests.add(
                    request(
                            alice,
                            bob,
                            "10.00"
                    )
            );

            requests.add(
                    request(
                            carol,
                            dave,
                            "10.00"
                    )
            );
        }

        var results = runConcurrent(requests);

        assertAudit(results, 40, 0, 0);

        assertFinalBalances(
                "800.00",
                "700.00",
                "800.00",
                "700.00"
        );
    }

    // T07: Twenty distinct logical payments,
    // each submitted three times.

    @Test
    void shouldHandleMixedPaymentsAndDuplicateRetries()
            throws Exception {

        List<CreatePaymentRequest> requests =
                new ArrayList<>();

        for (int i = 0; i < 20; i++) {

            var original = request(
                    alice,
                    bob,
                    "10.00"
            );

            requests.add(original);

            requests.add(original);

            requests.add(original);
        }

        var results = runConcurrent(requests);

        assertAudit(results, 20, 0, 0);

        assertFinalBalances(
                "800.00",
                "700.00",
                "1000.00",
                "500.00"
        );
    }
}