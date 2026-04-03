package com.anthropic.claudecode.engine.conversation;

import com.anthropic.claudecode.services.api.AnthropicClient;
import com.anthropic.claudecode.services.api.ApiTypes;
import com.anthropic.claudecode.utils.tokens.TokenCounter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * CompactionStrategy - defines how conversation history is compacted.
 * CompactionEngine - executes compaction strategies.
 */
public final class CompactionStrategy {
    private CompactionStrategy() {}

    // Strategy types
    public sealed interface Strategy permits Full, Partial, Micro, Rolling {}
    public record Full(String instruction) implements Strategy { public Full() { this(null); } }
    public record Partial(int upToIndex, String instruction) implements Strategy {}
    public record Micro() implements Strategy {}
    public record Rolling(int keepRecentCount) implements Strategy { public Rolling() { this(10); } }

    // CompactionEngine
    public static class Engine {
        private static final Logger log = LoggerFactory.getLogger(Engine.class);
        private static final int KEEP_RECENT = 6;
        private static final int MICRO_TRIM_THRESHOLD = 3000;
        private static final int MICRO_KEEP_HEAD = 1000;
        private static final int MICRO_KEEP_TAIL = 500;

        private final AnthropicClient apiClient;
        private final String model;
        private final TokenCounter tokenCounter;

        public Engine(AnthropicClient apiClient, String model, TokenCounter tokenCounter) {
            this.apiClient = apiClient;
            this.model = model != null ? model : "claude-sonnet-4-20250514";
            this.tokenCounter = tokenCounter != null ? tokenCounter : new TokenCounter();
        }

        public CompactionResult compact(List<ApiTypes.ApiMessage> messages, Strategy strategy, String systemPrompt) {
            log.info("Compacting {} messages with strategy: {}", messages.size(), strategy.getClass().getSimpleName());
            long before = messages.stream().mapToLong(m -> tokenCounter.estimateTokens(
                    m.content().substring(0, Math.min(500, m.content().length())))).sum();

            List<ApiTypes.ApiMessage> compacted = switch (strategy) {
                case Full f -> compactFull(messages, f.instruction());
                case Partial p -> compactPartial(messages, p.upToIndex(), p.instruction());
                case Micro m -> compactMicro(messages);
                case Rolling r -> compactRolling(messages, r.keepRecentCount());
            };

            long after = compacted.stream().mapToLong(m -> tokenCounter.estimateTokens(
                    m.content().substring(0, Math.min(500, m.content().length())))).sum();
            log.info("Compaction: {} -> {} tokens ({} -> {} messages)", before, after, messages.size(), compacted.size());
            return new CompactionResult(compacted, messages.size(), compacted.size(), before, after, strategy.getClass().getSimpleName());
        }

        private List<ApiTypes.ApiMessage> compactFull(List<ApiTypes.ApiMessage> messages, String instruction) {
            if (messages.size() <= KEEP_RECENT) return messages;
            var toSummarize = messages.subList(0, messages.size() - KEEP_RECENT);
            var toKeep = messages.subList(messages.size() - KEEP_RECENT, messages.size());
            String summary = generateSummary(toSummarize, instruction);
            List<ApiTypes.ApiMessage> result = new ArrayList<>();
            if (!summary.isBlank()) {
                result.add(new ApiTypes.ApiMessage("user", "[Previous Context Summary]\n" + summary));
                result.add(new ApiTypes.ApiMessage("assistant", "I understand the context from our previous conversation. How can I continue helping you?"));
            }
            result.addAll(toKeep);
            return result;
        }

        private List<ApiTypes.ApiMessage> compactPartial(List<ApiTypes.ApiMessage> messages, int upToIndex, String instruction) {
            int idx = Math.max(0, Math.min(upToIndex, messages.size()));
            if (idx <= 1) return messages;
            String summary = generateSummary(messages.subList(0, idx), instruction);
            List<ApiTypes.ApiMessage> result = new ArrayList<>();
            if (!summary.isBlank()) {
                result.add(new ApiTypes.ApiMessage("user", "[Context Summary (messages 1-" + idx + ")]\n" + summary));
                result.add(new ApiTypes.ApiMessage("assistant", "Understood. I have context from our earlier conversation."));
            }
            result.addAll(messages.subList(idx, messages.size()));
            return result;
        }

        private List<ApiTypes.ApiMessage> compactMicro(List<ApiTypes.ApiMessage> messages) {
            return messages.stream().map(msg -> {
                String content = msg.content();
                if (content.length() > MICRO_TRIM_THRESHOLD) {
                    String head = content.substring(0, MICRO_KEEP_HEAD);
                    String tail = content.substring(content.length() - MICRO_KEEP_TAIL);
                    int trimmed = content.length() - head.length() - tail.length();
                    return new ApiTypes.ApiMessage(msg.role(), head + "\n\n[... " + trimmed + " characters trimmed ...]\n\n" + tail);
                }
                return msg;
            }).toList();
        }

        private List<ApiTypes.ApiMessage> compactRolling(List<ApiTypes.ApiMessage> messages, int keepCount) {
            if (messages.size() <= keepCount) return messages;
            var toSummarize = messages.subList(0, messages.size() - keepCount);
            var toKeep = messages.subList(messages.size() - keepCount, messages.size());
            String summary = generateSummary(toSummarize, null);
            List<ApiTypes.ApiMessage> result = new ArrayList<>();
            if (!summary.isBlank()) {
                result.add(new ApiTypes.ApiMessage("user", "[Rolling Context]\n" + summary));
                result.add(new ApiTypes.ApiMessage("assistant", "Context retained. Continuing."));
            }
            result.addAll(toKeep);
            return result;
        }

        private String generateSummary(List<ApiTypes.ApiMessage> messages, String instruction) {
            String contextText = messages.stream()
                    .map(m -> m.role() + ": " + m.content().substring(0, Math.min(500, m.content().length())) + (m.content().length() > 500 ? "..." : ""))
                    .reduce((a, b) -> a + "\n" + b).orElse("");
            String summaryPrompt = instruction != null ? instruction
                    : "Summarize the following conversation context concisely, preserving key decisions, file paths, code changes, and important technical details.";
            var request = new ApiTypes.MessageRequest(model,
                    List.of(new ApiTypes.ApiMessage("user", summaryPrompt + "\n\n---\n" + contextText)),
                    null, 2000, null, false);
            try {
                var response = apiClient.sendMessage(request).blockingGet();
                if (response.content() != null && !response.content().isEmpty()) {
                    return response.content().get(0).path("text").asText("");
                }
                return "";
            } catch (Exception e) {
                log.error("Summary generation failed", e);
                return "";
            }
        }
    }

    // Compaction result
    public record CompactionResult(List<ApiTypes.ApiMessage> messages, int originalCount, int compactedCount,
                                    long tokensBefore, long tokensAfter, String strategy) {}
}
