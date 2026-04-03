package com.anthropic.claudecode.engine.context;

import com.anthropic.claudecode.utils.tokens.TokenCounter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * ContextWindowManager - tracks token usage against model context window limits,
 * triggers compaction when approaching limits.
 */
public class ContextWindowManager {
    private static final Logger log = LoggerFactory.getLogger(ContextWindowManager.class);
    public static final double COMPACT_THRESHOLD_RATIO = 0.75;
    public static final double NEAR_LIMIT_RATIO = 0.90;

    private final String model;
    private final TokenCounter tokenCounter;
    private long currentContextTokens;
    private int compactionCount;

    public ContextWindowManager(String model, TokenCounter tokenCounter) {
        this.model = model != null ? model : "claude-sonnet-4-20250514";
        this.tokenCounter = tokenCounter != null ? tokenCounter : new TokenCounter();
    }

    public ContextWindowManager() { this(null, null); }

    public long getMaxContextTokens() {
        return 200_000L; // All current models support 200k
    }

    public int getMaxOutputTokens() {
        String m = model.toLowerCase();
        if (m.contains("opus")) return 32_000;
        if (m.contains("haiku")) return 8_192;
        return 16_000; // sonnet and default
    }

    public void updateContextTokens(long tokens) { currentContextTokens = tokens; }

    public long estimateContextTokens(List<String> messages, String systemPrompt) {
        long total = systemPrompt != null ? tokenCounter.estimateTokens(systemPrompt) : 0;
        for (String msg : messages) total += tokenCounter.estimateTokens(msg);
        currentContextTokens = total;
        return total;
    }

    public boolean shouldCompact() {
        return currentContextTokens > (long) (getMaxContextTokens() * COMPACT_THRESHOLD_RATIO);
    }

    public boolean isNearLimit() {
        return currentContextTokens > (long) (getMaxContextTokens() * NEAR_LIMIT_RATIO);
    }

    public void recordCompaction(long newTokenCount) {
        compactionCount++;
        currentContextTokens = newTokenCount;
        log.info("Context compacted (count={}): {} tokens", compactionCount, newTokenCount);
    }

    public ContextWindowStatus getStatus() {
        long max = getMaxContextTokens();
        int usage = max > 0 ? (int) (currentContextTokens * 100.0 / max) : 0;
        return new ContextWindowStatus(currentContextTokens, max, usage, shouldCompact(), isNearLimit(), compactionCount);
    }

    public record ContextWindowStatus(long currentTokens, long maxTokens, int usagePercent,
                                       boolean shouldCompact, boolean isNearLimit, int compactionCount) {}
}
