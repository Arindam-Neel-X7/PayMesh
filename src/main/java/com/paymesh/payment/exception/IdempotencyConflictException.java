package com.paymesh.payment.exception;

import java.util.UUID;

public class IdempotencyConflictException
        extends RuntimeException {

    private final UUID clientPaymentId;

    public IdempotencyConflictException(
            UUID clientPaymentId) {

        super(
                "Client payment ID has already been used "
                + "with different payment details: "
                + clientPaymentId
        );

        this.clientPaymentId = clientPaymentId;
    }

    public UUID getClientPaymentId() {
        return clientPaymentId;
    }
}