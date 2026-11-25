package com.paymesh.payment;

import com.paymesh.ledger.entity.LedgerEntryType;
import com.paymesh.ledger.repository.LedgerEntryRepository;

import com.paymesh.payment.dto.CreatePaymentRequest;
import com.paymesh.payment.dto.PaymentResponse;
import com.paymesh.payment.entity.PaymentStatus;
import com.paymesh.payment.repository.PaymentTransactionRepository;
import com.paymesh.payment.service.PaymentSettlementService;
import com.paymesh.payment.util.PaymentRequestHasher;

import jakarta.validation.ConstraintViolationException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:5433/paymesh_test",
        "spring.jpa.hibernate.ddl-auto=validate"
})
class FinancialIntegrityIntegrationTest {

    @Autowired
    private PaymentSettlementService settlement;

    @Autowired
    private PaymentTransactionRepository payments;

    @Autowired
    private LedgerEntryRepository ledger;

    @Autowired
    private PaymentRequestHasher hasher;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private TransactionTemplate transactionTemplate;

    private UUID senderId;
    private UUID receiverId;

    @BeforeEach
    void setUp() {

        assertEquals(
                "paymesh_test",
                jdbc.queryForObject(
                        "SELECT current_database()",
                        String.class
                ),
                "Financial tests must use paymesh_test"
        );

        transactionTemplate =
                new TransactionTemplate(transactionManager);

        transactionTemplate.setIsolationLevel(
                TransactionDefinition.ISOLATION_READ_COMMITTED
        );

        transactionTemplate.setTimeout(15);

        senderId = createAccount(
                "Financial Test Sender",
                "1000.00"
        );

        receiverId = createAccount(
                "Financial Test Receiver",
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
                "finance-test-" + accountId + "@paymesh",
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

    private CreatePaymentRequest request(
            String amount) {

        return request(
                senderId,
                receiverId,
                amount
        );
    }

    private CreatePaymentRequest request(
            UUID sender,
            UUID receiver,
            String amount) {

        return new CreatePaymentRequest(
                UUID.randomUUID(),
                sender,
                receiver,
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

    private BigDecimal totalFunds() {

        return balance(senderId)
                .add(balance(receiverId));
    }

    private void assertMoney(
            String expected,
            BigDecimal actual) {

        assertNotNull(actual);

        assertEquals(
                0,
                new BigDecimal(expected)
                        .compareTo(actual)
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

    private long paymentCount() {

        return jdbc.queryForObject(
                """
                SELECT COUNT(*)
                FROM payment_transactions
                WHERE sender_account_id IN (?, ?)
                """,
                Long.class,
                senderId,
                receiverId
        );
    }

    private long ledgerCount() {

        return jdbc.queryForObject(
                """
                SELECT COUNT(*)
                FROM ledger_entries
                WHERE account_id IN (?, ?)
                """,
                Long.class,
                senderId,
                receiverId
        );
    }

    private void assertPristineState() {

        assertBalances("1000.00", "500.00");

        assertMoney("1500.00", totalFunds());

        assertEquals(0L, version(senderId));
        assertEquals(0L, version(receiverId));

        assertEquals(0L, paymentCount());
        assertEquals(0L, ledgerCount());
    }

    private void assertPosting(
            PaymentResponse response,
            String debitBefore,
            String debitAfter,
            String creditBefore,
            String creditAfter) {

        assertEquals(
                PaymentStatus.SETTLED,
                response.status()
        );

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

        assertEquals(
                response.senderAccountId(),
                debit.getAccountId()
        );

        assertEquals(
                response.receiverAccountId(),
                credit.getAccountId()
        );

        assertEquals(
                0,
                response.amount()
                        .compareTo(debit.getAmount())
        );

        assertEquals(
                0,
                response.amount()
                        .compareTo(credit.getAmount())
        );

        assertEquals("INR", debit.getCurrency());
        assertEquals("INR", credit.getCurrency());

        assertMoney(
                debitBefore,
                debit.getBalanceBefore()
        );

        assertMoney(
                debitAfter,
                debit.getBalanceAfter()
        );

        assertMoney(
                creditBefore,
                credit.getBalanceBefore()
        );

        assertMoney(
                creditAfter,
                credit.getBalanceAfter()
        );

        assertEquals(
                0,
                credit.getAmount()
                        .subtract(debit.getAmount())
                        .signum()
        );
    }

    // T01: Transfer entire available balance.

    @Test
    void shouldAllowExactBalanceTransfer() {

        var response = settlement.settle(
                request("1000.00")
        );

        assertBalances("0.00", "1500.00");

        assertMoney("1500.00", totalFunds());

        assertPosting(
                response,
                "1000.00",
                "0.00",
                "500.00",
                "1500.00"
        );

        assertEquals(1L, paymentCount());
        assertEquals(2L, ledgerCount());

        assertEquals(1L, version(senderId));
        assertEquals(1L, version(receiverId));
    }

    // T02: Minimum supported monetary unit.

    @Test
    void shouldSettleOnePaisaExactly() {

        var response = settlement.settle(
                request("0.01")
        );

        assertBalances("999.99", "500.01");

        assertMoney("1500.00", totalFunds());

        assertPosting(
                response,
                "1000.00",
                "999.99",
                "500.00",
                "500.01"
        );
    }

    // T03: Maximum supported receiver balance.

    @Test
    void shouldAllowExactMaximumReceiverBalance() {

        jdbc.update(
                """
                UPDATE accounts
                SET balance = ?
                WHERE account_id = ?
                """,
                new BigDecimal(
                        "99999999999999999.98"
                ),
                receiverId
        );

        BigDecimal fundsBefore = totalFunds();

        var response = settlement.settle(
                request("0.01")
        );

        assertBalances(
                "999.99",
                "99999999999999999.99"
        );

        assertEquals(
                0,
                fundsBefore.compareTo(totalFunds())
        );

        assertPosting(
                response,
                "1000.00",
                "999.99",
                "99999999999999999.98",
                "99999999999999999.99"
        );
    }

    // T04: Multiple payments in both directions.

    @Test
    void shouldReconcileSequentialBidirectionalPayments() {

        var first = settlement.settle(
                request("200.00")
        );

        assertPosting(
                first,
                "1000.00",
                "800.00",
                "500.00",
                "700.00"
        );

        var second = settlement.settle(
                request(
                        receiverId,
                        senderId,
                        "50.00"
                )
        );

        assertPosting(
                second,
                "700.00",
                "650.00",
                "800.00",
                "850.00"
        );

        var third = settlement.settle(
                request("100.00")
        );

        assertPosting(
                third,
                "850.00",
                "750.00",
                "650.00",
                "750.00"
        );

        assertBalances("750.00", "750.00");

        assertMoney("1500.00", totalFunds());

        assertEquals(3L, paymentCount());
        assertEquals(6L, ledgerCount());

        assertEquals(3L, version(senderId));
        assertEquals(3L, version(receiverId));
    }

    // T05: A finalized rejection remains stable
    // even when funds later become sufficient.

    @Test
    void shouldPreserveRejectedOutcomeAfterReceivingFunds() {

        var original = request("1100.00");

        var rejected = settlement.settle(original);

        assertEquals(
                PaymentStatus.REJECTED,
                rejected.status()
        );

        assertEquals(
                "INSUFFICIENT_FUNDS",
                rejected.rejectionCode()
        );

        var incoming = settlement.settle(
                request(
                        receiverId,
                        senderId,
                        "200.00"
                )
        );

        assertEquals(
                PaymentStatus.SETTLED,
                incoming.status()
        );

        assertBalances("1200.00", "300.00");

        // Sender now has enough money.
        // The original payment must still be rejected.

        var replay = settlement.settle(original);

        assertEquals(
                rejected.transactionId(),
                replay.transactionId()
        );

        assertEquals(
                PaymentStatus.REJECTED,
                replay.status()
        );

        assertEquals(
                "INSUFFICIENT_FUNDS",
                replay.rejectionCode()
        );

        assertEquals(
                0L,
                ledger.countByTransactionId(
                        rejected.transactionId()
                )
        );

        assertBalances("1200.00", "300.00");

        assertMoney("1500.00", totalFunds());

        assertEquals(2L, paymentCount());
        assertEquals(2L, ledgerCount());

        assertEquals(1L, version(senderId));
        assertEquals(1L, version(receiverId));
    }

    // T06: Closed account cannot receive payment.

    @Test
    void shouldRejectClosedReceiver() {

        jdbc.update(
                """
                UPDATE accounts
                SET status = 'CLOSED'
                WHERE account_id = ?
                """,
                receiverId
        );

        var response = settlement.settle(
                request("250.00")
        );

        assertEquals(
                PaymentStatus.REJECTED,
                response.status()
        );

        assertEquals(
                "RECEIVER_NOT_ACTIVE",
                response.rejectionCode()
        );

        assertBalances("1000.00", "500.00");

        assertEquals(1L, paymentCount());
        assertEquals(0L, ledgerCount());

        assertEquals(0L, version(senderId));
        assertEquals(0L, version(receiverId));
    }

    // T07: Existing PENDING payment must not
    // be falsely settled or executed again.

    @Test
    void shouldNotExecuteExistingPendingPayment() {

        var original = request("250.00");

        UUID existingId = UUID.randomUUID();

        jdbc.update(
                """
                INSERT INTO payment_transactions (
                    transaction_id,
                    client_payment_id,
                    request_hash,
                    sender_account_id,
                    receiver_account_id,
                    amount
                )
                VALUES (?, ?, ?, ?, ?, ?)
                """,
                existingId,
                original.clientPaymentId(),
                hasher.hash(original),
                senderId,
                receiverId,
                original.amount()
        );

        var replay = settlement.settle(original);

        assertEquals(
                existingId,
                replay.transactionId()
        );

        assertEquals(
                PaymentStatus.PENDING,
                replay.status()
        );

        assertNull(replay.completedAt());

        assertEquals(
                PaymentStatus.PENDING,
                payments.findById(existingId)
                        .orElseThrow()
                        .getStatus()
        );

        assertBalances("1000.00", "500.00");

        assertEquals(1L, paymentCount());
        assertEquals(0L, ledgerCount());

        assertEquals(0L, version(senderId));
        assertEquals(0L, version(receiverId));
    }

    // T08: Service-level validation cannot
    // be bypassed by calling the service directly.

    @Test
    void shouldRejectInvalidDirectServiceRequests() {

        assertThrows(
                ConstraintViolationException.class,
                () -> settlement.settle(
                        request("0.00")
                )
        );

        assertThrows(
                ConstraintViolationException.class,
                () -> settlement.settle(
                        request("-10.00")
                )
        );

        assertThrows(
                ConstraintViolationException.class,
                () -> settlement.settle(
                        request("10.001")
                )
        );

        assertThrows(
                ConstraintViolationException.class,
                () -> settlement.settle(
                        new CreatePaymentRequest(
                                UUID.randomUUID(),
                                senderId,
                                receiverId,
                                new BigDecimal("100.00"),
                                "USD"
                        )
                )
        );

        assertPristineState();
    }

    // T09: Inject failure during receiver update.

    @Test
    void shouldRollbackOnReceiverUpdateFailure() {

        verifyInjectedFailure(
                "receiver",
                """
                BEFORE UPDATE OF balance
                ON public.accounts
                FOR EACH ROW
                WHEN (
                    NEW.account_id = '%s'::uuid
                    AND OLD.balance IS DISTINCT
                        FROM NEW.balance
                )
                """.formatted(receiverId)
        );
    }

    // T10: Inject failure during CREDIT ledger insert.

    @Test
    void shouldRollbackOnCreditLedgerFailure() {

        verifyInjectedFailure(
                "credit",
                """
                BEFORE INSERT
                ON public.ledger_entries
                FOR EACH ROW
                WHEN (
                    NEW.entry_type = 'CREDIT'
                    AND NEW.account_id = '%s'::uuid
                )
                """.formatted(receiverId)
        );
    }

    // T11: Inject failure during final status update.

    @Test
    void shouldRollbackOnPaymentFinalizationFailure() {

        verifyInjectedFailure(
                "final",
                """
                BEFORE UPDATE OF status
                ON public.payment_transactions
                FOR EACH ROW
                WHEN (
                    NEW.status = 'SETTLED'
                    AND NEW.sender_account_id = '%s'::uuid
                )
                """.formatted(senderId)
        );
    }

    /**
     * Creates a temporary fault-injection mechanism
     * inside an enclosing database transaction.
     *
     * PostgreSQL transactional DDL ensures that
     * the trigger and function are rolled back
     * together with the failed financial writes.
     */
    private void verifyInjectedFailure(
            String stage,
            String triggerDefinition) {

        var original = request("250.00");

        RuntimeException failure = assertThrows(
                RuntimeException.class,
                () -> transactionTemplate
                        .executeWithoutResult(status -> {

                            jdbc.execute(
                                    "SET LOCAL lock_timeout = '5s'"
                            );

                            installFaultFunction();

                            String triggerSql =
                                    """
                                    CREATE TRIGGER
                                        paymesh_test_fault_trigger
                                    %s
                                    EXECUTE FUNCTION
                                        public.paymesh_test_fault_guard(
                                            '%s',
                                            '%s',
                                            '%s'
                                        )
                                    """.formatted(
                                            triggerDefinition,
                                            stage,
                                            senderId,
                                            receiverId
                                    );

                            jdbc.execute(triggerSql);

                            settlement.settle(original);
                        })
        );

        assertTrue(
                containsFaultMarker(failure),
                "Expected the deliberate PostgreSQL fault: "
                        + failure
        );

        assertPristineState();

        assertFalse(
                payments
                    .existsBySenderAccountIdAndClientPaymentId(
                            senderId,
                            original.clientPaymentId()
                    )
        );

        // The fault-injection function and trigger
        // must disappear after rollback.

        assertFaultObjectsRemoved();

        // The original payment identity must
        // remain eligible for a legitimate retry.

        var retry = settlement.settle(original);

        assertPosting(
                retry,
                "1000.00",
                "750.00",
                "500.00",
                "750.00"
        );

        assertBalances("750.00", "750.00");

        assertMoney("1500.00", totalFunds());

        assertEquals(1L, paymentCount());
        assertEquals(2L, ledgerCount());

        assertEquals(1L, version(senderId));
        assertEquals(1L, version(receiverId));
    }

    private void installFaultFunction() {

        jdbc.execute(
                """
                CREATE FUNCTION
                    public.paymesh_test_fault_guard()
                RETURNS trigger
                LANGUAGE plpgsql
                AS $$
                DECLARE
                    sender_balance NUMERIC;
                    receiver_balance NUMERIC;
                    posting_count BIGINT;
                BEGIN

                    IF current_database()
                        <> 'paymesh_test' THEN

                        RAISE EXCEPTION
                            'Fault injection outside test database';
                    END IF;

                    SELECT balance
                    INTO sender_balance
                    FROM accounts
                    WHERE account_id =
                        TG_ARGV[1]::uuid;

                    IF sender_balance
                        IS DISTINCT FROM 750.00 THEN

                        RAISE EXCEPTION
                            'Unexpected sender balance before fault';
                    END IF;

                    IF TG_ARGV[0] IN (
                        'credit', 'final'
                    ) THEN

                        SELECT balance
                        INTO receiver_balance
                        FROM accounts
                        WHERE account_id =
                            TG_ARGV[2]::uuid;

                        IF receiver_balance
                            IS DISTINCT FROM 750.00 THEN

                            RAISE EXCEPTION
                                'Unexpected receiver balance before fault';
                        END IF;

                    END IF;

                    IF TG_ARGV[0] = 'final' THEN

                        SELECT COUNT(*)
                        INTO posting_count
                        FROM ledger_entries
                        WHERE transaction_id =
                            NEW.transaction_id;

                        IF posting_count <> 2 THEN

                            RAISE EXCEPTION
                                'Expected two ledger postings before fault';

                        END IF;

                    END IF;

                    RAISE EXCEPTION USING
                        ERRCODE = '23514',
                        MESSAGE =
                            'PAYMESH_TEST_INJECTED_FAILURE';

                END;
                $$
                """
        );
    }

    private boolean containsFaultMarker(
            Throwable failure) {

        Throwable current = failure;

        while (current != null) {

            if (current instanceof SQLException sql) {

                SQLException candidate = sql;

                while (candidate != null) {

                    if ("23514".equals(
                            candidate.getSQLState()
                        )
                        && candidate.getMessage() != null
                        && candidate.getMessage().contains(
                            "PAYMESH_TEST_INJECTED_FAILURE"
                        )) {

                        return true;
                    }

                    candidate =
                            candidate.getNextException();
                }
            }

            current = current.getCause();
        }

        return false;
    }

    private void assertFaultObjectsRemoved() {

        Boolean functionRemoved = jdbc.queryForObject(
                """
                SELECT to_regprocedure(
                    'public.paymesh_test_fault_guard()'
                ) IS NULL
                """,
                Boolean.class
        );

        assertEquals(
                Boolean.TRUE,
                functionRemoved
        );

        Long triggerCount = jdbc.queryForObject(
                """
                SELECT COUNT(*)
                FROM pg_trigger
                WHERE tgname =
                    'paymesh_test_fault_trigger'
                  AND NOT tgisinternal
                """,
                Long.class
        );

        assertEquals(
                0L,
                triggerCount.longValue()
        );
    }
}