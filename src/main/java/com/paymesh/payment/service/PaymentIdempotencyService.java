package com.paymesh.payment.service;

import com.paymesh.account.service.AccountLockService;
import com.paymesh.account.service.LockedAccounts;

import com.paymesh.payment.dto.CreatePaymentRequest;
import com.paymesh.payment.entity.PaymentTransaction;
import com.paymesh.payment.exception.IdempotencyConflictException;
import com.paymesh.payment.repository.PaymentTransactionRepository;
import com.paymesh.payment.util.PaymentRequestHasher;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.Optional;

@Service
public class PaymentIdempotencyService {

    private final PaymentTransactionRepository payments;

    private final PaymentRequestHasher hasher;

    private final AccountLockService accountLockService;

    public PaymentIdempotencyService(
            PaymentTransactionRepository payments,
            PaymentRequestHasher hasher,
            AccountLockService accountLockService) {

        this.payments = payments;
        this.hasher = hasher;
        this.accountLockService = accountLockService;
    }

    /**
     * Represents the outcome of payment registration.
     */
    public sealed interface Resolution
            permits NewPayment, Replay {

        PaymentTransaction payment();
    }

    /**
     * New payment registered with account locks held.
     */
    public record NewPayment(
            PaymentTransaction payment,
            LockedAccounts lockedAccounts
    ) implements Resolution {
    }

    /**
     * Previously registered payment.
     *
     * A replay must not execute another debit or credit.
     */
    public record Replay(
            PaymentTransaction payment
    ) implements Resolution {
    }

    /**
     * Resolves a payment request within an existing
     * database transaction.
     *
     * The caller must use READ COMMITTED isolation
     * and perform authorization before invoking
     * this method.
     *
     * New payments must be finalized by the settlement
     * service within the same enclosing transaction.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Resolution resolve(
            CreatePaymentRequest request) {

        Objects.requireNonNull(
                request,
                "Payment request is required"
        );

        String requestHash = hasher.hash(request);

        if (request.senderAccountId().equals(
                request.receiverAccountId())) {

            throw new IllegalArgumentException(
                    "Sender and receiver must be different"
            );
        }

        // Fast path for previously registered payments.

        Optional<PaymentTransaction> existing =
                findExisting(request);

        if (existing.isPresent()) {

            return resolveExisting(
                    existing.get(),
                    requestHash
            );
        }

        // Acquire both account locks in deterministic order.

        LockedAccounts lockedAccounts =
                accountLockService.lockAccounts(
                        request.senderAccountId(),
                        request.receiverAccountId()
                );

        // Another transaction may have registered this
        // payment while we waited for the account locks.

        existing = findExisting(request);

        if (existing.isPresent()) {

            return resolveExisting(
                    existing.get(),
                    requestHash
            );
        }

        // Register a new logical payment.

        PaymentTransaction payment =
                new PaymentTransaction(
                        request.clientPaymentId(),
                        requestHash,
                        request.senderAccountId(),
                        request.receiverAccountId(),
                        request.amount()
                );

        PaymentTransaction registered =
                payments.saveAndFlush(payment);

        return new NewPayment(
                registered,
                lockedAccounts
        );
    }

    private Optional<PaymentTransaction> findExisting(
            CreatePaymentRequest request) {

        return payments
                .findBySenderAccountIdAndClientPaymentId(
                        request.senderAccountId(),
                        request.clientPaymentId()
                );
    }

    private Replay resolveExisting(
            PaymentTransaction existing,
            String incomingHash) {

        if (!existing.getRequestHash()
                .equals(incomingHash)) {

            throw new IdempotencyConflictException(
                    existing.getClientPaymentId()
            );
        }

        return new Replay(existing);
    }
}