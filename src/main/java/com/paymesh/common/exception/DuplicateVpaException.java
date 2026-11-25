package com.paymesh.common.exception;

public class DuplicateVpaException extends RuntimeException {

    public DuplicateVpaException(String vpa) {
        super("An account already exists with VPA: " + vpa);
    }
}