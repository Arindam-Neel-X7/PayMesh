package com.paymesh.common.exception;

import jakarta.validation.ConstraintViolationException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log =
            LoggerFactory.getLogger(GlobalExceptionHandler.class);

    // ACCOUNT NOT FOUND

    @ExceptionHandler(AccountNotFoundException.class)
    public ProblemDetail handleAccountNotFound(
            AccountNotFoundException ex) {

        return buildProblem(
                HttpStatus.NOT_FOUND,
                "Account Not Found",
                ex.getMessage(),
                "ACCOUNT_NOT_FOUND"
        );
    }

    // DUPLICATE VPA

    @ExceptionHandler(DuplicateVpaException.class)
    public ProblemDetail handleDuplicateVpa(
            DuplicateVpaException ex) {

        return buildProblem(
                HttpStatus.CONFLICT,
                "Duplicate VPA",
                ex.getMessage(),
                "DUPLICATE_VPA"
        );
    }

    // INVALID ACCOUNT STATE

    @ExceptionHandler(InvalidAccountStateException.class)
    public ProblemDetail handleInvalidAccountState(
            InvalidAccountStateException ex) {

        return buildProblem(
                HttpStatus.CONFLICT,
                "Invalid Account State",
                ex.getMessage(),
                "INVALID_ACCOUNT_STATE"
        );
    }

    // REQUEST BODY VALIDATION

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleValidation(
            MethodArgumentNotValidException ex) {

        Map<String, String> errors = new LinkedHashMap<>();

        ex.getBindingResult()
                .getFieldErrors()
                .forEach(error ->
                        errors.putIfAbsent(
                                error.getField(),
                                error.getDefaultMessage()
                        ));

        ProblemDetail problem = buildProblem(
                HttpStatus.BAD_REQUEST,
                "Validation Failed",
                "One or more request fields are invalid",
                "VALIDATION_ERROR"
        );

        problem.setProperty("errors", errors);

        return problem;
    }

    // SERVICE METHOD VALIDATION

    @ExceptionHandler(ConstraintViolationException.class)
    public ProblemDetail handleConstraintViolation(
            ConstraintViolationException ex) {

        return buildProblem(
                HttpStatus.BAD_REQUEST,
                "Validation Failed",
                "One or more input values are invalid",
                "CONSTRAINT_VIOLATION"
        );
    }

    // INVALID UUID OR ENUM VALUE

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ProblemDetail handleTypeMismatch(
            MethodArgumentTypeMismatchException ex) {

        return buildProblem(
                HttpStatus.BAD_REQUEST,
                "Invalid Parameter",
                "Invalid value for parameter: " + ex.getName(),
                "INVALID_PARAMETER"
        );
    }

    // MALFORMED JSON

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ProblemDetail handleMalformedRequest(
            HttpMessageNotReadableException ex) {

        return buildProblem(
                HttpStatus.BAD_REQUEST,
                "Malformed Request",
                "The request body is missing or invalid",
                "MALFORMED_REQUEST"
        );
    }

    // CONCURRENT ACCOUNT MODIFICATION

    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ProblemDetail handleOptimisticLocking(
            OptimisticLockingFailureException ex) {

        log.warn("Concurrent account modification detected");

        return buildProblem(
                HttpStatus.CONFLICT,
                "Concurrent Modification",
                "The account was modified by another operation. Retry the request.",
                "CONCURRENT_MODIFICATION"
        );
    }

    // STANDARD ERROR RESPONSE BUILDER

    private ProblemDetail buildProblem(
            HttpStatus status,
            String title,
            String detail,
            String errorCode) {

        ProblemDetail problem =
                ProblemDetail.forStatusAndDetail(status, detail);

        problem.setTitle(title);
        problem.setProperty("errorCode", errorCode);
        problem.setProperty("timestamp", Instant.now().toString());

        return problem;
    }
}