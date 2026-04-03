package com.anthropic.claudecode.utils.tokens;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Token counter - tracks token usage with thread-safe atomic counters
 * 令牌计数器 - 使用线程安全的原子计数器跟踪令牌使用
 */
public class TokenCounter {
    private static final Logger log = LoggerFactory.getLogger(TokenCounter.class);

    // Approximate characters per token
    private static final double CHARS_PER_TOKEN = 4.0;
    private static final double CJK_CHARS_PER_TOKEN = 1.5;

    private final AtomicLong inputTokens = new AtomicLong(0);
    private final AtomicLong outputTokens = new AtomicLong(0);
    private final AtomicLong cacheReadTokens = new AtomicLong(0);
    private final AtomicLong cacheCreateTokens = new AtomicLong(0);
    private final AtomicLong apiCalls = new AtomicLong(0);

    // ─── Types ──────────────────────────────────────────────

    public record TokenUsageSummary(
        long inputTokens,
        long outputTokens,
        long cacheReadTokens,
        long cacheCreateTokens,
        long apiCalls
    ) {}

    public record ModelPricing(
        double inputPerMillion,
        double outputPerMillion,
        double cacheReadPerMillion,
        double cacheCreatePerMillion
    ) {}

    public record CostBreakdown(
        double inputCost,
        double outputCost,
        double cacheReadCost,
        double cacheCreateCost,
        double totalCost,
        String model
    ) {}

    // ─── Token estimation ───────────────────────────────────

    /**
     * Estimate token count with CJK awareness
     */
    public static int estimateTokens(String text) {
        if (text == null || text.isEmpty()) return 0;

        int cjkCount = 0;
        int otherCount = 0;
        for (int i = 0; i < text.length(); i++) {
            if (isCJK(text.charAt(i))) {
                cjkCount++;
            } else {
                otherCount++;
            }
        }

        return (int) Math.ceil(cjkCount / CJK_CHARS_PER_TOKEN + otherCount / CHARS_PER_TOKEN);
    }

    private static boolean isCJK(char c) {
        Character.UnicodeBlock block = Character.UnicodeBlock.of(c);
        return block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS
            || block == Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS
            || block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A
            || block == Character.UnicodeBlock.HIRAGANA
            || block == Character.UnicodeBlock.KATAKANA
            || block == Character.UnicodeBlock.HANGUL_SYLLABLES;
    }

    // ─── Recording ──────────────────────────────────────────

    public void recordUsage(long input, long output, long cacheRead, long cacheCreate) {
        inputTokens.addAndGet(input);
        outputTokens.addAndGet(output);
        cacheReadTokens.addAndGet(cacheRead);
        cacheCreateTokens.addAndGet(cacheCreate);
        apiCalls.incrementAndGet();
    }

    // ─── Accessors ──────────────────────────────────────────

    public long getInputTokens() { return inputTokens.get(); }
    public long getOutputTokens() { return outputTokens.get(); }
    public long getCacheReadTokens() { return cacheReadTokens.get(); }
    public long getCacheCreateTokens() { return cacheCreateTokens.get(); }
    public long getApiCalls() { return apiCalls.get(); }

    public TokenUsageSummary getSummary() {
        return new TokenUsageSummary(
            inputTokens.get(), outputTokens.get(),
            cacheReadTokens.get(), cacheCreateTokens.get(), apiCalls.get()
        );
    }

    public void reset() {
        inputTokens.set(0);
        outputTokens.set(0);
        cacheReadTokens.set(0);
        cacheCreateTokens.set(0);
        apiCalls.set(0);
    }

    // ═══════════════════════════════════════════════════════
    // CostCalculator - static cost calculation utility
    // ═══════════════════════════════════════════════════════

    public static final class CostCalculator {
        private CostCalculator() {}

        private static final Map<String, ModelPricing> PRICING = Map.of(
            "claude-sonnet-4-20250514", new ModelPricing(3.0, 15.0, 0.3, 3.75),
            "claude-opus-4-20250514", new ModelPricing(15.0, 75.0, 1.5, 18.75),
            "claude-haiku-4-20250514", new ModelPricing(0.25, 1.25, 0.025, 0.3),
            "claude-3-5-sonnet-20241022", new ModelPricing(3.0, 15.0, 0.3, 3.75),
            "claude-3-5-haiku-20241022", new ModelPricing(0.8, 4.0, 0.08, 1.0),
            "claude-3-opus-20240229", new ModelPricing(15.0, 75.0, 1.5, 18.75)
        );

        public static CostBreakdown calculate(TokenUsageSummary usage, String model) {
            ModelPricing pricing = getPricing(model);
            double inputCost = usage.inputTokens() * pricing.inputPerMillion() / 1_000_000.0;
            double outputCost = usage.outputTokens() * pricing.outputPerMillion() / 1_000_000.0;
            double cacheReadCost = usage.cacheReadTokens() * pricing.cacheReadPerMillion() / 1_000_000.0;
            double cacheCreateCost = usage.cacheCreateTokens() * pricing.cacheCreatePerMillion() / 1_000_000.0;
            double total = inputCost + outputCost + cacheReadCost + cacheCreateCost;
            return new CostBreakdown(inputCost, outputCost, cacheReadCost, cacheCreateCost, total, model);
        }

        public static String formatCost(double cost) {
            if (cost < 0.01) return String.format("$%.4f", cost);
            return String.format("$%.2f", cost);
        }

        private static ModelPricing getPricing(String model) {
            // Try exact match first, then prefix match
            if (PRICING.containsKey(model)) return PRICING.get(model);
            for (var entry : PRICING.entrySet()) {
                if (model.startsWith(entry.getKey().substring(0, Math.min(entry.getKey().length(), 10)))) {
                    return entry.getValue();
                }
            }
            // Default to Sonnet pricing
            return new ModelPricing(3.0, 15.0, 0.3, 3.75);
        }
    }
}
