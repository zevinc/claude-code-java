package com.anthropic.claudecode.engine;

import com.anthropic.claudecode.services.api.AnthropicClient;
import com.anthropic.claudecode.services.api.ApiTypes;
import com.anthropic.claudecode.services.api.StreamEvent;
import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.ToolRegistry;
import com.anthropic.claudecode.types.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.reactivex.rxjava3.core.Flowable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * QueryEngine - core AI interaction loop.
 * Orchestrates the conversation flow: message submission -> streaming -> tool detection -> tool execution -> follow-up.
 */
public class QueryEngine {
    private static final Logger log = LoggerFactory.getLogger(QueryEngine.class);
    public static final int DEFAULT_MAX_TURNS = 100;
    public static final int DEFAULT_MAX_OUTPUT_TOKENS = 8192;

    private final AnthropicClient apiClient;
    private final ToolRegistry toolRegistry;

    public QueryEngine(AnthropicClient apiClient, ToolRegistry toolRegistry) {
        this.apiClient = apiClient;
        this.toolRegistry = toolRegistry;
    }

    public Flowable<QueryEvent> query(QueryParams params) {
        return Flowable.create(emitter -> {
            log.info("Starting query loop, model: {}", params.model);
            emitter.onNext(QueryEvent.QueryStarted.INSTANCE);

            var state = new QueryLoopState(new ArrayList<>(params.messages),
                    0, params.maxTurns != null ? params.maxTurns : DEFAULT_MAX_TURNS, 0, false);

            try {
                queryLoop(params, state, emitter::onNext);
            } catch (Exception e) {
                log.error("Query loop error", e);
                emitter.onNext(new QueryEvent.QueryError(e.getMessage() != null ? e.getMessage() : "Unknown error"));
            }
            emitter.onComplete();
        }, io.reactivex.rxjava3.core.BackpressureStrategy.BUFFER);
    }

