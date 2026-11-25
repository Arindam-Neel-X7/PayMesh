package com.paymesh.payment.util;

import com.paymesh.payment.dto.CreatePaymentRequest;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

@Component
public class PaymentRequestHasher {

    private static final String FORMAT_VERSION =
            "paymesh-payment-v1";

    private static final String HASH_ALGORITHM =
            "SHA-256";

    public String hash(CreatePaymentRequest request) {

        String canonicalPayload = canonicalize(request);

        try {

            MessageDigest digest =
                    MessageDigest.getInstance(HASH_ALGORITHM);

            byte[] hashBytes = digest.digest(
                    canonicalPayload.getBytes(
                            StandardCharsets.UTF_8
                    )
            );

            return HexFormat.of().formatHex(hashBytes);

        } catch (NoSuchAlgorithmException ex) {

            throw new IllegalStateException(
                    "SHA-256 hashing is unavailable",
                    ex
            );
        }
    }

    private String canonicalize(CreatePaymentRequest request) {

        Objects.requireNonNull(
                request,
                "Payment request is required"
        );

        Objects.requireNonNull(
                request.clientPaymentId(),
                "Client payment ID is required"
        );

        Objects.requireNonNull(
                request.senderAccountId(),
                "Sender account ID is required"
        );

        Objects.requireNonNull(
                request.receiverAccountId(),
                "Receiver account ID is required"
        );

        if (!"INR".equals(request.currency())) {

            throw new IllegalArgumentException(
                    "Only INR currency is supported"
            );
        }

        BigDecimal amount = normalizeAmount(
                request.amount()
        );

        return String.join(
                "\n",
                FORMAT_VERSION,
                request.clientPaymentId().toString(),
                request.senderAccountId().toString(),
                request.receiverAccountId().toString(),
                amount.toPlainString(),
                request.currency()
        );
    }

    private BigDecimal normalizeAmount(BigDecimal amount) {

        if (amount == null) {

            throw new IllegalArgumentException(
                    "Payment amount is required"
            );
        }

        BigDecimal normalized;

        try {

            normalized = amount.setScale(
                    2,
                    RoundingMode.UNNECESSARY
            );

        } catch (ArithmeticException ex) {

            throw new IllegalArgumentException(
                    "Payment amount cannot contain fractional paise",
                    ex
            );
        }

        if (normalized.signum() <= 0) {

            throw new IllegalArgumentException(
                    "Payment amount must be positive"
            );
        }

        if (normalized.precision() > 19) {

            throw new IllegalArgumentException(
                    "Payment amount exceeds supported precision"
            );
        }

        return normalized;
    }
}