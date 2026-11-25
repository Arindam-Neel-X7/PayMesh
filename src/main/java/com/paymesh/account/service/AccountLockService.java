package com.paymesh.account.service;

import com.paymesh.account.entity.Account;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.LockModeType;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.UUID;

@Service
public class AccountLockService {

    private final EntityManager entityManager;

    public AccountLockService(
            EntityManager entityManager) {

        this.entityManager = entityManager;
    }

    /**
     * Locks both accounts in deterministic UUID order.
     *
     * Must be called inside an existing transaction,
     * before loading or modifying the accounts.
     *
     * Locks remain held until the enclosing transaction
     * commits or rolls back.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public LockedAccounts lockAccounts(
            UUID senderAccountId,
            UUID receiverAccountId) {

        Objects.requireNonNull(
                senderAccountId,
                "Sender account ID is required"
        );

        Objects.requireNonNull(
                receiverAccountId,
                "Receiver account ID is required"
        );

        if (senderAccountId.equals(receiverAccountId)) {

            throw new IllegalArgumentException(
                    "Sender and receiver must be different"
            );
        }

        boolean senderFirst =
                senderAccountId.compareTo(
                        receiverAccountId
                ) < 0;

        UUID firstAccountId = senderFirst
                ? senderAccountId
                : receiverAccountId;

        UUID secondAccountId = senderFirst
                ? receiverAccountId
                : senderAccountId;

        Account firstAccount =
                acquireWriteLock(firstAccountId);

        Account secondAccount =
                acquireWriteLock(secondAccountId);

        if (senderFirst) {

            return new LockedAccounts(
                    firstAccount,
                    secondAccount
            );
        }

        return new LockedAccounts(
                secondAccount,
                firstAccount
        );
    }

    private Account acquireWriteLock(UUID accountId) {

        Account account = entityManager.find(
                Account.class,
                accountId,
                LockModeType.PESSIMISTIC_WRITE
        );

        if (account == null) {

            throw new EntityNotFoundException(
                    "Account not found: " + accountId
            );
        }

        return account;
    }
}