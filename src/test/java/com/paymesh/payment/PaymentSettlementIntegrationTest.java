package com.paymesh.payment;

import com.paymesh.ledger.entity.LedgerEntryType;
import com.paymesh.ledger.repository.LedgerEntryRepository;

import com.paymesh.payment.dto.CreatePaymentRequest;
import com.paymesh.payment.dto.PaymentResponse;
import com.paymesh.payment.entity.PaymentStatus;
import com.paymesh.payment.exception.IdempotencyConflictException;
import com.paymesh.payment.repository.PaymentTransactionRepository;
import com.paymesh.payment.service.PaymentSettlementService;

import jakarta.persistence.EntityNotFoundException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:5433/paymesh_test",
        "spring.jpa.hibernate.ddl-auto=validate"
})
class PaymentSettlementIntegrationTest {

    @Autowired
    private PaymentSettlementService settlement;

    @Autowired
    private PaymentTransactionRepository payments;

    @Autowired
    private LedgerEntryRepository ledger;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private UUID senderId;

    private UUID receiverId;

    private TransactionTemplate transactionTemplate;

    @BeforeEach
    void setUp() {

        assertEquals(
                "paymesh_test",
                jdbc.queryForObject(
                        "SELECT current_database()",
                        String.class
                ),
                "Settlement tests must use paymesh_test"
        );

        transactionTemplate =
                new TransactionTemplate(transactionManager);

        transactionTemplate.setIsolationLevel(
                TransactionDefinition.ISOLATION_READ_COMMITTED
        );

        transactionTemplate.setTimeout(15);

        senderId = createAccount(
                "Settlement Sender",
                "1000.00"
        );

        receiverId = createAccount(
                "Settlement Receiver",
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
                "settle-test-" + accountId + "@paymesh",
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

    private CreatePaymentRequest request(String amount) {

        return new CreatePaymentRequest(
                UUID.randomUUID(),
                senderId,
                receiverId,
                new BigDecimal(amount),
                "INR"
        );
    }

    private BigDecimal balance(UUID accountId) {

        return jdbc.queryForObject(
                """
                SELECT balance
                FROM accounts
                WHERE account_id = ?
                """,
                BigDecimal.class,
                accountId
        );
    }

    private long version(UUID accountId) {

        return jdbc.queryForObject(
                """
                SELECT version
                FROM accounts
                WHERE account_id = ?
                """,
                Long.class,
                accountId
        );
    }

    private void assertMoney(
            String expected,
            BigDecimal actual) {

        assertNotNull(actual);

        assertEquals(
                0,
                new BigDecimal(expected).compareTo(actual)
        );
    }

    private void assertBalances(
            String senderBalance,
            String receiverBalance) {

        assertMoney(
                senderBalance,
                balance(senderId)
        );

        assertMoney(
                receiverBalance,
                balance(receiverId)
        );
    }

    private void assertUnchangedAccounts() {

        assertBalances("1000.00", "500.00");

        assertEquals(0L, version(senderId));
        assertEquals(0L, version(receiverId));
    }

    private void assertRejected(
            PaymentResponse response,
            String rejectionCode) {

        assertEquals(
                PaymentStatus.REJECTED,
                response.status()
        );

        assertEquals(
                rejectionCode,
                response.rejectionCode()
        );

        assertNotNull(response.completedAt());

        assertEquals(
                0L,
                ledger.countByTransactionId(
                        response.transactionId()
                )
        );

        var stored = payments.findById(
                response.transactionId()
        ).orElseThrow();

        assertEquals(
                PaymentStatus.REJECTED,
                stored.getStatus()
        );

        assertEquals(
                rejectionCode,
                stored.getRejectionCode()
        );
    }

    private void assertNoPayment(
            CreatePaymentRequest request) {

        assertFalse(
                payments.existsBySenderAccountIdAndClientPaymentId(
                        request.senderAccountId(),
                        request.clientPaymentId()
                )
        );

        Long count = jdbc.queryForObject(
                """
                SELECT COUNT(*)
                FROM ledger_entries
                WHERE account_id IN (?, ?)
                """,
                Long.class,
                senderId,
                receiverId
        );

        assertEquals(0L, count.longValue());
    }

    // T01: Successful settlement.

    @Test
    void shouldSettlePaymentAndConserveFunds() {

        BigDecimal fundsBefore =
                balance(senderId).add(balance(receiverId));

        var response = settlement.settle(
                request("250.00")
        );

        assertEquals(
                PaymentStatus.SETTLED,
                response.status()
        );

        assertNull(response.rejectionCode());
        assertNotNull(response.completedAt());

        assertBalances("750.00", "750.00");

        assertEquals(1L, version(senderId));
        assertEquals(1L, version(receiverId));

        assertEquals(
                2L,
                ledger.countByTransactionId(
                        response.transactionId()
                )
        );

        var debit = ledger
                .findByTransactionIdAndEntryType(
                        response.transactionId(),
                        LedgerEntryType.DEBIT
                )
                .orElseThrow();

        var credit = ledger
                .findByTransactionIdAndEntryType(
                        response.transactionId(),
                        LedgerEntryType.CREDIT
                )
                .orElseThrow();

        assertEquals(senderId, debit.getAccountId());

        assertEquals(receiverId, credit.getAccountId());

        assertMoney("250.00", debit.getAmount());
        assertMoney("250.00", credit.getAmount());

        assertMoney("1000.00", debit.getBalanceBefore());
        assertMoney("750.00", debit.getBalanceAfter());

        assertMoney("500.00", credit.getBalanceBefore());
        assertMoney("750.00", credit.getBalanceAfter());

        BigDecimal fundsAfter =
                balance(senderId).add(balance(receiverId));

        assertEquals(
                0,
                fundsBefore.compareTo(fundsAfter)
        );

        assertEquals(
                0,
                credit.getAmount()
                        .subtract(debit.getAmount())
                        .signum()
        );

        var stored = payments.findById(
                response.transactionId()
        ).orElseThrow();

        assertEquals(
                PaymentStatus.SETTLED,
                stored.getStatus()
        );
    }

    // T02: Idempotent replay.

    @Test
    void shouldNotDebitAgainForDuplicatePayment() {

        var original = request("250.00");

        var first = settlement.settle(original);

        var replay = settlement.settle(
                new CreatePaymentRequest(
                        original.clientPaymentId(),
                        senderId,
                        receiverId,
                        new BigDecimal("250"),
                        "INR"
                )
        );

        assertEquals(
                first.transactionId(),
                replay.transactionId()
        );

        assertEquals(
                PaymentStatus.SETTLED,
                replay.status()
        );

        assertBalances("750.00", "750.00");

        assertEquals(1L, version(senderId));
        assertEquals(1L, version(receiverId));

        assertEquals(
                2L,
                ledger.countByTransactionId(
                        first.transactionId()
                )
        );
    }

    // T03: Insufficient funds.

    @Test
    void shouldRejectInsufficientFunds() {

        var original = request("1000.01");

        var response = settlement.settle(original);

        assertRejected(
                response,
                "INSUFFICIENT_FUNDS"
        );

        assertUnchangedAccounts();

        // Rejected payments are also replayable.

        var replay = settlement.settle(original);

        assertEquals(
                response.transactionId(),
                replay.transactionId()
        );

        assertRejected(
                replay,
                "INSUFFICIENT_FUNDS"
        );

        assertUnchangedAccounts();
    }

    // T04: Suspended sender.

    @Test
    void shouldRejectSuspendedSender() {

        jdbc.update(
                """
                UPDATE accounts
                SET status = 'SUSPENDED'
                WHERE account_id = ?
                """,
                senderId
        );

        var response = settlement.settle(
                request("250.00")
        );

        assertRejected(
                response,
                "SENDER_NOT_ACTIVE"
        );

        assertUnchangedAccounts();
    }

    // T05: Suspended receiver.

    @Test
    void shouldRejectSuspendedReceiver() {

        jdbc.update(
                """
                UPDATE accounts
                SET status = 'SUSPENDED'
                WHERE account_id = ?
                """,
                receiverId
        );

        var response = settlement.settle(
                request("250.00")
        );

        assertRejected(
                response,
                "RECEIVER_NOT_ACTIVE"
        );

        assertUnchangedAccounts();
    }

    // T06: Database precision overflow.

    @Test
    void shouldRejectReceiverBalanceOverflow() {

        String maximumBalance =
                "99999999999999999.99";

        jdbc.update(
                """
                UPDATE accounts
                SET balance = ?
                WHERE account_id = ?
                """,
                new BigDecimal(maximumBalance),
                receiverId
        );

        var response = settlement.settle(
                request("0.01")
        );

        assertRejected(
                response,
                "BALANCE_LIMIT_EXCEEDED"
        );

        assertBalances(
                "1000.00",
                maximumBalance
        );

        assertEquals(0L, version(senderId));
        assertEquals(0L, version(receiverId));
    }

    // T07: Modified duplicate.

    @Test
    void shouldRejectConflictingPaymentRetry() {

        var original = request("250.00");

        var first = settlement.settle(original);

        var modified = new CreatePaymentRequest(
                original.clientPaymentId(),
                senderId,
                receiverId,
                new BigDecimal("300.00"),
                "INR"
        );

        assertThrows(
                IdempotencyConflictException.class,
                () -> settlement.settle(modified)
        );

        assertBalances("750.00", "750.00");

        assertEquals(1L, version(senderId));
        assertEquals(1L, version(receiverId));

        assertEquals(
                2L,
                ledger.countByTransactionId(
                        first.transactionId()
                )
        );
    }

    // T08: Self-transfer prevention.

    @Test
    void shouldRejectSelfTransfer() {

        var invalid = new CreatePaymentRequest(
                UUID.randomUUID(),
                senderId,
                senderId,
                new BigDecimal("250.00"),
                "INR"
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> settlement.settle(invalid)
        );

        assertUnchangedAccounts();

        assertNoPayment(invalid);
    }

    // T09: Missing account.

    @Test
    void shouldRejectNonexistentReceiver() {

        var invalid = new CreatePaymentRequest(
                UUID.randomUUID(),
                senderId,
                UUID.randomUUID(),
                new BigDecimal("250.00"),
                "INR"
        );

        assertThrows(
                EntityNotFoundException.class,
                () -> settlement.settle(invalid)
        );

        assertUnchangedAccounts();

        assertNoPayment(invalid);
    }

    // T10: Forced rollback after complete financial writes.

    @Test
    void shouldRollbackAllFinancialChangesOnFailure() {

        var original = request("250.00");

        var error = assertThrows(
                IllegalStateException.class,
                () -> transactionTemplate.executeWithoutResult(
                        status -> {

                            var response =
                                    settlement.settle(original);

                            assertEquals(
                                    PaymentStatus.SETTLED,
                                    response.status()
                            );

                            assertBalances(
                                    "750.00",
                                    "750.00"
                            );

                            assertEquals(
                                    2L,
                                    ledger.countByTransactionId(
                                            response.transactionId()
                                    )
                            );

                            throw new IllegalStateException(
                                    "SIMULATED_FAILURE"
                            );
                        }
                )
        );

        assertEquals(
                "SIMULATED_FAILURE",
                error.getMessage()
        );

        assertUnchangedAccounts();

        assertNoPayment(original);

        // The same payment identity remains retryable.

        var retry = settlement.settle(original);

        assertEquals(
                PaymentStatus.SETTLED,
                retry.status()
        );

        assertBalances("750.00", "750.00");

        assertEquals(
                2L,
                ledger.countByTransactionId(
                        retry.transactionId()
                )
        );
    }

    // T11: Real database constraint failure
    // must roll back the enclosing transaction.

    @Test
    void shouldRollbackWhenDatabaseConstraintFails() {

        var original = request("250.00");

        assertThrows(
                DataIntegrityViolationException.class,
                () -> transactionTemplate.executeWithoutResult(
                        status -> {

                            var response =
                                    settlement.settle(original);

                            assertEquals(
                                    PaymentStatus.SETTLED,
                                    response.status()
                            );

                            assertBalances(
                                    "750.00",
                                    "750.00"
                            );

                            // Deliberately attempt a duplicate
                            // ledger entry inside the same
                            // database transaction.

                            jdbc.update(
                                    """
                                    INSERT INTO ledger_entries (
                                        transaction_id,
                                        account_id,
                                        entry_type,
                                        amount,
                                        currency,
                                        balance_before,
                                        balance_after
                                    )
                                    SELECT transaction_id,
                                           account_id,
                                           entry_type,
                                           amount,
                                           currency,
                                           balance_before,
                                           balance_after
                                    FROM ledger_entries
                                    WHERE transaction_id = ?
                                      AND entry_type = 'DEBIT'
                                    """,
                                    response.transactionId()
                            );
                        }
                )
        );

        assertUnchangedAccounts();

        assertNoPayment(original);
    }
}