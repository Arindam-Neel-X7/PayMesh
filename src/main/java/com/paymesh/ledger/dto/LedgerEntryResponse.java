package com.paymesh.ledger.dto;

import com.paymesh.ledger.entity.LedgerEntry;
import com.paymesh.ledger.entity.LedgerEntryType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record LedgerEntryResponse(

        UUID ledgerEntryId,
        UUID transactionId,
        UUID accountId,
        LedgerEntryType entryType,
        BigDecimal amount,
        String currency,
        BigDecimal balanceBefore,
        BigDecimal balanceAfter,
        Instant createdAt

) {

    public static LedgerEntryResponse from(
            LedgerEntry entry) {

        return new LedgerEntryResponse(
                entry.getLedgerEntryId(),
                entry.getTransactionId(),
                entry.getAccountId(),
                entry.getEntryType(),
                entry.getAmount(),
                entry.getCurrency(),
                entry.getBalanceBefore(),
                entry.getBalanceAfter(),
                entry.getCreatedAt()
        );
    }
}