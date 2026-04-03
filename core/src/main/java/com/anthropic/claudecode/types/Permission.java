package com.anthropic.claudecode.types;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import lombok.Builder;
import lombok.Value;

import java.util.List;
import java.util.Map;

/**
 * Permission system types
 * 权限系统类型
 */
public final class Permission {
    private Permission() {}

    // ─── Enums ──────────────────────────────────────────────

    public enum ExternalPermissionMode {
        @JsonProperty("acceptEdits") ACCEPT_EDITS,
        @JsonProperty("bypassPermissions") BYPASS_PERMISSIONS,
        @JsonProperty("default") DEFAULT,
        @JsonProperty("dontAsk") DONT_ASK,
        @JsonProperty("plan") PLAN
    }

    public enum PermissionMode {
        DEFAULT, ACCEPT_EDITS, BYPASS_PERMISSIONS, DONT_ASK, PLAN, AUTO, BUBBLE
    }

    public enum PermissionBehavior {
        ALLOW, DENY, ASK
    }

    public enum PermissionRuleSource {
        USER_SETTINGS, PROJECT_SETTINGS, LOCAL_SETTINGS, FLAG_SETTINGS,
        POLICY_SETTINGS, CLI_ARG, COMMAND, SESSION
    }

    public enum PermissionUpdateDestination {
        USER, PROJECT, LOCAL, SESSION
    }

    public enum RiskLevel {
        LOW, MEDIUM, HIGH
    }

    // ─── Records ────────────────────────────────────────────

    public record PermissionRuleValue(String toolName, String ruleContent) {}

    public record PermissionRule(
        PermissionRuleSource source,
        PermissionBehavior behavior,
        PermissionRuleValue value
    ) {}

    public record PendingClassifierCheck(
        String command,
        String cwd,
        List<String> descriptions
    ) {}

    public record PermissionExplanation(
        RiskLevel riskLevel,
        String explanation,
        String reasoning
    ) {}

    public record AdditionalWorkingDirectory(
        String path,
        PermissionRuleSource source
    ) {}

