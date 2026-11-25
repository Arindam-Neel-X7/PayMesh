package com.paymesh.ledger.repository;

import com.paymesh.ledger.entity.LedgerEntry;
import com.paymesh.ledger.entity.LedgerEntryType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface LedgerEntryRepository
        extends JpaRepository<LedgerEntry, UUID> {

    List<LedgerEntry> findAllByTransactionId(
            UUID transactionId
    );

    Optional<LedgerEntry> findByTransactionIdAndEntryType(
            UUID transactionId,
            LedgerEntryType entryType
    );

    Page<LedgerEntry> findByAccountIdOrderByCreatedAtDesc(
            UUID accountId,
            Pageable pageable
    );

    long countByTransactionId(
            UUID transactionId
    );

    long countByAccountId(
            UUID accountId
    );
}