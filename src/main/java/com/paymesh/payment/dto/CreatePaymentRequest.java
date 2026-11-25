package com.paymesh.payment.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.math.BigDecimal;
import java.util.UUID;

public record CreatePaymentRequest(

        @NotNull(message = "Client payment ID is required")
        UUID clientPaymentId,

        @NotNull(message = "Sender account ID is required")
        UUID senderAccountId,

        @NotNull(message = "Receiver account ID is required")
        UUID receiverAccountId,

        @NotNull(message = "Payment amount is required")
        @DecimalMin(
                value = "0.01",
                message = "Payment amount must be at least 0.01"
        )
        @Digits(
                integer = 17,
                fraction = 2,
                message = "Amount must contain at most 17 integer digits and 2 decimal places"
        )
        BigDecimal amount,

        @NotBlank(message = "Currency is required")
        @Pattern(
                regexp = "^INR$",
                message = "Only INR currency is supported"
        )
        String currency

) {
}