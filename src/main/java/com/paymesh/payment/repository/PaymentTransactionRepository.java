package com.paymesh.payment.repository;

import com.paymesh.payment.entity.PaymentTransaction;
import com.paymesh.payment.entity.PaymentStatus;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface PaymentTransactionRepository
        extends JpaRepository<PaymentTransaction, UUID> {

    Optional<PaymentTransaction>
    findBySenderAccountIdAndClientPaymentId(
            UUID senderAccountId,
            UUID clientPaymentId
    );

    boolean existsBySenderAccountIdAndClientPaymentId(
            UUID senderAccountId,
            UUID clientPaymentId
    );

    Page<PaymentTransaction>
    findBySenderAccountIdOrderByCreatedAtDesc(
            UUID senderAccountId,
            Pageable pageable
    );

    Page<PaymentTransaction>
    findByReceiverAccountIdOrderByCreatedAtDesc(
            UUID receiverAccountId,
            Pageable pageable
    );

    Page<PaymentTransaction>
    findByStatusOrderByCreatedAtDesc(
            PaymentStatus status,
            Pageable pageable
    );

    long countByStatus(PaymentStatus status);
}