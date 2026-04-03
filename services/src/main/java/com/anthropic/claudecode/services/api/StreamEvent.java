package com.anthropic.claudecode.services.api;

import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * Stream events from Anthropic API SSE stream
 * 来自 Anthropic API SSE 流的流事件
 */
public sealed interface StreamEvent permits
        StreamEvent.MessageStart, StreamEvent.ContentBlockStart,
        StreamEvent.ContentBlockDelta, StreamEvent.InputJsonDelta,
        StreamEvent.ContentBlockStop, StreamEvent.ToolUse,
        StreamEvent.Usage, StreamEvent.MessageStop, StreamEvent.Error {

    record MessageStart(String messageId) implements StreamEvent {}
    record ContentBlockStart(int index, String type) implements StreamEvent {}
    record ContentBlockDelta(int index, String delta) implements StreamEvent {}
    record InputJsonDelta(int index, String partialJson) implements StreamEvent {}
    record ContentBlockStop(int index) implements StreamEvent {}
    record ToolUse(String id, String name, ObjectNode input) implements StreamEvent {}
    record Usage(long outputTokens) implements StreamEvent {}
    record MessageStop() implements StreamEvent {}
    record Error(String message, String type) implements StreamEvent {}
}
