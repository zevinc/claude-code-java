package com.anthropic.claudecode.services.api;

/**
 * API exception with status code and retry info
 * 带状态码和重试信息的 API 异常
 */
public class ApiException extends RuntimeException {
    private final int statusCode;
    private final Long retryAfterMs;
    private final String errorType;

    public ApiException(String message, int statusCode, Long retryAfterMs, String errorType) {
        super("HTTP " + statusCode + ": " + message);
        this.statusCode = statusCode;
        this.retryAfterMs = retryAfterMs;
        this.errorType = errorType;
    }

    public ApiException(String message, int statusCode) {
        this(message, statusCode, null, null);
    }

    public int getStatusCode() { return statusCode; }
    public Long getRetryAfterMs() { return retryAfterMs; }
    public String getErrorType() { return errorType; }
}
