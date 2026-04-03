package com.anthropic.claudecode.types;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/**
 * Progress data for tool execution updates
 * 工具执行更新的进度数据
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
    @JsonSubTypes.Type(value = ProgressData.Bash.class, name = "bash"),
    @JsonSubTypes.Type(value = ProgressData.WebSearch.class, name = "web_search"),
    @JsonSubTypes.Type(value = ProgressData.Agent.class, name = "agent"),
    @JsonSubTypes.Type(value = ProgressData.Mcp.class, name = "mcp"),
    @JsonSubTypes.Type(value = ProgressData.Generic.class, name = "generic")
})
public sealed interface ProgressData permits ProgressData.Bash, ProgressData.WebSearch,
        ProgressData.Agent, ProgressData.Mcp, ProgressData.Generic {

    record Bash(String output, Integer exitCode, boolean isStderr) implements ProgressData {
        public Bash() { this(null, null, false); }
    }

    record WebSearch(String status, Integer resultsCount) implements ProgressData {
        public WebSearch() { this(null, null); }
    }

    record Agent(String agentId, String status) implements ProgressData {
        public Agent() { this(null, null); }
    }

    record Mcp(String serverName, String status) implements ProgressData {
        public Mcp() { this(null, null); }
    }

    record Generic(String message, Double percentage) implements ProgressData {
        public Generic() { this(null, null); }
    }
}
