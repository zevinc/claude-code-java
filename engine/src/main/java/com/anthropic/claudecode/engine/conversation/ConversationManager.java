package com.anthropic.claudecode.engine.conversation;

import com.anthropic.claudecode.engine.execution.ToolExecutor;
import com.anthropic.claudecode.engine.stream.StreamHandler;
import com.anthropic.claudecode.services.api.AnthropicClient;
import com.anthropic.claudecode.services.api.ApiTypes;
import com.anthropic.claudecode.services.hooks.HookEngine;
import com.anthropic.claudecode.types.Hooks.HookEvent;
import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.ToolRegistry;
import com.anthropic.claudecode.types.*;
import com.anthropic.claudecode.utils.tokens.TokenCounter;
import com.anthropic.claudecode.types.Hooks.HookOutcome;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * ConversationManager - orchestrates the full conversation loop.
 * Manages: message history, API calls, stream processing, tool execution, and the iterative tool-use loop.
 */
public class ConversationManager {
    private static final Logger log = LoggerFactory.getLogger(ConversationManager.class);
    public static final int MAX_ITERATIONS = 25;
    public static final int COMPACT_THRESHOLD = 20;
    public static final int COMPACT_KEEP_RECENT = 6;

    private final AnthropicClient apiClient;
    private final ToolRegistry toolRegistry;
    private final ToolExecutor toolExecutor;
    private final HookEngine hookEngine;
    private final String model;
    private final String systemPrompt;
    private final int maxToolUseIterations;
    private final List<ApiTypes.ApiMessage> messages = new ArrayList<>();
    private final StreamHandler streamHandler = new StreamHandler();
    public final TokenCounter tokenCounter = new TokenCounter();

    public ConversationManager(AnthropicClient apiClient, ToolRegistry toolRegistry, ToolExecutor toolExecutor,
                               HookEngine hookEngine, String model, String systemPrompt, int maxToolUseIterations) {
        this.apiClient = apiClient;
        this.toolRegistry = toolRegistry;
        this.toolExecutor = toolExecutor;
        this.hookEngine = hookEngine;
        this.model = model != null ? model : "claude-sonnet-4-20250514";
        this.systemPrompt = systemPrompt;
        this.maxToolUseIterations = maxToolUseIterations > 0 ? maxToolUseIterations : MAX_ITERATIONS;
    }

    public ConversationManager(AnthropicClient apiClient, ToolRegistry toolRegistry, ToolExecutor toolExecutor) {
        this(apiClient, toolRegistry, toolExecutor, null, null, null, MAX_ITERATIONS);
    }

    @SuppressWarnings("unchecked")
    public ConversationTurnResult sendMessage(String userMessage, Consumer<String> onTextDelta,
                                               BiConsumer<String, String> onToolUse) {
        if (hookEngine != null) {
            var hookResult = hookEngine.execute(HookEvent.USER_PROMPT_SUBMIT,
                    Map.of("message", userMessage)).blockingGet();
            if (hookResult != null && hookResult.overallOutcome() == HookOutcome.BLOCKING) {
                return new ConversationTurnResult("", "Blocked by hook: " + hookResult.combinedMessage(), List.of(), 0, 0.0);
            }
        }

        messages.add(new ApiTypes.ApiMessage("user", userMessage));
        int iteration = 0;
        List<ToolExecutor.ToolExecutionResult> allToolResults = new ArrayList<>();
        String finalText = "";

        while (iteration < maxToolUseIterations) {
            iteration++;

            var request = new ApiTypes.MessageRequest(model, List.copyOf(messages), systemPrompt,
                    16000, buildToolList(), true);

            // Stream and collect
            List<StreamHandler.CompletedBlock> blocks = new ArrayList<>();
            String[] streamError = {null};

            streamHandler.process(apiClient.streamMessage(request))
                    .blockingForEach(output -> {
                        switch (output) {
                            case StreamHandler.StreamOutput.TextDelta td -> { if (onTextDelta != null) onTextDelta.accept(td.text()); }
                            case StreamHandler.StreamOutput.ToolUseStart tu -> { if (onToolUse != null) onToolUse.accept(tu.toolName(), tu.toolUseId()); }
                            case StreamHandler.StreamOutput.Completed c -> blocks.addAll(c.blocks());
                            case StreamHandler.StreamOutput.StreamError e -> streamError[0] = e.message();
                            default -> {}
                        }
                    });

            if (streamError[0] != null)
                return new ConversationTurnResult("", streamError[0], allToolResults, iteration, 0.0);

            var textBlocks = blocks.stream().filter(b -> b instanceof StreamHandler.CompletedBlock.Text).map(b -> ((StreamHandler.CompletedBlock.Text) b).text()).toList();
            var toolUseBlocks = blocks.stream().filter(b -> b instanceof StreamHandler.CompletedBlock.ToolUse).map(b -> (StreamHandler.CompletedBlock.ToolUse) b).toList();
            String responseText = String.join("", textBlocks);
            messages.add(new ApiTypes.ApiMessage("assistant", responseText));

            if (toolUseBlocks.isEmpty()) { finalText = responseText; break; }

            List<String> toolResultTexts = new ArrayList<>();
            for (var toolBlock : toolUseBlocks) {
                log.info("Executing tool: {} ({})", toolBlock.name(), toolBlock.id());
                var context = createToolContext();
                var parentMessage = new Message.Assistant("msg_" + System.currentTimeMillis(),
                        Instant.now().toString(), List.of(new ContentBlock.Text(responseText)), null, null, null);
                Tool.CanUseToolFn canUseTool = (n, i) -> new Permission.PermissionResult.Allow();
                var result = toolExecutor.execute(toolBlock.name(), toolBlock.input(), context, canUseTool, parentMessage, null);
                allToolResults.add(result);
                toolResultTexts.add("[" + toolBlock.name() + "]: " + (result.isError() ? "Error: " + result.error() : (result.output() != null ? result.output() : "OK")));
            }
            messages.add(new ApiTypes.ApiMessage("user", String.join("\n\n", toolResultTexts)));
            finalText = responseText;
        }

        return new ConversationTurnResult(finalText, null, allToolResults, iteration, 0.0);
    }

    public List<ApiTypes.ApiMessage> getHistory() { return List.copyOf(messages); }
    public void clearHistory() { messages.clear(); }

    private List<ApiTypes.ApiTool> buildToolList() {
        return toolRegistry.getEnabledTools().stream()
                .map(t -> new ApiTypes.ApiTool(t.name(), t.inputJSONSchema().description() != null ? t.inputJSONSchema().description() : "", t.inputJSONSchema().schema()))
                .toList();
    }

    private Tool.ToolUseContext createToolContext() {
        return new Tool.ToolUseContext(
                new Tool.ToolUseOptions(false, model, toolRegistry.getEnabledTools(), false, false, null, null, null),
                Tool.AppState::new, s -> s, List.of());
    }

    public record ConversationTurnResult(String text, String error, List<ToolExecutor.ToolExecutionResult> toolResults,
                                          int iterations, double costUsd) {}
}
