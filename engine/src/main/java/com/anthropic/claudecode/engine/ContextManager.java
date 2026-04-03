package com.anthropic.claudecode.engine;

import com.anthropic.claudecode.types.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Legacy context manager - handles conversation context window management.
 * Manages conversation messages to fit within model token limits.
 */
public class ContextManager {
    private static final Logger log = LoggerFactory.getLogger(ContextManager.class);
    public static final int DEFAULT_MAX_CONTEXT_TOKENS = 200000;
    public static final double DEFAULT_COMPACT_THRESHOLD = 0.8;
    public static final int KEEP_RECENT_COUNT = 10;
    public static final int CHARS_PER_TOKEN = 4;

    private final int maxContextTokens;
    private final double compactThreshold;
    private int lastCompactBoundary = 0;
    private int compactCount = 0;

    public ContextManager(int maxContextTokens, double compactThreshold) {
        this.maxContextTokens = maxContextTokens;
        this.compactThreshold = compactThreshold;
    }

    public ContextManager() { this(DEFAULT_MAX_CONTEXT_TOKENS, DEFAULT_COMPACT_THRESHOLD); }

    public CompactResult maybeCompact(List<Message> messages) {
        int estimatedTokens = estimateTokenCount(messages);
        if (estimatedTokens < maxContextTokens * compactThreshold)
            return new CompactResult(messages, false, 0);
        log.info("Context approaching limit ({} tokens), compacting...", estimatedTokens);
        return compact(messages);
    }

    public CompactResult compact(List<Message> messages) {
        if (messages.size() <= KEEP_RECENT_COUNT * 2) return new CompactResult(messages, false, 0);

        var recentMessages = messages.subList(messages.size() - KEEP_RECENT_COUNT * 2, messages.size());
        var olderMessages = messages.subList(0, messages.size() - KEEP_RECENT_COUNT * 2);

        String summary = buildSummary(olderMessages);
        var summaryMessage = new Message.System(UUID.randomUUID().toString(), Instant.now().toString(),
                "notification", "[Context compacted: " + olderMessages.size() + " messages summarized]\n" + summary, false);

        var compacted = new java.util.ArrayList<Message>();
        compacted.add(summaryMessage);
        compacted.addAll(recentMessages);
        lastCompactBoundary = 1;
        compactCount++;

        log.info("Compacted {} messages into summary, kept {} recent messages", olderMessages.size(), recentMessages.size());
        return new CompactResult(compacted, true, olderMessages.size());
    }

    public int estimateTokenCount(List<Message> messages) {
        return messages.stream().mapToInt(message -> {
            int textLength = switch (message) {
                case Message.User u -> u.content().stream().mapToInt(block -> switch (block) {
                    case ContentBlock.Text t -> t.text().length();
                    case ContentBlock.ToolResult tr -> tr.content().stream().mapToInt(rc -> switch (rc) {
                        case ToolResultContent.Text txt -> txt.text().length();
                        case ToolResultContent.Image img -> 1000;
                    }).sum();
                    default -> 100;
                }).sum();
                case Message.Assistant a -> a.content().stream().mapToInt(block -> switch (block) {
                    case ContentBlock.Text t -> t.text().length();
                    case ContentBlock.ToolUse tu -> 200;
                    default -> 100;
                }).sum();
                case Message.System s -> s.content().length();
                case Message.Progress p -> 100;
                case Message.Attachment att -> 200;
                case Message.Tombstone t -> 0;
            };
            return textLength / CHARS_PER_TOKEN;
        }).sum();
    }

    private String buildSummary(List<Message> messages) {
        var sb = new StringBuilder();
        int userCount = 0, assistantCount = 0, toolUseCount = 0;

        for (var message : messages) {
            switch (message) {
                case Message.User u -> userCount++;
                case Message.Assistant a -> {
                    assistantCount++;
                    toolUseCount += a.content().stream().filter(b -> b instanceof ContentBlock.ToolUse).count();
                }
                default -> {}
            }
        }

        sb.append("Previous conversation: ").append(userCount).append(" user messages, ")
                .append(assistantCount).append(" assistant responses\n");
        if (toolUseCount > 0) sb.append("Tool uses: ").append(toolUseCount).append(" tool executions\n");

        var importantMessages = messages.stream().filter(msg -> switch (msg) {
            case Message.User u -> u.content().stream().anyMatch(b -> b instanceof ContentBlock.Text);
            case Message.Assistant a -> a.content().stream().anyMatch(b -> b instanceof ContentBlock.Text t && t.text().length() > 100);
            default -> false;
        }).toList();

        var last5 = importantMessages.subList(Math.max(0, importantMessages.size() - 5), importantMessages.size());
        for (var msg : last5) {
            switch (msg) {
                case Message.User u -> {
                    String text = u.content().stream().filter(b -> b instanceof ContentBlock.Text)
                            .map(b -> ((ContentBlock.Text) b).text()).reduce((a, b) -> a + " " + b).orElse("");
                    sb.append("User: ").append(text, 0, Math.min(200, text.length())).append("...\n");
                }
                case Message.Assistant a -> {
                    String text = a.content().stream().filter(b -> b instanceof ContentBlock.Text)
                            .map(b -> ((ContentBlock.Text) b).text()).reduce((a2, b) -> a2 + " " + b).orElse("");
                    sb.append("Assistant: ").append(text, 0, Math.min(200, text.length())).append("...\n");
                }
                default -> {}
            }
        }
        return sb.toString();
    }

    public record CompactResult(List<Message> messages, boolean compacted, int removedCount) {}
}
