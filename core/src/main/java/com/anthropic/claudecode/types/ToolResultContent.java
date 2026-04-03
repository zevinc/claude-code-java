package com.anthropic.claudecode.types;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/**
 * Tool result content types
 * 工具结果内容类型
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
    @JsonSubTypes.Type(value = ToolResultContent.Text.class, name = "text"),
    @JsonSubTypes.Type(value = ToolResultContent.Image.class, name = "image")
})
public sealed interface ToolResultContent permits ToolResultContent.Text, ToolResultContent.Image {

    record Text(String text) implements ToolResultContent {}

    record Image(ImageSource source, String mediaType) implements ToolResultContent {}
}
