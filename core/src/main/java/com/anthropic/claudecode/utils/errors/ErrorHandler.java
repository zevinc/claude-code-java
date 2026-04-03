package com.anthropic.claudecode.utils.errors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;

/**
 * Error handler - categorizes and formats errors for user display
 * 错误处理器 - 对错误进行分类和格式化以供用户显示
 */
public final class ErrorHandler {
    private ErrorHandler() {}

    private static final Logger log = LoggerFactory.getLogger(ErrorHandler.class);

    public enum ErrorCategory {
        NETWORK_TIMEOUT, NETWORK_CONNECT, NETWORK_DNS, IO, PERMISSION, RESOURCE,
        VALIDATION, STATE, RATE_LIMIT, AUTH, CONTEXT_TOO_LONG, OVERLOADED, UNKNOWN
    }

    public record ErrorContext(String operation, String toolName, boolean includeStackTrace) {
        public ErrorContext(String operation) { this(operation, null, false); }
    }

    public record ErrorResult(
        ErrorCategory category,
        String message,
        String technicalDetail,
        String stackTrace,
        List<String> recoveryActions,
        boolean retryable
    ) {}

    /**
     * Handle error and produce user-friendly result
     */
    public static ErrorResult handle(Throwable error, ErrorContext context) {
        ErrorCategory category = categorize(error);
        String message = getUserMessage(category, error, context);
        List<String> recovery = getRecoveryActions(category);
        boolean retryable = isRetryable(category);
        String stack = context.includeStackTrace() ? getStackTrace(error) : null;

        return new ErrorResult(category, message, error.getMessage(), stack, recovery, retryable);
    }

    /**
     * Categorize error by type
     */
    public static ErrorCategory categorize(Throwable error) {
        if (error instanceof SocketTimeoutException) return ErrorCategory.NETWORK_TIMEOUT;
        if (error instanceof UnknownHostException) return ErrorCategory.NETWORK_DNS;
        if (error instanceof java.net.ConnectException) return ErrorCategory.NETWORK_CONNECT;
        if (error instanceof java.io.IOException) return ErrorCategory.IO;
        if (error instanceof SecurityException) return ErrorCategory.PERMISSION;
        if (error instanceof OutOfMemoryError) return ErrorCategory.RESOURCE;
        if (error instanceof IllegalArgumentException) return ErrorCategory.VALIDATION;
        if (error instanceof IllegalStateException) return ErrorCategory.STATE;

        String msg = error.getMessage() != null ? error.getMessage().toLowerCase() : "";
        if (msg.contains("rate limit") || msg.contains("429")) return ErrorCategory.RATE_LIMIT;
        if (msg.contains("unauthorized") || msg.contains("401") || msg.contains("403")) return ErrorCategory.AUTH;
        if (msg.contains("context") && msg.contains("long")) return ErrorCategory.CONTEXT_TOO_LONG;
        if (msg.contains("overloaded") || msg.contains("529")) return ErrorCategory.OVERLOADED;

        return ErrorCategory.UNKNOWN;
    }

    private static String getUserMessage(ErrorCategory category, Throwable error, ErrorContext context) {
        String prefix = context.toolName() != null
            ? String.format("Error in %s (%s)", context.operation(), context.toolName())
            : String.format("Error in %s", context.operation());

        return switch (category) {
            case NETWORK_TIMEOUT -> prefix + ": Request timed out. Check your network connection.";
            case NETWORK_CONNECT -> prefix + ": Unable to connect. Check your network and proxy settings.";
            case NETWORK_DNS -> prefix + ": DNS resolution failed. Check your network connection.";
            case IO -> prefix + ": I/O error: " + error.getMessage();
            case PERMISSION -> prefix + ": Permission denied: " + error.getMessage();
            case RESOURCE -> prefix + ": Resource exhausted (memory/disk).";
            case VALIDATION -> prefix + ": Invalid input: " + error.getMessage();
            case STATE -> prefix + ": Invalid state: " + error.getMessage();
            case RATE_LIMIT -> prefix + ": Rate limited. Please wait and try again.";
            case AUTH -> prefix + ": Authentication failed. Check your API key.";
            case CONTEXT_TOO_LONG -> prefix + ": Context too long. Try compacting the conversation.";
            case OVERLOADED -> prefix + ": API is overloaded. Please retry in a moment.";
            case UNKNOWN -> prefix + ": " + error.getMessage();
        };
    }

    private static List<String> getRecoveryActions(ErrorCategory category) {
        var actions = new ArrayList<String>();
        switch (category) {
            case NETWORK_TIMEOUT, NETWORK_CONNECT, NETWORK_DNS -> {
                actions.add("Check your internet connection");
                actions.add("Check proxy settings if applicable");
                actions.add("Try again in a few seconds");
            }
            case RATE_LIMIT -> {
                actions.add("Wait a moment before retrying");
                actions.add("Consider reducing request frequency");
            }
            case AUTH -> {
                actions.add("Verify your API key with: echo $ANTHROPIC_API_KEY");
                actions.add("Set API key: export ANTHROPIC_API_KEY=your-key");
            }
            case CONTEXT_TOO_LONG -> {
                actions.add("Use /compact to summarize the conversation");
                actions.add("Start a new conversation with /clear");
            }
            case OVERLOADED -> {
                actions.add("Wait a few seconds and retry");
            }
            default -> {}
        }
        return List.copyOf(actions);
    }

    private static boolean isRetryable(ErrorCategory category) {
        return switch (category) {
            case NETWORK_TIMEOUT, NETWORK_CONNECT, NETWORK_DNS, RATE_LIMIT, OVERLOADED -> true;
            default -> false;
        };
    }

    private static String getStackTrace(Throwable error) {
        StringWriter sw = new StringWriter();
        error.printStackTrace(new PrintWriter(sw));
        return sw.toString();
    }
}
