package com.paymesh.payment.service;

import com.paymesh.account.repository.AccountRepository;

import com.paymesh.ledger.dto.LedgerEntryResponse;
import com.paymesh.ledger.entity.LedgerEntry;
import com.paymesh.ledger.repository.LedgerEntryRepository;

import com.paymesh.payment.dto.PageResponse;
import com.paymesh.payment.dto.PaymentResponse;
import com.paymesh.payment.entity.PaymentTransaction;
import com.paymesh.payment.repository.PaymentTransactionRepository;

import jakarta.persistence.EntityNotFoundException;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class PaymentQueryService {

    private final PaymentTransactionRepository payments;
    private final LedgerEntryRepository ledger;
    private final AccountRepository accounts;

    public enum PaymentDirection {
        OUTGOING,
        INCOMING
    }

    public PaymentQueryService(
            PaymentTransactionRepository payments,
            LedgerEntryRepository ledger,
            AccountRepository accounts) {

        this.payments = payments;
        this.ledger = ledger;
        this.accounts = accounts;
    }

    public PaymentResponse getPayment(
            UUID transactionId) {

        return toResponse(
                findPayment(transactionId)
        );
    }

    public List<LedgerEntryResponse> getPaymentLedger(
            UUID transactionId) {

        findPayment(transactionId);

        return ledger
                .findAllByTransactionId(transactionId)
                .stream()
                .sorted(Comparator.comparing(
                        LedgerEntry::getEntryType
                ))
                .map(LedgerEntryResponse::from)
                .toList();
    }

    public PageResponse<PaymentResponse> getAccountPayments(
            UUID accountId,
            PaymentDirection direction,
            int page,
            int size) {

        requireAccount(accountId);

        PageRequest pageable = PageRequest.of(
                page,
                size,
                Sort.by(
                        Sort.Direction.DESC,
                        "transactionId"
                )
        );

        Page<PaymentTransaction> result;

        if (direction == PaymentDirection.OUTGOING) {

            result = payments
                    .findBySenderAccountIdOrderByCreatedAtDesc(
                            accountId,
                            pageable
                    );

        } else {

            result = payments
                    .findByReceiverAccountIdOrderByCreatedAtDesc(
                            accountId,
                            pageable
                    );
        }

        return PageResponse.from(
                result.map(this::toResponse)
        );
    }

    public PageResponse<LedgerEntryResponse> getAccountLedger(
            UUID accountId,
            int page,
            int size) {

        requireAccount(accountId);

        PageRequest pageable = PageRequest.of(
                page,
                size,
                Sort.by(
                        Sort.Direction.DESC,
                        "ledgerEntryId"
                )
        );

        var result = ledger
                .findByAccountIdOrderByCreatedAtDesc(
                        accountId,
                        pageable
                );

        return PageResponse.from(
                result.map(LedgerEntryResponse::from)
        );
    }

    private PaymentTransaction findPayment(
            UUID transactionId) {

        return payments.findById(transactionId)
                .orElseThrow(() ->
                        new EntityNotFoundException(
                                "Payment transaction not found: "
                                        + transactionId
                        )
                );
    }

    private void requireAccount(UUID accountId) {

        if (!accounts.existsById(accountId)) {

            throw new EntityNotFoundException(
                    "Account not found: " + accountId
            );
        }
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