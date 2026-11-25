package com.paymesh.payment.dto;

import com.paymesh.payment.entity.PaymentStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PaymentResponse(

        UUID transactionId,

        UUID clientPaymentId,

        UUID senderAccountId,

        UUID receiverAccountId,

        BigDecimal amount,

        String currency,

        PaymentStatus status,

        String rejectionCode,

        Instant createdAt,

        Instant updatedAt,

        Instant completedAt

) {
}