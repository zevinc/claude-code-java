package com.anthropic.claudecode.types;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Role in conversation
 * 对话中的角色
 */
public enum Role {
    @JsonProperty("user") USER,
    @JsonProperty("assistant") ASSISTANT
}
