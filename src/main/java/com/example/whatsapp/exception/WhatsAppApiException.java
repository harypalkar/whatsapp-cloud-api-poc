package com.example.whatsapp.exception;

public class WhatsAppApiException extends RuntimeException {

    private final int statusCode;
    private final String metaErrorCode;
    private final boolean retryable;

    public WhatsAppApiException(String message, int statusCode) {
        this(message, statusCode, null, true);
    }

    public WhatsAppApiException(String message, int statusCode, String metaErrorCode, boolean retryable) {
        super(message);
        this.statusCode = statusCode;
        this.metaErrorCode = metaErrorCode;
        this.retryable = retryable;
    }

    public int getStatusCode() {
        return statusCode;
    }

    public String getMetaErrorCode() {
        return metaErrorCode;
    }

    public boolean isRetryable() {
        return retryable;
    }
}
