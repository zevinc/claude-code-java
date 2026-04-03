package com.anthropic.claudecode.engine.stream;

import com.anthropic.claudecode.services.api.StreamEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.reactivex.rxjava3.core.Flowable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * StreamHandler - processes SSE stream events into structured messages.
 * Accumulates text deltas, tool use JSON fragments, and usage data
 * into a complete assistant message with content blocks.
 */
public class StreamHandler {
    private static final Logger log = LoggerFactory.getLogger(StreamHandler.class);
    private static final ObjectMapper mapper = new ObjectMapper();

    public Flowable<StreamOutput> process(Flowable<StreamEvent> upstream) {
        return Flowable.create(emitter -> {
            var state = new StreamState();

            upstream.subscribe(
                event -> {
                    switch (event) {
                        case StreamEvent.MessageStart ms -> {
                            state.messageId = ms.messageId();
                            emitter.onNext(new StreamOutput.Started(ms.messageId()));
                        }
                        case StreamEvent.ContentBlockStart cbs -> {
                            state.currentBlockIndex = cbs.index();
                            state.currentBlockType = cbs.type();
                            if ("text".equals(cbs.type())) state.textBuffer.setLength(0);
                        }
                        case StreamEvent.ContentBlockDelta cbd -> {
                            state.textBuffer.append(cbd.delta());
                            emitter.onNext(new StreamOutput.TextDelta(cbd.delta(), cbd.index(), state.textBuffer.toString()));
                        }
                        case StreamEvent.InputJsonDelta ijd -> state.toolInputBuffer.append(ijd.partialJson());
                        case StreamEvent.ToolUse tu -> {
                            if (state.textBuffer.length() > 0) {
                                state.completedBlocks.add(new CompletedBlock.Text(state.textBuffer.toString()));
                                state.textBuffer.setLength(0);
                            }
                            state.currentToolUseId = tu.id();
                            state.currentToolName = tu.name();
                            state.toolInputBuffer.setLength(0);
                            emitter.onNext(new StreamOutput.ToolUseStart(tu.id(), tu.name()));
                        }
                        case StreamEvent.ContentBlockStop cbs2 -> {
                            if (state.currentToolName != null) {
                                ObjectNode inputJson;
                                try {
                                    String raw = state.toolInputBuffer.toString();
                                    inputJson = raw.isBlank() ? mapper.createObjectNode()
                                            : (ObjectNode) mapper.readTree(raw);
                                } catch (Exception e) {
                                    log.warn("Failed to parse tool input JSON: {}", e.getMessage());
                                    inputJson = mapper.createObjectNode();
                                }
                                var toolBlock = new CompletedBlock.ToolUse(
                                        state.currentToolUseId != null ? state.currentToolUseId : "",
                                        state.currentToolName, inputJson);
                                state.completedBlocks.add(toolBlock);
                                emitter.onNext(new StreamOutput.ToolUseComplete(toolBlock.id(), toolBlock.name(), inputJson));
                                state.currentToolUseId = null;
                                state.currentToolName = null;
                                state.toolInputBuffer.setLength(0);
                            } else if (state.textBuffer.length() > 0) {
                                state.completedBlocks.add(new CompletedBlock.Text(state.textBuffer.toString()));
                                state.textBuffer.setLength(0);
                            }
                        }
                        case StreamEvent.Usage u -> {
                            state.outputTokens = u.outputTokens();
                            emitter.onNext(new StreamOutput.UsageUpdate(u.outputTokens()));
                        }
                        case StreamEvent.MessageStop ms -> {
                            if (state.textBuffer.length() > 0)
                                state.completedBlocks.add(new CompletedBlock.Text(state.textBuffer.toString()));
                            emitter.onNext(new StreamOutput.Completed(
                                    state.messageId != null ? state.messageId : "",
                                    List.copyOf(state.completedBlocks), state.outputTokens));
                        }
                        case StreamEvent.Error err -> emitter.onNext(new StreamOutput.StreamError(err.message(), err.type()));
                    }
                },
                emitter::onError,
                emitter::onComplete
            );
        }, io.reactivex.rxjava3.core.BackpressureStrategy.BUFFER);
    }

    // Internal accumulation state
    private static class StreamState {
        String messageId;
        int currentBlockIndex;
        String currentBlockType = "text";
        String currentToolUseId;
        String currentToolName;
        final StringBuilder textBuffer = new StringBuilder();
        final StringBuilder toolInputBuffer = new StringBuilder();
        final List<CompletedBlock> completedBlocks = new ArrayList<>();
        long outputTokens;
    }

    // Completed block types
    public sealed interface CompletedBlock permits CompletedBlock.Text, CompletedBlock.ToolUse {
        record Text(String text) implements CompletedBlock {}
        record ToolUse(String id, String name, ObjectNode input) implements CompletedBlock {}
    }

    // Stream output events
    public sealed interface StreamOutput permits StreamOutput.Started, StreamOutput.TextDelta,
            StreamOutput.ToolUseStart, StreamOutput.ToolUseComplete, StreamOutput.UsageUpdate,
            StreamOutput.Completed, StreamOutput.StreamError {
        record Started(String messageId) implements StreamOutput {}
        record TextDelta(String text, int blockIndex, String accumulatedText) implements StreamOutput {}
        record ToolUseStart(String toolUseId, String toolName) implements StreamOutput {}
        record ToolUseComplete(String toolUseId, String toolName, ObjectNode input) implements StreamOutput {}
        record UsageUpdate(long outputTokens) implements StreamOutput {}
        record Completed(String messageId, List<CompletedBlock> blocks, long outputTokens) implements StreamOutput {}
        record StreamError(String message, String type) implements StreamOutput {}
    }
}
