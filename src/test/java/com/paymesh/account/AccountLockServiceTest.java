package com.paymesh.account;

import com.paymesh.account.entity.Account;
import com.paymesh.account.service.AccountLockService;
import com.paymesh.account.service.LockedAccounts;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.LockModeType;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.mockito.InOrder;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AccountLockServiceTest {

    private EntityManager entityManager;

    private AccountLockService lockService;

    private Account firstAccount;

    private Account secondAccount;

    private static final UUID FIRST_ID =
            UUID.fromString(
                    "00000000-0000-0000-0000-000000000001"
            );

    private static final UUID SECOND_ID =
            UUID.fromString(
                    "00000000-0000-0000-0000-000000000002"
            );

    @BeforeEach
    void setUp() {

        entityManager = mock(EntityManager.class);

        lockService =
                new AccountLockService(entityManager);

        firstAccount = mock(Account.class);

        secondAccount = mock(Account.class);
    }

    // T01: Forward UUID order

    @Test
    void shouldLockAccountsInAscendingUuidOrder() {

        when(entityManager.find(
                Account.class,
                FIRST_ID,
                LockModeType.PESSIMISTIC_WRITE
        )).thenReturn(firstAccount);

        when(entityManager.find(
                Account.class,
                SECOND_ID,
                LockModeType.PESSIMISTIC_WRITE
        )).thenReturn(secondAccount);

        LockedAccounts result =
                lockService.lockAccounts(
                        FIRST_ID,
                        SECOND_ID
                );

        InOrder order = inOrder(entityManager);

        order.verify(entityManager).find(
                Account.class,
                FIRST_ID,
                LockModeType.PESSIMISTIC_WRITE
        );

        order.verify(entityManager).find(
                Account.class,
                SECOND_ID,
                LockModeType.PESSIMISTIC_WRITE
        );

        assertSame(firstAccount, result.sender());

        assertSame(secondAccount, result.receiver());
    }

    // T02: Reversed payment direction

    @Test
    void shouldPreserveLockOrderForReversedPayment() {

        when(entityManager.find(
                Account.class,
                FIRST_ID,
                LockModeType.PESSIMISTIC_WRITE
        )).thenReturn(firstAccount);

        when(entityManager.find(
                Account.class,
                SECOND_ID,
                LockModeType.PESSIMISTIC_WRITE
        )).thenReturn(secondAccount);

        LockedAccounts result =
                lockService.lockAccounts(
                        SECOND_ID,
                        FIRST_ID
                );

        InOrder order = inOrder(entityManager);

        order.verify(entityManager).find(
                Account.class,
                FIRST_ID,
                LockModeType.PESSIMISTIC_WRITE
        );

        order.verify(entityManager).find(
                Account.class,
                SECOND_ID,
                LockModeType.PESSIMISTIC_WRITE
        );

        assertSame(secondAccount, result.sender());

        assertSame(firstAccount, result.receiver());
    }

    // T03: Prevent self-transfer

    @Test
    void shouldRejectIdenticalAccountIds() {

        assertThrows(
                IllegalArgumentException.class,
                () -> lockService.lockAccounts(
                        FIRST_ID,
                        FIRST_ID
                )
        );

        verifyNoInteractions(entityManager);
    }

    // T04: Missing account

    @Test
    void shouldRejectMissingAccount() {

        when(entityManager.find(
                Account.class,
                FIRST_ID,
                LockModeType.PESSIMISTIC_WRITE
        )).thenReturn(null);

        assertThrows(
                EntityNotFoundException.class,
                () -> lockService.lockAccounts(
                        FIRST_ID,
                        SECOND_ID
                )
        );

        verify(entityManager, never()).find(
                Account.class,
                SECOND_ID,
                LockModeType.PESSIMISTIC_WRITE
        );
    }

    // T05: Missing account identifiers

    @Test
    void shouldRejectNullAccountIds() {

        assertThrows(
                NullPointerException.class,
                () -> lockService.lockAccounts(
                        null,
                        SECOND_ID
                )
        );

        assertThrows(
                NullPointerException.class,
                () -> lockService.lockAccounts(
                        FIRST_ID,
                        null
                )
        );

        verifyNoInteractions(entityManager);
    }
}