    @SuppressWarnings("unchecked")
    private void queryLoop(QueryParams params, QueryLoopState state, Consumer<QueryEvent> emit) {
        while (true) {
            if (state.turnCount >= state.maxTurns) {
                log.warn("Max turns ({}) reached", state.maxTurns);
                emit.accept(new QueryEvent.QueryCompleted(TerminalReason.MAX_TURNS, state.turnCount));
                return;
            }

            var apiMessages = buildApiMessages(state.messages);
            var tools = buildToolDefinitions();
            var request = new ApiTypes.MessageRequest(params.model, apiMessages, params.systemPrompt,
                    params.maxOutputTokens != null ? params.maxOutputTokens : DEFAULT_MAX_OUTPUT_TOKENS, tools, true);

            emit.accept(new QueryEvent.RequestStarted(state.turnCount));

            // Stream API response
            List<ContentBlock> assistantContent = new ArrayList<>();
            List<ToolUseBlock> toolUseBlocks = new ArrayList<>();

            apiClient.streamMessage(request).blockingForEach(event -> {
                switch (event) {
                    case StreamEvent.MessageStart ms -> emit.accept(new QueryEvent.StreamEvt.MessageStarted(ms.messageId()));
                    case StreamEvent.ContentBlockStart cbs -> {
                        if ("text".equals(cbs.type())) emit.accept(new QueryEvent.StreamEvt.ContentBlockStarted(cbs.index(), cbs.type()));
                    }
                    case StreamEvent.ContentBlockDelta cbd -> emit.accept(new QueryEvent.StreamEvt.TextDelta(cbd.index(), cbd.delta()));
                    case StreamEvent.ContentBlockStop cbs -> emit.accept(new QueryEvent.StreamEvt.ContentBlockStopped(cbs.index()));
                    case StreamEvent.ToolUse tu -> {
                        toolUseBlocks.add(new ToolUseBlock(tu.id(), tu.name(), tu.input()));
                        assistantContent.add(new ContentBlock.ToolUse(tu.id(), tu.name(), tu.input()));
                        emit.accept(new QueryEvent.StreamEvt.ToolUseDetected(tu.id(), tu.name()));
                    }
                    case StreamEvent.Error err -> {
                        log.error("API stream error: {}", err.message());
                        emit.accept(new QueryEvent.QueryError(err.message()));
                    }
                    default -> { /* InputJsonDelta, Usage, MessageStop */ }
                }
            });

            var assistantMessage = new Message.Assistant(UUID.randomUUID().toString(), Instant.now().toString(),
                    assistantContent, params.model, StopReason.END_TURN, null);
            state.messages.add(assistantMessage);
            emit.accept(new QueryEvent.AssistantMessage(assistantMessage));

            if (toolUseBlocks.isEmpty()) {
                log.info("Query completed after {} turns", state.turnCount);
                emit.accept(new QueryEvent.QueryCompleted(TerminalReason.COMPLETED, state.turnCount));
                return;
            }

            // Execute tools
            List<ToolExecResult> toolResults = new ArrayList<>();
            for (var block : toolUseBlocks) {
                emit.accept(new QueryEvent.ToolExec.Started(block.id, block.name));
                var tool = toolRegistry.get(block.name);
                if (tool == null) {
                    toolResults.add(new ToolExecResult(block.id, List.of(new ToolResultContent.Text("Error: Unknown tool '" + block.name + "'")), true));
                    emit.accept(new QueryEvent.ToolExec.Completed(block.id, block.name, true));
                    continue;
                }

                try {
                    var typedTool = (Tool<Object, Object>) tool;
                    Object input = typedTool.parseInput(block.input);
                    var permResult = typedTool.checkPermissions(input, params.toolUseContext);
                    if (permResult instanceof Permission.PermissionResult.Deny d) {
                        toolResults.add(new ToolExecResult(block.id, List.of(new ToolResultContent.Text("Permission denied: " + d.message())), true));
                        emit.accept(new QueryEvent.ToolExec.Completed(block.id, block.name, true));
                        continue;
                    }

                    var validResult = typedTool.validateInput(input, params.toolUseContext);
                    if (validResult instanceof Tools.ValidationResult.Failure f) {
                        toolResults.add(new ToolExecResult(block.id, List.of(new ToolResultContent.Text("Validation error: " + f.message())), true));
                        emit.accept(new QueryEvent.ToolExec.Completed(block.id, block.name, true));
                        continue;
                    }

                    var toolResult = typedTool.call(input, params.toolUseContext, params.canUseTool, assistantMessage, null);
                    toolResults.add(new ToolExecResult(block.id, List.of(new ToolResultContent.Text(toolResult.output() != null ? toolResult.output().toString() : "OK")), toolResult.isError()));
                    emit.accept(new QueryEvent.ToolExec.Completed(block.id, block.name, toolResult.isError()));
                } catch (Exception e) {
                    log.error("Tool execution failed: {}", block.name, e);
                    toolResults.add(new ToolExecResult(block.id, List.of(new ToolResultContent.Text("Error: " + e.getMessage())), true));
                    emit.accept(new QueryEvent.ToolExec.Completed(block.id, block.name, true));
                }
            }

            List<ContentBlock> toolResultContent = toolResults.stream()
                    .map(r -> (ContentBlock) new ContentBlock.ToolResult(r.toolUseId, r.content, r.isError)).toList();
            var userMessage = new Message.User(UUID.randomUUID().toString(), Instant.now().toString(), toolResultContent);
            state.messages.add(userMessage);
            state.turnCount++;
            emit.accept(new QueryEvent.TurnCompleted(state.turnCount));
        }
    }