    // ─── Sealed interfaces ──────────────────────────────────

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
    @JsonSubTypes({
        @JsonSubTypes.Type(value = PermissionResult.Allow.class, name = "allow"),
        @JsonSubTypes.Type(value = PermissionResult.Ask.class, name = "ask"),
        @JsonSubTypes.Type(value = PermissionResult.Deny.class, name = "deny"),
        @JsonSubTypes.Type(value = PermissionResult.Passthrough.class, name = "passthrough")
    })
    public sealed interface PermissionResult permits
            PermissionResult.Allow, PermissionResult.Ask,
            PermissionResult.Deny, PermissionResult.Passthrough {

        record Allow(PermissionDecisionReason reason) implements PermissionResult {
            public Allow() { this(null); }
        }

        record Ask(
            String message,
            PermissionExplanation explanation,
            PermissionDecisionReason reason
        ) implements PermissionResult {}

        record Deny(
            String message,
            PermissionDecisionReason reason
        ) implements PermissionResult {}

        record Passthrough() implements PermissionResult {}
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
    @JsonSubTypes({
        @JsonSubTypes.Type(value = PermissionDecisionReason.Rule.class, name = "rule"),
        @JsonSubTypes.Type(value = PermissionDecisionReason.Mode.class, name = "mode"),
        @JsonSubTypes.Type(value = PermissionDecisionReason.SubcommandResults.class, name = "subcommand_results"),
        @JsonSubTypes.Type(value = PermissionDecisionReason.Hook.class, name = "hook"),
        @JsonSubTypes.Type(value = PermissionDecisionReason.AsyncAgent.class, name = "async_agent"),
        @JsonSubTypes.Type(value = PermissionDecisionReason.SandboxOverride.class, name = "sandbox_override"),
        @JsonSubTypes.Type(value = PermissionDecisionReason.Classifier.class, name = "classifier"),
        @JsonSubTypes.Type(value = PermissionDecisionReason.WorkingDir.class, name = "working_dir"),
        @JsonSubTypes.Type(value = PermissionDecisionReason.SafetyCheck.class, name = "safety_check"),
        @JsonSubTypes.Type(value = PermissionDecisionReason.Other.class, name = "other")
    })
    public sealed interface PermissionDecisionReason permits
            PermissionDecisionReason.Rule, PermissionDecisionReason.Mode,
            PermissionDecisionReason.SubcommandResults, PermissionDecisionReason.Hook,
            PermissionDecisionReason.AsyncAgent, PermissionDecisionReason.SandboxOverride,
            PermissionDecisionReason.Classifier, PermissionDecisionReason.WorkingDir,
            PermissionDecisionReason.SafetyCheck, PermissionDecisionReason.Other {

        record Rule(PermissionRule rule) implements PermissionDecisionReason {}
        record Mode(PermissionMode mode) implements PermissionDecisionReason {}
        record SubcommandResults(List<PermissionResult> results) implements PermissionDecisionReason {}
        record Hook(String hookName) implements PermissionDecisionReason {}
        record AsyncAgent(String agentId) implements PermissionDecisionReason {}
        record SandboxOverride(String reason) implements PermissionDecisionReason {}
        record Classifier(String classification) implements PermissionDecisionReason {}
        record WorkingDir(String directory) implements PermissionDecisionReason {}
        record SafetyCheck(String check) implements PermissionDecisionReason {}
        record Other(String description) implements PermissionDecisionReason {}
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
    @JsonSubTypes({
        @JsonSubTypes.Type(value = PermissionUpdate.AddRules.class, name = "add_rules"),
        @JsonSubTypes.Type(value = PermissionUpdate.ReplaceRules.class, name = "replace_rules"),
        @JsonSubTypes.Type(value = PermissionUpdate.RemoveRules.class, name = "remove_rules"),
        @JsonSubTypes.Type(value = PermissionUpdate.SetMode.class, name = "set_mode"),
        @JsonSubTypes.Type(value = PermissionUpdate.AddDirectories.class, name = "add_directories"),
        @JsonSubTypes.Type(value = PermissionUpdate.RemoveDirectories.class, name = "remove_directories")
    })
    public sealed interface PermissionUpdate permits
            PermissionUpdate.AddRules, PermissionUpdate.ReplaceRules,
            PermissionUpdate.RemoveRules, PermissionUpdate.SetMode,
            PermissionUpdate.AddDirectories, PermissionUpdate.RemoveDirectories {

        record AddRules(PermissionUpdateDestination destination, PermissionBehavior behavior, List<String> rules) implements PermissionUpdate {}
        record ReplaceRules(PermissionUpdateDestination destination, PermissionBehavior behavior, List<String> rules) implements PermissionUpdate {}
        record RemoveRules(PermissionUpdateDestination destination, PermissionBehavior behavior, List<String> rules) implements PermissionUpdate {}
        record SetMode(PermissionMode mode) implements PermissionUpdate {}
        record AddDirectories(List<String> directories, PermissionRuleSource source) implements PermissionUpdate {}
        record RemoveDirectories(List<String> directories) implements PermissionUpdate {}
    }

    // ─── ToolPermissionContext (complex, uses Lombok) ───────

    @Value
    @Builder
    public static class ToolPermissionContext {
        @Builder.Default PermissionMode mode = PermissionMode.DEFAULT;
        @Builder.Default Map<String, AdditionalWorkingDirectory> additionalWorkingDirectories = Map.of();
        @Builder.Default Map<PermissionRuleSource, List<String>> alwaysAllowRules = Map.of();
        @Builder.Default Map<PermissionRuleSource, List<String>> alwaysDenyRules = Map.of();
        @Builder.Default Map<PermissionRuleSource, List<String>> askRules = Map.of();
        @Builder.Default String workingDirectory = "";
        @Builder.Default boolean isNonInteractive = false;
        @Builder.Default boolean isSandboxed = false;
        @Builder.Default String projectRoot = "";
    }

    /**
     * Create an empty ToolPermissionContext with default values
     */
    public static ToolPermissionContext emptyToolPermissionContext() {
        return ToolPermissionContext.builder().build();
    }
}
