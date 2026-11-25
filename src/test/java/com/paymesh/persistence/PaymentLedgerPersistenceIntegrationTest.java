package com.paymesh.persistence;

import com.paymesh.payment.entity.PaymentTransaction;
import com.paymesh.payment.entity.PaymentStatus;
import com.paymesh.payment.repository.PaymentTransactionRepository;

import com.paymesh.ledger.entity.LedgerEntry;
import com.paymesh.ledger.entity.LedgerEntryType;
import com.paymesh.ledger.repository.LedgerEntryRepository;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:5433/paymesh_test",
        "spring.jpa.hibernate.ddl-auto=validate"
})
@Transactional
class PaymentLedgerPersistenceIntegrationTest {

    @Autowired
    private PaymentTransactionRepository payments;

    @Autowired
    private LedgerEntryRepository ledger;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EntityManager entityManager;

    private UUID senderId;
    private UUID receiverId;

    private static final BigDecimal AMOUNT =
            new BigDecimal("100.00");

    private static final String REQUEST_HASH =
            "a".repeat(64);

    @BeforeEach
    void setUp() {

        String databaseName = jdbc.queryForObject(
                "SELECT current_database()",
                String.class
        );

        assertEquals(
                "paymesh_test",
                databaseName,
                "Persistence tests must use paymesh_test"
        );

        senderId = createAccount(
                "Sender",
                new BigDecimal("5000.00")
        );

        receiverId = createAccount(
                "Receiver",
                new BigDecimal("1000.00")
        );
    }

    private UUID createAccount(
            String holderName,
            BigDecimal balance) {

        UUID accountId = UUID.randomUUID();

        String vpa = "test-"
                + accountId
                + "@paymesh";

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
                vpa,
                holderName,
                balance
        );

