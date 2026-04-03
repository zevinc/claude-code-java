package com.anthropic.claudecode.engine.context;

import com.anthropic.claudecode.engine.conversation.CompactionStrategy;
import com.anthropic.claudecode.services.api.AnthropicClient;
import com.anthropic.claudecode.services.api.ApiTypes;
import com.anthropic.claudecode.utils.tokens.TokenCounter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * ContextManager - orchestrates context window management with compaction.
 * Bridges ContextWindowManager (tracking) and CompactionEngine (execution).
 */
public class ContextManager {
    private static final Logger log = LoggerFactory.getLogger(ContextManager.class);

    private final ContextWindowManager windowManager;
    private final CompactionStrategy.Engine compactionEngine;
    private final TokenCounter tokenCounter;

    public ContextManager(AnthropicClient apiClient, String model, TokenCounter tokenCounter) {
        this.tokenCounter = tokenCounter != null ? tokenCounter : new TokenCounter();
        this.windowManager = new ContextWindowManager(model, this.tokenCounter);
        this.compactionEngine = new CompactionStrategy.Engine(apiClient, model, this.tokenCounter);
    }

    public CompactCheckResult maybeCompact(List<ApiTypes.ApiMessage> messages, String systemPrompt) {
        String allContent = messages.stream().map(ApiTypes.ApiMessage::content).reduce("", (a, b) -> a + b);
        long systemTokens = systemPrompt != null ? tokenCounter.estimateTokens(systemPrompt) : 0;
        long totalTokens = tokenCounter.estimateTokens(allContent) + systemTokens;
        windowManager.updateContextTokens(totalTokens);

        var status = windowManager.getStatus();
        log.debug("Context: {}% ({}/{} tokens)", status.usagePercent(), status.currentTokens(), status.maxTokens());

        if (!status.shouldCompact()) return new CompactCheckResult(messages, false, null);

        log.info("Context at {}%, triggering compaction", status.usagePercent());

        CompactionStrategy.Strategy strategy;
        if (status.isNearLimit()) strategy = new CompactionStrategy.Full();
        else if (messages.size() > 30) strategy = new CompactionStrategy.Rolling(12);
        else strategy = new CompactionStrategy.Micro();

        var result = compactionEngine.compact(messages, strategy, systemPrompt);
        windowManager.recordCompaction(result.tokensAfter());
        return new CompactCheckResult(result.messages(), true, result);
    }

    public CompactionStrategy.CompactionResult forceCompact(List<ApiTypes.ApiMessage> messages,
                                                              CompactionStrategy.Strategy strategy, String systemPrompt) {
        var result = compactionEngine.compact(messages, strategy, systemPrompt);
        windowManager.recordCompaction(result.tokensAfter());
        return result;
    }

    public ContextWindowManager.ContextWindowStatus getStatus() { return windowManager.getStatus(); }
    public int getMaxOutputTokens() { return windowManager.getMaxOutputTokens(); }

    public record CompactCheckResult(List<ApiTypes.ApiMessage> messages, boolean compacted,
                                      CompactionStrategy.CompactionResult result) {}
}
