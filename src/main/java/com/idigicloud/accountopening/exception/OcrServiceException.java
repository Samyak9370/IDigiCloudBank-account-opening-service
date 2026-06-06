package com.idigicloud.accountopening.exception;

/**
 * Thrown when the Python OCR service returns a failure response
 * or is unreachable after exhausting retries.
 *
 * NOTE: In the current implementation, OCR failures are gracefully handled
 * by returning a fallback response (not throwing). This exception is provided
 * for future use where strict OCR failure handling is required.
 */
public class OcrServiceException extends RuntimeException {

    public OcrServiceException(String message) {
        super(message);
    }

    public OcrServiceException(String message, Throwable cause) {
        super(message, cause);
    }
}