    private List<ApiTypes.ApiMessage> buildApiMessages(List<Message> messages) {
        List<ApiTypes.ApiMessage> result = new ArrayList<>();
        for (var msg : messages) {
            switch (msg) {
                case Message.User u -> result.add(new ApiTypes.ApiMessage("user",
                        u.content().stream().map(b -> switch (b) {
                            case ContentBlock.Text t -> t.text();
                            case ContentBlock.ToolResult tr -> "[Tool Result: " + tr.toolUseId() + "] " +
                                    tr.content().stream().map(rc -> switch (rc) {
                                        case ToolResultContent.Text txt -> txt.text();
                                        case ToolResultContent.Image i -> "[Image]";
                                    }).reduce((a, b2) -> a + "\n" + b2).orElse("");
                            default -> b.toString();
                        }).reduce((a, b) -> a + "\n" + b).orElse("")));
                case Message.Assistant a -> result.add(new ApiTypes.ApiMessage("assistant",
                        a.content().stream().map(b -> switch (b) {
                            case ContentBlock.Text t -> t.text();
                            case ContentBlock.ToolUse tu -> "[Tool: " + tu.name() + "]";
                            default -> b.toString();
                        }).reduce((a2, b) -> a2 + "\n" + b).orElse("")));
                default -> {}
            }
        }
        return result;
    }

    private List<ApiTypes.ApiTool> buildToolDefinitions() {
        return toolRegistry.getEnabledTools().stream()
                .map(t -> new ApiTypes.ApiTool(t.name(), t.inputJSONSchema().description() != null ? t.inputJSONSchema().description() : t.name(), t.inputJSONSchema().schema()))
                .toList();
    }

    // Internal types
    private static class QueryLoopState {
        final List<Message> messages; int turnCount; final int maxTurns;
        int maxOutputTokensRecoveryCount; boolean hasAttemptedReactiveCompact;
        QueryLoopState(List<Message> m, int tc, int mt, int morc, boolean harc) {
            messages = m; turnCount = tc; maxTurns = mt; maxOutputTokensRecoveryCount = morc; hasAttemptedReactiveCompact = harc;
        }
    }
    private record ToolUseBlock(String id, String name, ObjectNode input) {}
    private record ToolExecResult(String toolUseId, List<ToolResultContent> content, boolean isError) {}

    // Query parameters
    public record QueryParams(List<Message> messages, String systemPrompt, String model,
                               Tool.ToolUseContext toolUseContext, Tool.CanUseToolFn canUseTool,
                               Integer maxOutputTokens, Integer maxTurns, String fallbackModel) {}

    // Terminal reasons
    public enum TerminalReason { COMPLETED, ABORTED_STREAMING, ABORTED_TOOLS, MAX_TURNS,
        PROMPT_TOO_LONG, IMAGE_ERROR, MODEL_ERROR, HOOK_STOPPED }

    // Query events
    public sealed interface QueryEvent permits QueryEvent.QueryStarted, QueryEvent.RequestStarted,
            QueryEvent.AssistantMessage, QueryEvent.TurnCompleted, QueryEvent.QueryCompleted,
            QueryEvent.QueryError, QueryEvent.StreamEvt, QueryEvent.ToolExec {

        record QueryStarted() implements QueryEvent { public static final QueryStarted INSTANCE = new QueryStarted(); }
        record RequestStarted(int turnCount) implements QueryEvent {}
        record AssistantMessage(Message.Assistant message) implements QueryEvent {}
        record TurnCompleted(int turnCount) implements QueryEvent {}
        record QueryCompleted(TerminalReason reason, int turnCount) implements QueryEvent {}
        record QueryError(String message) implements QueryEvent {}

        sealed interface StreamEvt extends QueryEvent permits StreamEvt.MessageStarted, StreamEvt.ContentBlockStarted,
                StreamEvt.TextDelta, StreamEvt.ContentBlockStopped, StreamEvt.ToolUseDetected {
            record MessageStarted(String messageId) implements StreamEvt {}
            record ContentBlockStarted(int index, String type) implements StreamEvt {}
            record TextDelta(int index, String delta) implements StreamEvt {}
            record ContentBlockStopped(int index) implements StreamEvt {}
            record ToolUseDetected(String toolUseId, String toolName) implements StreamEvt {}
        }

        sealed interface ToolExec extends QueryEvent permits ToolExec.Started, ToolExec.Completed, ToolExec.Progress {
            record Started(String toolUseId, String toolName) implements ToolExec {}
            record Completed(String toolUseId, String toolName, boolean isError) implements ToolExec {}
            record Progress(String toolUseId, String toolName, Object data) implements ToolExec {}
        }
    }
}
