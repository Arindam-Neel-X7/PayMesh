package com.paymesh.account;

import com.paymesh.account.service.AccountLockService;
import com.paymesh.account.service.LockedAccounts;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:5433/paymesh_test",
        "spring.jpa.hibernate.ddl-auto=validate"
})
class AccountLockIntegrationTest {

    @Autowired
    private AccountLockService lockService;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private UUID senderId;

    private UUID receiverId;

    private TransactionTemplate transactionTemplate;

    @BeforeEach
    void setUp() {

        String databaseName = jdbc.queryForObject(
                "SELECT current_database()",
                String.class
        );

        assertEquals(
                "paymesh_test",
                databaseName,
                "Lock tests must use paymesh_test"
        );

        transactionTemplate =
                new TransactionTemplate(
                        transactionManager
                );

        transactionTemplate.setTimeout(10);

        senderId = createAccount(
                "Lock Test Sender",
                new BigDecimal("1000.00")
        );

        receiverId = createAccount(
                "Lock Test Receiver",
                new BigDecimal("500.00")
        );
    }

    private UUID createAccount(
            String holderName,
            BigDecimal balance) {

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
                "lock-test-" + accountId + "@paymesh",
                holderName,
                balance
        );

        return accountId;
    }

    @AfterEach
    void cleanUp() {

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

    // T01: Transaction propagation protection

    @Test
    void shouldRequireExistingTransaction() {

        assertThrows(
                IllegalTransactionStateException.class,
                () -> lockService.lockAccounts(
                        senderId,
                        receiverId
                )
        );
    }

    // T02: Real PostgreSQL row locks

    @Test
    void shouldHoldBothAccountLocksUntilCommit()
            throws Exception {

        try (ExecutorService executor =
                     Executors.newSingleThreadExecutor()) {

            transactionTemplate.executeWithoutResult(
                    status -> {

                        LockedAccounts accounts =
                                lockService.lockAccounts(
                                        senderId,
                                        receiverId
                                );

                        assertNotNull(accounts.sender());

                        assertNotNull(accounts.receiver());

                        assertLockUnavailable(
                                executor,
                                senderId
                        );

                        assertLockUnavailable(
                                executor,
                                receiverId
                        );
                    }
            );

            // Both account locks must be released
            // after the enclosing transaction commits.

            assertEquals(
                    senderId,
                    executor.submit(
                            () -> acquireNowaitLock(senderId)
                    ).get(5, TimeUnit.SECONDS)
            );

            assertEquals(
                    receiverId,
                    executor.submit(
                            () -> acquireNowaitLock(receiverId)
                    ).get(5, TimeUnit.SECONDS)
            );
        }
    }

    // T03: Lock release after rollback

    @Test
    void shouldReleaseLocksAfterRollback()
            throws Exception {

        try (ExecutorService executor =
                     Executors.newSingleThreadExecutor()) {

            transactionTemplate.executeWithoutResult(
                    status -> {

                        lockService.lockAccounts(
                                senderId,
                                receiverId
                        );

                        assertLockUnavailable(
                                executor,
                                senderId
                        );

                        assertLockUnavailable(
                                executor,
                                receiverId
                        );

                        status.setRollbackOnly();
                    }
            );

            assertEquals(
                    senderId,
                    executor.submit(
                            () -> acquireNowaitLock(senderId)
                    ).get(5, TimeUnit.SECONDS)
            );

            assertEquals(
                    receiverId,
                    executor.submit(
                            () -> acquireNowaitLock(receiverId)
                    ).get(5, TimeUnit.SECONDS)
            );
        }
    }

    private UUID acquireNowaitLock(UUID accountId) {

        return transactionTemplate.execute(
                status -> jdbc.queryForObject(
                        """
                        SELECT account_id
                        FROM accounts
                        WHERE account_id = ?
                        FOR UPDATE NOWAIT
                        """,
                        UUID.class,
                        accountId
                )
        );
    }

    private void assertLockUnavailable(
            ExecutorService executor,
            UUID accountId) {

        try {

            String sqlState = executor.submit(
                    () -> {

                        try {

                            acquireNowaitLock(accountId);

                            return "LOCK_ACQUIRED";

                        } catch (DataAccessException ex) {

                            return extractSqlState(ex);
                        }
                    }
            ).get(5, TimeUnit.SECONDS);

            assertEquals(
                    "55P03",
                    sqlState,
                    "Another transaction must not "
                            + "acquire the locked account"
            );

        } catch (Exception ex) {

            throw new AssertionError(
                    "Concurrent lock verification failed",
                    ex
            );
        }
    }

    private String extractSqlState(Throwable error) {

        Throwable current = error;

        while (current != null) {

            if (current instanceof SQLException sqlException) {

                return sqlException.getSQLState();
            }

            current = current.getCause();
        }

        return "UNKNOWN_SQL_STATE";
    }
}