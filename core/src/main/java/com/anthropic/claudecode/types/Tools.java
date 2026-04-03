package com.anthropic.claudecode.types;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.List;

/**
 * Tool-related types
 * 工具相关类型
 */
public final class Tools {
    private Tools() {}

    // ─── ValidationResult ───────────────────────────────────

    public sealed interface ValidationResult permits ValidationResult.Success, ValidationResult.Failure {

        record Success() implements ValidationResult {
            public static final Success INSTANCE = new Success();
        }

        record Failure(String message, String errorCode) implements ValidationResult {
            public Failure(String message) { this(message, null); }
        }
    }

    // ─── ToolResult ─────────────────────────────────────────

    public record ToolResult<T>(
        T data,
        T output,
        List<ToolResultContent> outputContent,
        boolean isError
    ) {
        public ToolResult(T output, boolean isError) {
            this(null, output, null, isError);
        }

        public static <T> ToolResult<T> success(T output) {
            return new ToolResult<>(output, false);
        }

        public static <T> ToolResult<T> error(T output) {
            return new ToolResult<>(output, true);
        }
    }

    // ─── ToolInputJSONSchema ────────────────────────────────

    public record ToolInputJSONSchema(
        String type,
        ObjectNode properties,
        List<String> required,
        @JsonProperty("additionalProperties") boolean additionalProperties,
        String description,
        ObjectNode schema
    ) {
        public ToolInputJSONSchema(String description, ObjectNode schema) {
            this("object", null, null, false, description, schema);
        }
    }

    // ─── ToolProgressData ───────────────────────────────────

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
    @JsonSubTypes({
        @JsonSubTypes.Type(value = ToolProgressData.BashProgress.class, name = "bash"),
        @JsonSubTypes.Type(value = ToolProgressData.WebSearchProgress.class, name = "web_search"),
        @JsonSubTypes.Type(value = ToolProgressData.AgentToolProgress.class, name = "agent"),
        @JsonSubTypes.Type(value = ToolProgressData.MCPProgress.class, name = "mcp"),
        @JsonSubTypes.Type(value = ToolProgressData.SkillToolProgress.class, name = "skill"),
        @JsonSubTypes.Type(value = ToolProgressData.TaskOutputProgress.class, name = "task"),
        @JsonSubTypes.Type(value = ToolProgressData.REPLToolProgress.class, name = "repl")
    })
    public sealed interface ToolProgressData permits
            ToolProgressData.BashProgress, ToolProgressData.WebSearchProgress,
            ToolProgressData.AgentToolProgress, ToolProgressData.MCPProgress,
            ToolProgressData.SkillToolProgress, ToolProgressData.TaskOutputProgress,
            ToolProgressData.REPLToolProgress {

        record BashProgress(String stdout, String stderr, Integer exitCode, boolean interruptible, String status) implements ToolProgressData {}
        record WebSearchProgress(String status, Integer resultsCount, String query) implements ToolProgressData {}
        record AgentToolProgress(String agentId, String status, String output) implements ToolProgressData {}
        record MCPProgress(String serverName, String status, Double percentage) implements ToolProgressData {}
        record SkillToolProgress(String skillName, String status) implements ToolProgressData {}
        record TaskOutputProgress(String taskId, String output) implements ToolProgressData {}
        record REPLToolProgress(String output, boolean isError) implements ToolProgressData {}
    }

    // ─── CompactProgressEvent ───────────────────────────────

    public sealed interface CompactProgressEvent permits
            CompactProgressEvent.HooksStart, CompactProgressEvent.CompactStart,
            CompactProgressEvent.CompactEnd {

        record HooksStart(String hookType) implements CompactProgressEvent {}
        record CompactStart() implements CompactProgressEvent {}
        record CompactEnd() implements CompactProgressEvent {}
    }

    // ─── Other types ────────────────────────────────────────

    public enum HookType {
        PRE_COMPACT, POST_COMPACT, SESSION_START
    }

    public record QueryChainTracking(String chainId, int nestingDepth) {}
}
