package com.anthropic.claudecode.engine.message;

import com.anthropic.claudecode.services.api.ApiTypes;
import com.anthropic.claudecode.tools.Tool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToIntFunction;

/**
 * MessageBuilder - builds API request messages from conversation state.
 * Handles: tool definitions, system prompt assembly, message formatting, and cache control.
 */
public class MessageBuilder {
    private static final Logger log = LoggerFactory.getLogger(MessageBuilder.class);
    public static final int MAX_RESULT_LENGTH = 20_000;
    public static final int KEEP_LAST_MESSAGES = 4;

    public String buildSystemPrompt(String basePrompt, String toolDescriptions,
                                     String claudeMdContent, String additionalInstructions) {
        List<String> parts = new ArrayList<>();
        parts.add(basePrompt);
        if (toolDescriptions != null) parts.add("# Available Tools\n" + toolDescriptions);
        if (claudeMdContent != null) parts.add("# Project Instructions\n" + claudeMdContent);
        if (additionalInstructions != null) parts.add(additionalInstructions);
        return String.join("\n\n", parts);
    }

    public List<ApiTypes.ApiTool> buildToolDefinitions(List<Tool<?, ?>> tools) {
        return tools.stream()
                .filter(Tool::isEnabled)
                .map(t -> new ApiTypes.ApiTool(t.name(),
                        t.inputJSONSchema().description() != null ? t.inputJSONSchema().description() : "",
                        t.inputJSONSchema().schema()))
                .toList();
    }

    public ApiTypes.ApiMessage buildToolResultMessage(List<ToolResultEntry> results) {
        String content = results.stream()
                .map(e -> (e.isError ? "[ERROR] " : "[OK] ") + e.toolName + ": "
                        + e.output.substring(0, Math.min(MAX_RESULT_LENGTH, e.output.length())))
                .reduce((a, b) -> a + "\n\n" + b).orElse("");
        return new ApiTypes.ApiMessage("user", content);
    }

    public List<ApiTypes.ApiMessage> truncateMessages(List<ApiTypes.ApiMessage> messages,
                                                       int maxTokensBudget,
                                                       ToIntFunction<String> estimateTokens) {
        if (messages.isEmpty()) return messages;

        int totalTokens = 0;
        List<ApiTypes.ApiMessage> result = new ArrayList<>();

        var keepFirst = messages.subList(0, 1);
        int lastKeep = Math.min(KEEP_LAST_MESSAGES, messages.size() - 1);
        var keepLast = messages.subList(messages.size() - lastKeep, messages.size());
        var middle = messages.subList(1, messages.size() - lastKeep);

        for (var msg : keepFirst) { totalTokens += estimateTokens.applyAsInt(msg.content()); result.add(msg); }

        List<ApiTypes.ApiMessage> includedMiddle = new ArrayList<>();
        for (int i = middle.size() - 1; i >= 0; i--) {
            int tokens = estimateTokens.applyAsInt(middle.get(i).content());
            if (totalTokens + tokens < maxTokensBudget) {
                totalTokens += tokens;
                includedMiddle.add(0, middle.get(i));
            } else break;
        }
        result.addAll(includedMiddle);
        for (var msg : keepLast) { totalTokens += estimateTokens.applyAsInt(msg.content()); result.add(msg); }

        if (result.size() < messages.size())
            log.info("Truncated {} messages to fit token budget", messages.size() - result.size());
        return result;
    }

    public record ToolResultEntry(String toolName, String output, boolean isError) {
        public ToolResultEntry(String toolName, String output) { this(toolName, output, false); }
    }
}
