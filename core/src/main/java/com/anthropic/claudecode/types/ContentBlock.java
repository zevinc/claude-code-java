package com.anthropic.claudecode.types;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.List;

/**
 * Content block types within messages
 * 消息内的内容块类型
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
    @JsonSubTypes.Type(value = ContentBlock.Text.class, name = "text"),
    @JsonSubTypes.Type(value = ContentBlock.Image.class, name = "image"),
    @JsonSubTypes.Type(value = ContentBlock.ToolUse.class, name = "tool_use"),
    @JsonSubTypes.Type(value = ContentBlock.ToolResult.class, name = "tool_result"),
    @JsonSubTypes.Type(value = ContentBlock.Thinking.class, name = "thinking")
})
public sealed interface ContentBlock permits ContentBlock.Text, ContentBlock.Image,
        ContentBlock.ToolUse, ContentBlock.ToolResult, ContentBlock.Thinking {

    /**
     * Plain text content
     */
    record Text(String text) implements ContentBlock {}

    /**
     * Image content
     */
    record Image(ImageSource source, String mediaType) implements ContentBlock {}

    /**
     * Tool use request from the assistant
     */
    record ToolUse(String id, String name, ObjectNode input) implements ContentBlock {}

    /**
     * Tool result returned to the assistant
     */
    record ToolResult(
        String toolUseId,
        List<ToolResultContent> content,
        boolean isError
    ) implements ContentBlock {
        public ToolResult(String toolUseId, List<ToolResultContent> content) {
            this(toolUseId, content, false);
        }
    }

    /**
     * Thinking block (extended thinking)
     */
    record Thinking(String thinking, String signature) implements ContentBlock {}
}
