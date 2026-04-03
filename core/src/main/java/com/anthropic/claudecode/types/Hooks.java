package com.anthropic.claudecode.types;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Map;

/**
 * Hook system types
 * 钩子系统类型
 */
public final class Hooks {
    private Hooks() {}

    // ─── Prompt types ───────────────────────────────────────

    public record PromptRequest(String message, List<PromptOption> options) {}

    public record PromptOption(String key, String label, String description) {}

    public record PromptResponse(String selectedKey) {}

    // ─── HookEvent enum ─────────────────────────────────────

    public enum HookEvent {
        @JsonProperty("PreToolUse") PRE_TOOL_USE,
        @JsonProperty("PostToolUse") POST_TOOL_USE,
        @JsonProperty("PostToolUseFailure") POST_TOOL_USE_FAILURE,
        @JsonProperty("UserPromptSubmit") USER_PROMPT_SUBMIT,
        @JsonProperty("SessionStart") SESSION_START,
        @JsonProperty("Setup") SETUP,
        @JsonProperty("SubagentStart") SUBAGENT_START,
        @JsonProperty("PermissionDenied") PERMISSION_DENIED,
        @JsonProperty("Notification") NOTIFICATION,
        @JsonProperty("PermissionRequest") PERMISSION_REQUEST,
        @JsonProperty("Elicitation") ELICITATION,
        @JsonProperty("ElicitationResult") ELICITATION_RESULT,
        @JsonProperty("CwdChanged") CWD_CHANGED,
        @JsonProperty("FileChanged") FILE_CHANGED,
        @JsonProperty("WorktreeCreate") WORKTREE_CREATE
    }

    // ─── HookOutcome enum ───────────────────────────────────

    public enum HookOutcome {
        SUCCESS, BLOCKING, NON_BLOCKING_ERROR, CANCELLED
    }

    // ─── Hook result types ──────────────────────────────────

    public record HookProgress(String hookName, String message) {}

    public record HookBlockingError(String hookName, String message) {}

    public record HookResult(
        String message,
        String systemMessage,
        String error,
        HookOutcome outcome,
        Boolean overridePermission,
        Boolean overrideInput,
        Map<String, Object> overrideData,
        Boolean suppressOutput
    ) {
        public HookResult(HookOutcome outcome) {
            this(null, null, null, outcome, null, null, null, null);
        }

        public static HookResult success() {
            return new HookResult(HookOutcome.SUCCESS);
        }

        public static HookResult blocking(String message) {
            return new HookResult(message, null, null, HookOutcome.BLOCKING, null, null, null, null);
        }
    }

    public record AggregatedHookResult(
        List<HookResult> results,
        HookOutcome overallOutcome,
        String combinedMessage,
        String combinedSystemMessage
    ) {
        public static AggregatedHookResult empty() {
            return new AggregatedHookResult(List.of(), HookOutcome.SUCCESS, null, null);
        }
    }
}
