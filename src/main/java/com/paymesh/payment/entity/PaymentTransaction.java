package com.paymesh.payment.entity;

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
    name = "payment_transactions",
    uniqueConstraints = {
        @UniqueConstraint(
            name = "uq_payment_client_id",
            columnNames = {
                "sender_account_id",
                "client_payment_id"
            }
        )
    }
)
public class PaymentTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "transaction_id", nullable = false,
            updatable = false)
    private UUID transactionId;

    @Column(name = "client_payment_id", nullable = false,
            updatable = false)
    private UUID clientPaymentId;

    @Column(name = "request_hash", nullable = false,
            length = 64, updatable = false)
    private String requestHash;

    @Column(name = "sender_account_id", nullable = false,
            updatable = false)
    private UUID senderAccountId;

    @Column(name = "receiver_account_id", nullable = false,
            updatable = false)
    private UUID receiverAccountId;

    @Column(name = "amount", nullable = false,
            precision = 19, scale = 2, updatable = false)
    private BigDecimal amount;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false,
            length = 3, updatable = false,
            columnDefinition = "CHAR(3)")
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private PaymentStatus status;

    @Column(name = "rejection_code", length = 100)
    private String rejectionCode;

    @Column(name = "created_at", nullable = false,
            updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    protected PaymentTransaction() {
    }

    public PaymentTransaction(
            UUID clientPaymentId,
            String requestHash,
            UUID senderAccountId,
            UUID receiverAccountId,
            BigDecimal amount) {

        this.clientPaymentId =
                Objects.requireNonNull(clientPaymentId);

        this.senderAccountId =
                Objects.requireNonNull(senderAccountId);

        this.receiverAccountId =
                Objects.requireNonNull(receiverAccountId);

        if (senderAccountId.equals(receiverAccountId)) {
            throw new IllegalArgumentException(
                    "Sender and receiver must be different"
            );
        }

        if (requestHash == null ||
                !requestHash.matches("^[0-9a-f]{64}$")) {
            throw new IllegalArgumentException(
                    "Invalid SHA-256 request hash"
            );
        }

        this.requestHash = requestHash;

        this.amount = Objects.requireNonNull(amount)
                .setScale(2, RoundingMode.UNNECESSARY);

        if (this.amount.signum() <= 0 ||
                this.amount.precision() > 19) {
            throw new IllegalArgumentException(
                    "Invalid payment amount"
            );
        }

        this.currency = "INR";
        this.status = PaymentStatus.PENDING;

        Instant now = Instant.now();

        this.createdAt = now;
        this.updatedAt = now;
    }

    public void markSettled() {

        ensurePending();

        Instant now = Instant.now();

        this.status = PaymentStatus.SETTLED;
        this.rejectionCode = null;
        this.completedAt = now;
        this.updatedAt = now;
    }

    public void markRejected(String rejectionCode) {

        ensurePending();

        if (rejectionCode == null ||
                rejectionCode.isBlank() ||
                rejectionCode.length() > 100) {

            throw new IllegalArgumentException(
                    "Invalid rejection code"
            );
        }

        Instant now = Instant.now();

        this.status = PaymentStatus.REJECTED;
        this.rejectionCode = rejectionCode;
        this.completedAt = now;
        this.updatedAt = now;
    }

    private void ensurePending() {

        if (this.status != PaymentStatus.PENDING) {
            throw new IllegalStateException(
                    "Cannot modify a finalized payment"
            );
        }
    }

    public UUID getTransactionId() {
        return transactionId;
    }

    public UUID getClientPaymentId() {
        return clientPaymentId;
    }

    public String getRequestHash() {
        return requestHash;
    }

    public UUID getSenderAccountId() {
        return senderAccountId;
    }

    public UUID getReceiverAccountId() {
        return receiverAccountId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public PaymentStatus getStatus() {
        return status;
    }

    public String getRejectionCode() {
        return rejectionCode;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }
}