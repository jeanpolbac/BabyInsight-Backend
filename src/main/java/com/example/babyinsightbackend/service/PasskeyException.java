package com.example.babyinsightbackend.service;

/**
 * Raised when a WebAuthn ceremony cannot be completed: bad response, unknown or expired
 * ceremony, or a failed verification.
 */
public class PasskeyException extends RuntimeException {

    public PasskeyException(String message) {
        super(message);
    }

    public PasskeyException(String message, Throwable cause) {
        super(message, cause);
    }
}
