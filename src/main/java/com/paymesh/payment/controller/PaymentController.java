package com.paymesh.payment.controller;

import com.paymesh.ledger.dto.LedgerEntryResponse;

import com.paymesh.payment.dto.CreatePaymentRequest;
import com.paymesh.payment.dto.PageResponse;
import com.paymesh.payment.dto.PaymentResponse;
import com.paymesh.payment.entity.PaymentStatus;
import com.paymesh.payment.exception.IdempotencyConflictException;
import com.paymesh.payment.service.PaymentQueryService;
import com.paymesh.payment.service.PaymentQueryService.PaymentDirection;
import com.paymesh.payment.service.PaymentSettlementService;

import jakarta.persistence.EntityNotFoundException;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Valid;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
@ConditionalOnProperty(
        name = "paymesh.demo.payment-api-enabled",
        havingValue = "true"
)
public class PaymentController {

    private final PaymentSettlementService settlement;
    private final PaymentQueryService queries;

    public PaymentController(
            PaymentSettlementService settlement,
            PaymentQueryService queries) {

        this.settlement = settlement;
        this.queries = queries;
    }

    public record ApiError(
            String code,
            String message
    ) {
    }

    private static class InvalidRequestException
            extends RuntimeException {

        InvalidRequestException(String message) {
            super(message);
        }
    }

    @PostMapping("/payments")
    public ResponseEntity<PaymentResponse> createPayment(
            @Valid @RequestBody CreatePaymentRequest request) {

        if (request.senderAccountId().equals(
                request.receiverAccountId())) {

            throw new InvalidRequestException(
                    "Sender and receiver must be different"
            );
        }

        PaymentResponse response =
                settlement.settle(request);

        if (response.status() == PaymentStatus.PENDING) {

            return ResponseEntity
                    .accepted()
                    .body(response);
        }

        return ResponseEntity.ok(response);
    }

    @GetMapping("/payments/{transactionId}")
    public PaymentResponse getPayment(
            @PathVariable("transactionId")
            UUID transactionId) {

        return queries.getPayment(transactionId);
    }

    @GetMapping("/payments/{transactionId}/ledger")
    public List<LedgerEntryResponse> getPaymentLedger(
            @PathVariable("transactionId")
            UUID transactionId) {

        return queries.getPaymentLedger(transactionId);
    }

    @GetMapping("/accounts/{accountId}/payments")
    public PageResponse<PaymentResponse> getAccountPayments(

            @PathVariable("accountId")
            UUID accountId,

            @RequestParam(
                    name = "direction",
                    defaultValue = "OUTGOING"
            )
            PaymentDirection direction,

            @RequestParam(
                    name = "page",
                    defaultValue = "0"
            )
            int page,

            @RequestParam(
                    name = "size",
                    defaultValue = "20"
            )
            int size) {

        validatePagination(page, size);

        return queries.getAccountPayments(
                accountId,
                direction,
                page,
                size
        );
    }

    @GetMapping("/accounts/{accountId}/ledger")
    public PageResponse<LedgerEntryResponse> getAccountLedger(

            @PathVariable("accountId")
            UUID accountId,

            @RequestParam(
                    name = "page",
                    defaultValue = "0"
            )
            int page,

            @RequestParam(
                    name = "size",
                    defaultValue = "20"
            )
            int size) {

        validatePagination(page, size);

        return queries.getAccountLedger(
                accountId,
                page,
                size
        );
    }

    private void validatePagination(
            int page,
            int size) {

        if (page < 0) {

            throw new InvalidRequestException(
                    "Page must be non-negative"
            );
        }

        if (size < 1 || size > 100) {

            throw new InvalidRequestException(
                    "Page size must be between 1 and 100"
            );
        }
    }

    @ExceptionHandler(
            IdempotencyConflictException.class
    )
    public ResponseEntity<ApiError> handleConflict(
            IdempotencyConflictException exception) {

        return ResponseEntity
                .status(HttpStatus.CONFLICT)
                .body(new ApiError(
                        "IDEMPOTENCY_CONFLICT",
                        exception.getMessage()
                ));
    }

    @ExceptionHandler(EntityNotFoundException.class)
    public ResponseEntity<ApiError> handleNotFound(
            EntityNotFoundException exception) {

        return ResponseEntity
                .status(HttpStatus.NOT_FOUND)
                .body(new ApiError(
                        "NOT_FOUND",
                        exception.getMessage()
                ));
    }

    @ExceptionHandler(InvalidRequestException.class)
    public ResponseEntity<ApiError> handleInvalidRequest(
            InvalidRequestException exception) {

        return ResponseEntity
                .badRequest()
                .body(new ApiError(
                        "INVALID_REQUEST",
                        exception.getMessage()
                ));
    }

    @ExceptionHandler({
            MethodArgumentNotValidException.class,
            ConstraintViolationException.class
    })
    public ResponseEntity<ApiError> handleValidation() {

        return ResponseEntity
                .badRequest()
                .body(new ApiError(
                        "VALIDATION_ERROR",
                        "Payment request failed validation"
                ));
    }

    @ExceptionHandler({
            HttpMessageNotReadableException.class,
            MethodArgumentTypeMismatchException.class
    })
    public ResponseEntity<ApiError> handleMalformedRequest() {

        return ResponseEntity
                .badRequest()
                .body(new ApiError(
                        "MALFORMED_REQUEST",
                        "Invalid request body or parameter"
                ));
    }
}