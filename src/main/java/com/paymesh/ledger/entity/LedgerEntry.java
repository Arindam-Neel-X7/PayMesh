package com.paymesh.ledger.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(
    name = "ledger_entries",
    uniqueConstraints = {
        @UniqueConstraint(
            name = "uq_ledger_transaction_account",
            columnNames = {
                "transaction_id",
                "account_id"
            }
        ),
        @UniqueConstraint(
            name = "uq_ledger_transaction_entry_type",
            columnNames = {
                "transaction_id",
                "entry_type"
            }
        )
    }
)
public class LedgerEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "ledger_entry_id", nullable = false,
            updatable = false)
    private UUID ledgerEntryId;

    @Column(name = "transaction_id", nullable = false,
            updatable = false)
    private UUID transactionId;

    @Column(name = "account_id", nullable = false,
            updatable = false)
    private UUID accountId;

    @Enumerated(EnumType.STRING)
    @Column(name = "entry_type", nullable = false,
            length = 10, updatable = false)
    private LedgerEntryType entryType;

    @Column(name = "amount", nullable = false,
            precision = 19, scale = 2, updatable = false)
    private BigDecimal amount;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false,
            length = 3, updatable = false,
            columnDefinition = "CHAR(3)")
    private String currency;

    @Column(name = "balance_before", nullable = false,
            precision = 19, scale = 2, updatable = false)
    private BigDecimal balanceBefore;

    @Column(name = "balance_after", nullable = false,
            precision = 19, scale = 2, updatable = false)
    private BigDecimal balanceAfter;

    @Column(name = "created_at", nullable = false,
            updatable = false)
    private Instant createdAt;

    protected LedgerEntry() {
    }

    public LedgerEntry(
            UUID transactionId,
            UUID accountId,
            LedgerEntryType entryType,
            BigDecimal amount,
            BigDecimal balanceBefore,
            BigDecimal balanceAfter) {

        this.transactionId =
                Objects.requireNonNull(transactionId);

        this.accountId =
                Objects.requireNonNull(accountId);

        this.entryType =
                Objects.requireNonNull(entryType);

        this.amount = normalizeMoney(amount);

        this.balanceBefore =
                normalizeMoney(balanceBefore);

        this.balanceAfter =
                normalizeMoney(balanceAfter);

        if (this.amount.signum() <= 0) {
            throw new IllegalArgumentException(
                    "Ledger amount must be positive"
            );
        }

        if (this.balanceBefore.signum() < 0 ||
                this.balanceAfter.signum() < 0) {

            throw new IllegalArgumentException(
                    "Ledger balances cannot be negative"
            );
        }

        validateBalanceMovement();

        this.currency = "INR";
        this.createdAt = Instant.now();
    }

    private static BigDecimal normalizeMoney(
            BigDecimal value) {

        BigDecimal normalized =
                Objects.requireNonNull(value)
                        .setScale(
                                2,
                                RoundingMode.UNNECESSARY
                        );

        if (normalized.precision() > 19) {
            throw new IllegalArgumentException(
                    "Monetary value exceeds supported precision"
            );
        }

        return normalized;
    }

    private void validateBalanceMovement() {

        BigDecimal expectedBalance;

        if (entryType == LedgerEntryType.DEBIT) {

            expectedBalance =
                    balanceBefore.subtract(amount);

        } else {

            expectedBalance =
                    balanceBefore.add(amount);
        }

        if (expectedBalance.compareTo(balanceAfter) != 0) {

            throw new IllegalArgumentException(
                    "Incorrect ledger balance movement"
            );
        }
    }

    public UUID getLedgerEntryId() {
        return ledgerEntryId;
    }

    public UUID getTransactionId() {
        return transactionId;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public LedgerEntryType getEntryType() {
        return entryType;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public BigDecimal getBalanceBefore() {
        return balanceBefore;
    }

    public BigDecimal getBalanceAfter() {
        return balanceAfter;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}