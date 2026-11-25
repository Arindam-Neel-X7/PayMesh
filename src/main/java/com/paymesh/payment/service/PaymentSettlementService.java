package com.paymesh.payment.service;

import com.paymesh.account.service.LockedAccounts;

import com.paymesh.ledger.entity.LedgerEntry;
import com.paymesh.ledger.entity.LedgerEntryType;
import com.paymesh.ledger.repository.LedgerEntryRepository;

import com.paymesh.payment.dto.CreatePaymentRequest;
import com.paymesh.payment.dto.PaymentResponse;
import com.paymesh.payment.entity.PaymentTransaction;
import com.paymesh.payment.repository.PaymentTransactionRepository;

import jakarta.persistence.EntityManager;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
public class PaymentSettlementService {

    private static final BigDecimal MAX_BALANCE =
            new BigDecimal("99999999999999999.99");

    private final PaymentIdempotencyService idempotency;

    private final PaymentTransactionRepository payments;

    private final LedgerEntryRepository ledger;

    private final JdbcTemplate jdbc;

    private final EntityManager entityManager;

    private final Validator validator;

    public PaymentSettlementService(
            PaymentIdempotencyService idempotency,
            PaymentTransactionRepository payments,
            LedgerEntryRepository ledger,
            JdbcTemplate jdbc,
            EntityManager entityManager,
            Validator validator) {

        this.idempotency = idempotency;
        this.payments = payments;
        this.ledger = ledger;
        this.jdbc = jdbc;
        this.entityManager = entityManager;
        this.validator = validator;
    }

    private record AccountSnapshot(
            UUID accountId,
            BigDecimal balance,
            String status,
            long version
    ) {
    }

    /**
     * Executes a payment within one database transaction.
     *
     * The caller must perform authorization before invoking
     * this method.
     *
     * Account entities must not be loaded or modified
     * before the account locking operation.
     */
    @Transactional(
            isolation = Isolation.READ_COMMITTED,
            timeout = 15
    )
    public PaymentResponse settle(
            CreatePaymentRequest request) {

        validateRequest(request);

        // STEP 1: Resolve durable payment identity.

        var resolution = idempotency.resolve(request);

        // Existing payment: never execute another transfer.

        if (resolution instanceof
                PaymentIdempotencyService.Replay replay) {

            return toResponse(replay.payment());
        }

        // STEP 2: Obtain newly registered payment.
        // Both account locks are already held.

        var created =
                (PaymentIdempotencyService.NewPayment)
                        resolution;

        PaymentTransaction payment =
                created.payment();

        LockedAccounts lockedAccounts =
                created.lockedAccounts();

        AccountSnapshot sender = readAccount(
                payment.getSenderAccountId()
        );

        AccountSnapshot receiver = readAccount(
                payment.getReceiverAccountId()
        );

        BigDecimal amount = payment.getAmount();

        // STEP 3: Validate account states.

        if (!"ACTIVE".equals(sender.status())) {

            return reject(
                    payment,
                    "SENDER_NOT_ACTIVE"
            );
        }

        if (!"ACTIVE".equals(receiver.status())) {

            return reject(
                    payment,
                    "RECEIVER_NOT_ACTIVE"
            );
        }

        // STEP 4: Validate available funds.

        if (sender.balance().compareTo(amount) < 0) {

            return reject(
                    payment,
                    "INSUFFICIENT_FUNDS"
            );
        }

        // STEP 5: Calculate new balances.

        BigDecimal senderBalanceAfter =
                sender.balance().subtract(amount);

        BigDecimal receiverBalanceAfter =
                receiver.balance().add(amount);

        if (receiverBalanceAfter.compareTo(
                MAX_BALANCE) > 0) {

            return reject(
                    payment,
                    "BALANCE_LIMIT_EXCEEDED"
            );
        }

        // STEP 6: Update both account balances.
        // Existing PostgreSQL row locks remain held.

        updateBalance(
                sender,
                senderBalanceAfter
        );

        updateBalance(
                receiver,
                receiverBalanceAfter
        );

        // Synchronize the managed JPA account entities
        // after the JDBC balance updates.

        entityManager.refresh(
                lockedAccounts.sender()
        );

        entityManager.refresh(
                lockedAccounts.receiver()
        );

        // STEP 7: Create the double-entry ledger.

        LedgerEntry debit = new LedgerEntry(
                payment.getTransactionId(),
                sender.accountId(),
                LedgerEntryType.DEBIT,
                amount,
                sender.balance(),
                senderBalanceAfter
        );

        LedgerEntry credit = new LedgerEntry(
                payment.getTransactionId(),
                receiver.accountId(),
                LedgerEntryType.CREDIT,
                amount,
                receiver.balance(),
                receiverBalanceAfter
        );

        ledger.saveAllAndFlush(
                List.of(debit, credit)
        );

        // STEP 8: Finalize the payment only after
        // both balance updates and ledger inserts succeed.

        payment.markSettled();

        payments.saveAndFlush(payment);

        // Spring commits the transaction when the
        // outermost transactional boundary completes.

        return toResponse(payment);
    }

    private void validateRequest(
            CreatePaymentRequest request) {

        Objects.requireNonNull(
                request,
                "Payment request is required"
        );

        var violations = validator.validate(request);

        if (!violations.isEmpty()) {

            throw new ConstraintViolationException(
                    violations
            );
        }
    }

    private AccountSnapshot readAccount(
            UUID accountId) {

        return Objects.requireNonNull(
                jdbc.queryForObject(
                        """
                        SELECT account_id,
                               balance,
                               status,
                               version
                        FROM accounts
                        WHERE account_id = ?
                        """,
                        (rs, rowNum) ->
                                new AccountSnapshot(
                                        rs.getObject(
                                                "account_id",
                                                UUID.class
                                        ),
                                        rs.getBigDecimal(
                                                "balance"
                                        ),
                                        rs.getString(
                                                "status"
                                        ),
                                        rs.getLong(
                                                "version"
                                        )
                                ),
                        accountId
                )
        );
    }

    private void updateBalance(
            AccountSnapshot account,
            BigDecimal newBalance) {

        if (newBalance.signum() < 0 ||
                newBalance.compareTo(MAX_BALANCE) > 0) {

            throw new IllegalStateException(
                    "Invalid resulting account balance"
            );
        }

        int updatedRows = jdbc.update(
                """
                UPDATE accounts
                SET balance = ?,
                    version = version + 1,
                    updated_at = GREATEST(
                        updated_at,
                        clock_timestamp()
                    )
                WHERE account_id = ?
                  AND version = ?
                  AND status = 'ACTIVE'
                """,
                newBalance,
                account.accountId(),
                account.version()
        );

        if (updatedRows != 1) {

            throw new IllegalStateException(
                    "Account balance update failed: "
                            + account.accountId()
            );
        }
    }

    private PaymentResponse reject(
            PaymentTransaction payment,
            String rejectionCode) {

        payment.markRejected(rejectionCode);

        payments.saveAndFlush(payment);

        return toResponse(payment);
    }

    private PaymentResponse toResponse(
            PaymentTransaction payment) {

        return new PaymentResponse(
                payment.getTransactionId(),
                payment.getClientPaymentId(),
                payment.getSenderAccountId(),
                payment.getReceiverAccountId(),
                payment.getAmount(),
                payment.getCurrency(),
                payment.getStatus(),
                payment.getRejectionCode(),
                payment.getCreatedAt(),
                payment.getUpdatedAt(),
                payment.getCompletedAt()
        );
    }
}