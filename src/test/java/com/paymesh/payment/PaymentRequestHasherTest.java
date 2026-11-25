package com.paymesh.payment;

import com.paymesh.payment.dto.CreatePaymentRequest;
import com.paymesh.payment.util.PaymentRequestHasher;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PaymentRequestHasherTest {

    private final PaymentRequestHasher hasher =
            new PaymentRequestHasher();

    private static final UUID CLIENT_ID = UUID.fromString(
            "00000000-0000-0000-0000-000000000001"
    );

    private static final UUID SENDER_ID = UUID.fromString(
            "00000000-0000-0000-0000-000000000002"
    );

    private static final UUID RECEIVER_ID = UUID.fromString(
            "00000000-0000-0000-0000-000000000003"
    );

    private static final UUID ALTERNATE_ID = UUID.fromString(
            "00000000-0000-0000-0000-000000000004"
    );

    private CreatePaymentRequest request(
            UUID clientId,
            UUID senderId,
            UUID receiverId,
            String amount,
            String currency) {

        return new CreatePaymentRequest(
                clientId,
                senderId,
                receiverId,
                amount == null
                        ? null
                        : new BigDecimal(amount),
                currency
        );
    }

    private CreatePaymentRequest defaultRequest() {

        return request(
                CLIENT_ID,
                SENDER_ID,
                RECEIVER_ID,
                "250.00",
                "INR"
        );
    }

    // Test 01: Fixed SHA-256 test vector

    @Test
    void shouldMatchKnownHashVector() {

        String expected =
                "a04d49799e810dabab04813e7a693d5e0"
                + "5e467270b1e829d3e1801da344ac22f";

        assertEquals(
                expected,
                hasher.hash(defaultRequest())
        );
    }

    // Test 02: Deterministic hashing

    @Test
    void identicalRequestsShouldProduceIdenticalHashes() {

        String first = hasher.hash(defaultRequest());

        String second = hasher.hash(defaultRequest());

        assertEquals(first, second);

        assertEquals(64, first.length());

        assertTrue(first.matches("^[0-9a-f]{64}$"));
    }

    // Test 03: Equivalent monetary representations

    @Test
    void equivalentAmountsShouldProduceSameHash() {

        String first = hasher.hash(request(
                CLIENT_ID,
                SENDER_ID,
                RECEIVER_ID,
                "250",
                "INR"
        ));

        String second = hasher.hash(request(
                CLIENT_ID,
                SENDER_ID,
                RECEIVER_ID,
                "250.0",
                "INR"
        ));

        String third = hasher.hash(request(
                CLIENT_ID,
                SENDER_ID,
                RECEIVER_ID,
                "250.00",
                "INR"
        ));

        assertEquals(first, second);
        assertEquals(second, third);
    }

    // Test 04: Different client payment ID

    @Test
    void changingClientPaymentIdShouldChangeHash() {

        String modified = hasher.hash(request(
                ALTERNATE_ID,
                SENDER_ID,
                RECEIVER_ID,
                "250.00",
                "INR"
        ));

        assertNotEquals(
                hasher.hash(defaultRequest()),
                modified
        );
    }

    // Test 05: Different sender

    @Test
    void changingSenderShouldChangeHash() {

        String modified = hasher.hash(request(
                CLIENT_ID,
                ALTERNATE_ID,
                RECEIVER_ID,
                "250.00",
                "INR"
        ));

        assertNotEquals(
                hasher.hash(defaultRequest()),
                modified
        );
    }

    // Test 06: Different receiver

    @Test
    void changingReceiverShouldChangeHash() {

        String modified = hasher.hash(request(
                CLIENT_ID,
                SENDER_ID,
                ALTERNATE_ID,
                "250.00",
                "INR"
        ));

        assertNotEquals(
                hasher.hash(defaultRequest()),
                modified
        );
    }

    // Test 07: Reversed payment direction

    @Test
    void reversingPaymentDirectionShouldChangeHash() {

        String reversed = hasher.hash(request(
                CLIENT_ID,
                RECEIVER_ID,
                SENDER_ID,
                "250.00",
                "INR"
        ));

        assertNotEquals(
                hasher.hash(defaultRequest()),
                reversed
        );
    }

    // Test 08: Modified amount

    @Test
    void changingAmountShouldChangeHash() {

        String modified = hasher.hash(request(
                CLIENT_ID,
                SENDER_ID,
                RECEIVER_ID,
                "250.01",
                "INR"
        ));

        assertNotEquals(
                hasher.hash(defaultRequest()),
                modified
        );
    }

    // Test 09: Unsupported currency

    @Test
    void shouldRejectUnsupportedCurrency() {

        assertThrows(
                IllegalArgumentException.class,
                () -> hasher.hash(request(
                        CLIENT_ID,
                        SENDER_ID,
                        RECEIVER_ID,
                        "250.00",
                        "USD"
                ))
        );
    }

    // Test 10: Fractional paise

    @Test
    void shouldRejectExcessiveDecimalPrecision() {

        assertThrows(
                IllegalArgumentException.class,
                () -> hasher.hash(request(
                        CLIENT_ID,
                        SENDER_ID,
                        RECEIVER_ID,
                        "250.001",
                        "INR"
                ))
        );
    }

    // Test 11: Non-positive amounts

    @Test
    void shouldRejectZeroAndNegativeAmounts() {

        assertThrows(
                IllegalArgumentException.class,
                () -> hasher.hash(request(
                        CLIENT_ID,
                        SENDER_ID,
                        RECEIVER_ID,
                        "0.00",
                        "INR"
                ))
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> hasher.hash(request(
                        CLIENT_ID,
                        SENDER_ID,
                        RECEIVER_ID,
                        "-250.00",
                        "INR"
                ))
        );
    }

    // Test 12: Database precision overflow

    @Test
    void shouldRejectAmountsExceedingDatabasePrecision() {

        assertThrows(
                IllegalArgumentException.class,
                () -> hasher.hash(request(
                        CLIENT_ID,
                        SENDER_ID,
                        RECEIVER_ID,
                        "100000000000000000.00",
                        "INR"
                ))
        );
    }

    // Test 13: Missing required fields

    @Test
    void shouldRejectMissingRequiredFields() {

        assertThrows(
                NullPointerException.class,
                () -> hasher.hash(null)
        );

        assertThrows(
                NullPointerException.class,
                () -> hasher.hash(request(
                        null,
                        SENDER_ID,
                        RECEIVER_ID,
                        "250.00",
                        "INR"
                ))
        );

        assertThrows(
                NullPointerException.class,
                () -> hasher.hash(request(
                        CLIENT_ID,
                        null,
                        RECEIVER_ID,
                        "250.00",
                        "INR"
                ))
        );

        assertThrows(
                NullPointerException.class,
                () -> hasher.hash(request(
                        CLIENT_ID,
                        SENDER_ID,
                        null,
                        "250.00",
                        "INR"
                ))
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> hasher.hash(request(
                        CLIENT_ID,
                        SENDER_ID,
                        RECEIVER_ID,
                        null,
                        "INR"
                ))
        );
    }
}