        return accountId;
    }

    private PaymentTransaction createPayment(
            UUID clientPaymentId,
            UUID sender,
            UUID receiver) {

        PaymentTransaction payment =
                new PaymentTransaction(
                        clientPaymentId,
                        REQUEST_HASH,
                        sender,
                        receiver,
                        AMOUNT
                );

        return payments.saveAndFlush(payment);
    }

    // T01: Pending payment persistence

    @Test
    void shouldPersistAndRetrievePendingPayment() {

        UUID clientId = UUID.randomUUID();

        PaymentTransaction payment =
                createPayment(
                        clientId,
                        senderId,
                        receiverId
                );

        UUID transactionId =
                payment.getTransactionId();

        assertNotNull(transactionId);

        entityManager.clear();

        PaymentTransaction stored = payments
                .findById(transactionId)
                .orElseThrow();

        assertEquals(
                PaymentStatus.PENDING,
                stored.getStatus()
        );

        assertEquals(
                clientId,
                stored.getClientPaymentId()
        );

        assertEquals(
                senderId,
                stored.getSenderAccountId()
        );

        assertEquals(
                receiverId,
                stored.getReceiverAccountId()
        );

        assertEquals(
                REQUEST_HASH,
                stored.getRequestHash()
        );

        assertEquals(
                0,
                AMOUNT.compareTo(stored.getAmount())
        );

        assertEquals("INR", stored.getCurrency());

        assertNotNull(stored.getCreatedAt());
        assertNotNull(stored.getUpdatedAt());
        assertNull(stored.getCompletedAt());
        assertNull(stored.getRejectionCode());

        assertTrue(
                payments
                    .existsBySenderAccountIdAndClientPaymentId(
                            senderId,
                            clientId
                    )
        );

        assertEquals(
                transactionId,
                payments
                    .findBySenderAccountIdAndClientPaymentId(
                            senderId,
                            clientId
                    )
                    .orElseThrow()
                    .getTransactionId()
        );
    }

    // T02: Settled payment with double-entry ledger

    @Test
    void shouldPersistSettledPaymentWithTwoLedgerEntries() {

        PaymentTransaction payment =
                createPayment(
                        UUID.randomUUID(),
                        senderId,
                        receiverId
                );

        UUID transactionId =
                payment.getTransactionId();

        LedgerEntry debit = new LedgerEntry(
                transactionId,
                senderId,
                LedgerEntryType.DEBIT,
                AMOUNT,
                new BigDecimal("5000.00"),
                new BigDecimal("4900.00")
        );

        LedgerEntry credit = new LedgerEntry(
                transactionId,
                receiverId,
                LedgerEntryType.CREDIT,
                AMOUNT,
                new BigDecimal("1000.00"),
                new BigDecimal("1100.00")
        );

        ledger.saveAllAndFlush(
                List.of(debit, credit)
        );

        payment.markSettled();

        payments.saveAndFlush(payment);

        entityManager.clear();

        PaymentTransaction stored = payments
                .findById(transactionId)
                .orElseThrow();

        assertEquals(
                PaymentStatus.SETTLED,
                stored.getStatus()
        );

        assertNotNull(stored.getCompletedAt());
        assertNull(stored.getRejectionCode());

        assertEquals(
                2L,
                ledger.countByTransactionId(transactionId)
        );

        List<LedgerEntry> entries =
                ledger.findAllByTransactionId(
                        transactionId
                );

        assertEquals(2, entries.size());

        LedgerEntry storedDebit = ledger
                .findByTransactionIdAndEntryType(
                        transactionId,
                        LedgerEntryType.DEBIT
                )
                .orElseThrow();

        LedgerEntry storedCredit = ledger
                .findByTransactionIdAndEntryType(
                        transactionId,
                        LedgerEntryType.CREDIT
                )
                .orElseThrow();

        assertEquals(
                senderId,
                storedDebit.getAccountId()
        );

        assertEquals(
                receiverId,
                storedCredit.getAccountId()
        );

        assertEquals(
                0,
                storedDebit.getAmount()
                        .compareTo(storedCredit.getAmount())
        );

        assertEquals(
                0,
                new BigDecimal("4900.00")
                        .compareTo(storedDebit.getBalanceAfter())
        );

        assertEquals(
                0,
                new BigDecimal("1100.00")
                        .compareTo(storedCredit.getBalanceAfter())
        );

        BigDecimal netMovement =
                storedCredit.getAmount()
                        .subtract(storedDebit.getAmount());

        assertEquals(0, netMovement.signum());
    }

    // T03: Rejected payment without ledger entries

    @Test
    void shouldPersistRejectedPaymentWithoutLedgerEntries() {

        PaymentTransaction payment =
                createPayment(
                        UUID.randomUUID(),
                        senderId,
                        receiverId
                );

        UUID transactionId =
                payment.getTransactionId();

        payment.markRejected("INSUFFICIENT_FUNDS");

        payments.saveAndFlush(payment);

        entityManager.clear();

        PaymentTransaction stored = payments
                .findById(transactionId)
                .orElseThrow();

        assertEquals(
                PaymentStatus.REJECTED,
                stored.getStatus()
        );

        assertEquals(
                "INSUFFICIENT_FUNDS",
                stored.getRejectionCode()
        );

        assertNotNull(stored.getCompletedAt());

        assertEquals(
                0L,
                ledger.countByTransactionId(transactionId)
        );
    }

    // T04: Duplicate payment identity rejection

    @Test
    void shouldRejectDuplicateClientPaymentIdForSameSender() {

        UUID clientId = UUID.randomUUID();

        createPayment(
                clientId,
                senderId,
                receiverId
        );

        PaymentTransaction duplicate =
                new PaymentTransaction(
                        clientId,
                        REQUEST_HASH,
                        senderId,
                        receiverId,
                        AMOUNT
                );

        assertThrows(
                DataIntegrityViolationException.class,
                () -> payments.saveAndFlush(duplicate)
        );
    }

    // T05: Sender-scoped idempotency

    @Test
    void shouldAllowSameClientPaymentIdForDifferentSenders() {

        UUID clientId = UUID.randomUUID();

        PaymentTransaction first =
                createPayment(
                        clientId,
                        senderId,
                        receiverId
                );

        PaymentTransaction second =
                createPayment(
                        clientId,
                        receiverId,
                        senderId
                );

        assertNotNull(first.getTransactionId());
        assertNotNull(second.getTransactionId());

        assertNotEquals(
                first.getTransactionId(),
                second.getTransactionId()
        );

        assertTrue(
                payments
                    .existsBySenderAccountIdAndClientPaymentId(
                            senderId,
                            clientId
                    )
        );

        assertTrue(
                payments
                    .existsBySenderAccountIdAndClientPaymentId(
                            receiverId,
                            clientId
                    )
        );
    }

    // T06: Duplicate ledger entry type rejection

    @Test
    void shouldRejectDuplicateDebitForSameTransaction() {

        PaymentTransaction payment =
                createPayment(
                        UUID.randomUUID(),
                        senderId,
                        receiverId
                );

        UUID transactionId =
                payment.getTransactionId();

        LedgerEntry firstDebit = new LedgerEntry(
                transactionId,
                senderId,
                LedgerEntryType.DEBIT,
                AMOUNT,
                new BigDecimal("5000.00"),
                new BigDecimal("4900.00")
        );

        ledger.saveAndFlush(firstDebit);

        LedgerEntry duplicateDebit = new LedgerEntry(
                transactionId,
                receiverId,
                LedgerEntryType.DEBIT,
                AMOUNT,
                new BigDecimal("1000.00"),
                new BigDecimal("900.00")
        );

        assertThrows(
                DataIntegrityViolationException.class,
                () -> ledger.saveAndFlush(duplicateDebit)
        );
    }
}