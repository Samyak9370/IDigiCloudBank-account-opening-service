package com.idigicloud.accountopening.exception;

/**
 * Thrown when the Python KYC Verify service returns a hard failure.
 *
 * NOTE: In the current implementation, KYC failures are gracefully handled
 * by returning a mock-approved fallback (to avoid blocking development).
 * In production, you may choose to throw this exception instead.
 */
public class KycServiceException extends RuntimeException {

    public KycServiceException(String message) {
        super(message);
    }

    public KycServiceException(String message, Throwable cause) {
        super(message, cause);
    }
}
