package com.anthropic.claudecode.tools;

import com.anthropic.claudecode.types.Message;
import com.anthropic.claudecode.types.Permission;
import com.anthropic.claudecode.types.Tools.ToolInputJSONSchema;
import com.anthropic.claudecode.types.Tools.ToolProgressData;
import com.anthropic.claudecode.types.Tools.ToolResult;
import com.anthropic.claudecode.types.Tools.ValidationResult;
import com.anthropic.claudecode.types.Tools.QueryChainTracking;
import com.anthropic.claudecode.types.AgentId;
import com.anthropic.claudecode.services.api.AnthropicClient;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.reactivex.rxjava3.core.Single;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * Tool interface - base contract for all tool implementations.
 * Each tool encapsulates: validation, permission checking, execution, and rendering.
 *
 * @param <I> Tool-specific input type
 * @param <O> Tool-specific output type
 */
public interface Tool<I, O> {

    /** Unique tool name */
    String name();

    /** Alternative names for this tool */
    default List<String> aliases() { return List.of(); }

    /** Search hint for tool discovery */
    default String searchHint() { return null; }

    /** JSON schema defining the expected input structure */
    ToolInputJSONSchema inputJSONSchema();

    /** Maximum result size in characters (for truncation) */
    default int maxResultSizeChars() { return 30000; }

    /** Execute the tool with the given input */
    ToolResult<O> call(I input, ToolUseContext context, CanUseToolFn canUseTool,
                       Message.Assistant parentMessage, Consumer<ToolProgressData> onProgress);

    /** Generate a human-readable description for this tool use */
    String description(I input, DescriptionOptions options);

    /** Check if this tool use is permitted */
    Permission.PermissionResult checkPermissions(I input, ToolUseContext context);

    /** Validate the input before execution */
    default ValidationResult validateInput(I input, ToolUseContext context) {
        return ValidationResult.Success.INSTANCE;
    }

    /** Parse raw JSON input into the typed input */
    I parseInput(ObjectNode rawInput);

    /** Get the activity description for spinner display */
    default String getActivityDescription(I input) { return null; }

    /** Whether this tool is enabled in the current context */
    default boolean isEnabled() { return true; }

    /** Whether this tool is safe for concurrent execution */
    default boolean isConcurrencySafe(I input) { return false; }

    /** Whether this tool is read-only (no side effects) */
    default boolean isReadOnly(I input) { return false; }

    /** Whether this tool is destructive (may cause data loss) */
    default boolean isDestructive(I input) { return false; }

    /** Whether this tool represents a search or read command (for UI collapsing) */
    default boolean isSearchOrReadCommand(I input) { return false; }

    /** Whether this tool should be deferred (requires ToolSearch first) */
    default boolean shouldDefer() { return false; }

    // ─── Function type for checking if a tool can be used ──────

    @FunctionalInterface
    interface CanUseToolFn {
        Permission.PermissionResult check(String toolName, ObjectNode input);
    }

    // ─── Options for generating tool descriptions ──────────────

    record DescriptionOptions(
            boolean isNonInteractiveSession,
            Permission.ToolPermissionContext toolPermissionContext,
            List<Tool<?, ?>> tools
    ) {
        public DescriptionOptions() {
            this(false, Permission.emptyToolPermissionContext(), List.of());
        }
    }

    // ─── Context for tool execution ────────────────────────────

    record ToolUseContext(
            ToolUseOptions options,
            java.util.function.Supplier<AppState> getAppState,
            UnaryOperator<AppState> setAppState,
            List<Message> messages,
            FileReadingLimits fileReadingLimits,
            GlobLimits globLimits,
            AgentId agentId,
            String agentType,
            QueryChainTracking queryTracking,
            String toolUseId
    ) {
        public ToolUseContext(ToolUseOptions options,
                              java.util.function.Supplier<AppState> getAppState,
                              UnaryOperator<AppState> setAppState,
                              List<Message> messages) {
            this(options, getAppState, setAppState, messages, null, null, null, null, null, null);
        }
    }

    // ─── Options passed to tool execution context ──────────────

    record ToolUseOptions(
            boolean debug,
            String mainLoopModel,
            List<Tool<?, ?>> tools,
            boolean verbose,
            boolean isNonInteractiveSession,
            Double maxBudgetUsd,
            String customSystemPrompt,
            String appendSystemPrompt
    ) {
        public ToolUseOptions() {
            this(false, "", List.of(), false, false, null, null, null);
        }
    }

    // ─── File reading limits ───────────────────────────────────

    record FileReadingLimits(Integer maxTokens, Long maxSizeBytes) {}

    // ─── Glob result limits ────────────────────────────────────

    record GlobLimits(Integer maxResults) {}

    // ─── Application state ─────────────────────────────────────

    record AppState(
            boolean verbose,
            String mainLoopModel,
            Permission.ToolPermissionContext toolPermissionContext,
            AnthropicClient apiClient
    ) {
        public AppState() {
            this(false, "claude-sonnet-4-20250514", Permission.emptyToolPermissionContext(), null);
        }
    }
}
