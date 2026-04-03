package com.anthropic.claudecode.services.api;

import io.reactivex.rxjava3.core.Single;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.Set;
import java.util.function.Supplier;

/**
 * RetryPolicy - configurable retry with exponential backoff
 * RetryPolicy - 可配置的指数退避重试
 */
public class RetryPolicy {
    private static final Logger log = LoggerFactory.getLogger(RetryPolicy.class);

    private final int maxRetries;
    private final long baseDelayMs;
    private final long maxDelayMs;
    private final Set<Integer> retryableStatuses;

    public RetryPolicy(int maxRetries, long baseDelayMs, long maxDelayMs, Set<Integer> retryableStatuses) {
        this.maxRetries = maxRetries;
        this.baseDelayMs = baseDelayMs;
        this.maxDelayMs = maxDelayMs;
        this.retryableStatuses = retryableStatuses;
    }

    public RetryPolicy() {
        this(3, 1000L, 60_000L, Set.of(429, 500, 502, 503, 529));
    }

    /**
     * Execute with retry, returning a Single
     */
    public <T> Single<T> execute(Supplier<Single<T>> operation) {
        return operation.get().retry((attempt, error) -> {
            if (attempt > maxRetries) return false;

            if (error instanceof ApiException apiEx) {
                if (!retryableStatuses.contains(apiEx.getStatusCode())) return false;
                long delay = calculateDelay((int) attempt - 1, apiEx);
                log.warn("API error {}: {}. Retrying in {}ms (attempt {}/{})",
                    apiEx.getStatusCode(), apiEx.getMessage(), delay, attempt, maxRetries);
                Thread.sleep(delay);
                return true;
            }

            if (error instanceof IOException) {
                long delay = calculateDelay((int) attempt - 1, null);
                log.warn("IO error: {}. Retrying in {}ms (attempt {}/{})",
                    error.getMessage(), delay, attempt, maxRetries);
                Thread.sleep(delay);
                return true;
            }

            return false;
        });
    }

    /**
     * Execute synchronously with retry
     */
    public <T> T executeSync(Supplier<T> operation) throws Exception {
        Exception lastException = null;
        for (int attempt = 0; attempt <= maxRetries; attempt++) {
            try {
                return operation.get();
            } catch (ApiException e) {
                lastException = e;
                if (attempt >= maxRetries || !retryableStatuses.contains(e.getStatusCode())) throw e;
                long delay = calculateDelay(attempt, e);
                log.warn("API error {}: {}. Retrying in {}ms (attempt {}/{})",
                    e.getStatusCode(), e.getMessage(), delay, attempt + 1, maxRetries);
                Thread.sleep(delay);
            } catch (Exception e) {
                if (e instanceof ApiException) throw e;
                lastException = e;
                if (attempt >= maxRetries) throw e;
                long delay = calculateDelay(attempt, null);
                log.warn("Error: {}. Retrying in {}ms (attempt {}/{})",
                    e.getMessage(), delay, attempt + 1, maxRetries);
                Thread.sleep(delay);
            }
        }
        throw lastException != null ? lastException : new RuntimeException("Retry exhausted");
    }

    private long calculateDelay(int attempt, ApiException error) {
        if (error != null && error.getStatusCode() == 429 && error.getRetryAfterMs() != null) {
            return error.getRetryAfterMs();
        }
        long exponential = baseDelayMs * (1L << attempt);
        long jitter = (long) (Math.random() * baseDelayMs);
        return Math.min(exponential + jitter, maxDelayMs);
    }
}
