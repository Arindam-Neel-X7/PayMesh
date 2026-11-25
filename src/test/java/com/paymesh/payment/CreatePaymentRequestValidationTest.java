package com.paymesh.payment;

import com.paymesh.payment.dto.CreatePaymentRequest;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CreatePaymentRequestValidationTest {

    private static ValidatorFactory validatorFactory;
    private static Validator validator;

    private static final UUID CLIENT_PAYMENT_ID = UUID.randomUUID();
    private static final UUID SENDER_ID = UUID.randomUUID();
    private static final UUID RECEIVER_ID = UUID.randomUUID();

    @BeforeAll
    static void setUp() {
        validatorFactory = Validation.buildDefaultValidatorFactory();
        validator = validatorFactory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        if (validatorFactory != null) {
            validatorFactory.close();
        }
    }

    private CreatePaymentRequest request(
            UUID clientPaymentId,
            UUID senderId,
            UUID receiverId,
            BigDecimal amount,
            String currency
    ) {
        return new CreatePaymentRequest(
                clientPaymentId,
                senderId,
                receiverId,
                amount,
                currency
        );
    }

    private boolean hasViolation(
            CreatePaymentRequest request,
            String field
    ) {
        return validator.validate(request)
                .stream()
                .anyMatch(violation ->
                        violation.getPropertyPath()
                                .toString()
                                .equals(field)
                );
    }

    @Test
    void validPaymentRequestShouldPass() {

        var request = request(
                CLIENT_PAYMENT_ID,
                SENDER_ID,
                RECEIVER_ID,
                new BigDecimal("250.00"),
                "INR"
        );

        assertTrue(validator.validate(request).isEmpty());
    }

    @Test
    void missingClientPaymentIdShouldFail() {

        var request = request(
                null,
                SENDER_ID,
                RECEIVER_ID,
                new BigDecimal("250.00"),
                "INR"
        );

        assertTrue(hasViolation(request, "clientPaymentId"));
    }

    @Test
    void missingSenderIdShouldFail() {

        var request = request(
                CLIENT_PAYMENT_ID,
                null,
                RECEIVER_ID,
                new BigDecimal("250.00"),
                "INR"
        );

        assertTrue(hasViolation(request, "senderAccountId"));
    }

    @Test
    void missingReceiverIdShouldFail() {

        var request = request(
                CLIENT_PAYMENT_ID,
                SENDER_ID,
                null,
                new BigDecimal("250.00"),
                "INR"
        );

        assertTrue(hasViolation(request, "receiverAccountId"));
    }

    @Test
    void missingAmountShouldFail() {

        var request = request(
                CLIENT_PAYMENT_ID,
                SENDER_ID,
                RECEIVER_ID,
                null,
                "INR"
        );

        assertTrue(hasViolation(request, "amount"));
    }

    @Test
    void zeroAmountShouldFail() {

        var request = request(
                CLIENT_PAYMENT_ID,
                SENDER_ID,
                RECEIVER_ID,
                BigDecimal.ZERO,
                "INR"
        );

        assertTrue(hasViolation(request, "amount"));
    }

    @Test
    void negativeAmountShouldFail() {

        var request = request(
                CLIENT_PAYMENT_ID,
                SENDER_ID,
                RECEIVER_ID,
                new BigDecimal("-100.00"),
                "INR"
        );

        assertTrue(hasViolation(request, "amount"));
    }

    @Test
    void minimumValidAmountShouldPass() {

        var request = request(
                CLIENT_PAYMENT_ID,
                SENDER_ID,
                RECEIVER_ID,
                new BigDecimal("0.01"),
                "INR"
        );

        assertFalse(hasViolation(request, "amount"));
    }

    @Test
    void excessiveDecimalPrecisionShouldFail() {

        var request = request(
                CLIENT_PAYMENT_ID,
                SENDER_ID,
                RECEIVER_ID,
                new BigDecimal("10.001"),
                "INR"
        );

        assertTrue(hasViolation(request, "amount"));
    }

    @Test
    void excessiveIntegerDigitsShouldFail() {

        var request = request(
                CLIENT_PAYMENT_ID,
                SENDER_ID,
                RECEIVER_ID,
                new BigDecimal("100000000000000000.00"),
                "INR"
        );

        assertTrue(hasViolation(request, "amount"));
    }

    @Test
    void maximumSupportedAmountShouldPass() {

        var request = request(
                CLIENT_PAYMENT_ID,
                SENDER_ID,
                RECEIVER_ID,
                new BigDecimal("99999999999999999.99"),
                "INR"
        );

        assertFalse(hasViolation(request, "amount"));
    }

    @Test
    void unsupportedCurrencyShouldFail() {

        var request = request(
                CLIENT_PAYMENT_ID,
                SENDER_ID,
                RECEIVER_ID,
                new BigDecimal("250.00"),
                "USD"
        );

        assertTrue(hasViolation(request, "currency"));
    }

    @Test
    void missingCurrencyShouldFail() {

        var request = request(
                CLIENT_PAYMENT_ID,
                SENDER_ID,
                RECEIVER_ID,
                new BigDecimal("250.00"),
                null
        );

        assertTrue(hasViolation(request, "currency"));
    }

    @Test
    void blankCurrencyShouldFail() {

        var request = request(
                CLIENT_PAYMENT_ID,
                SENDER_ID,
                RECEIVER_ID,
                new BigDecimal("250.00"),
                ""
        );

        assertTrue(hasViolation(request, "currency"));
    }

    @Test
    void lowercaseCurrencyShouldFail() {

        var request = request(
                CLIENT_PAYMENT_ID,
                SENDER_ID,
                RECEIVER_ID,
                new BigDecimal("250.00"),
                "inr"
        );

        assertTrue(hasViolation(request, "currency"));
    }
}