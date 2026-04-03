package com.anthropic.claudecode.types;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Stop reason for assistant responses
 * 助手响应的停止原因
 */
public enum StopReason {
    @JsonProperty("end_turn") END_TURN,
    @JsonProperty("max_tokens") MAX_TOKENS,
    @JsonProperty("tool_use") TOOL_USE,
    @JsonProperty("stop_sequence") STOP_SEQUENCE
}
