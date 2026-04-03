package com.anthropic.claudecode.types;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Message source - indicates where a message originated
 * 消息来源 - 指示消息的来源
 */
public enum MessageSource {
    @JsonProperty("user") USER,
    @JsonProperty("teammate") TEAMMATE,
    @JsonProperty("system") SYSTEM,
    @JsonProperty("tick") TICK,
    @JsonProperty("task") TASK
}
