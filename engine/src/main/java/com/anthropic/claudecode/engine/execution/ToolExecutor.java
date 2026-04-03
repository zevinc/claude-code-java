package com.anthropic.claudecode.engine.execution;

import com.anthropic.claudecode.services.hooks.HookEngine;
import com.anthropic.claudecode.types.Hooks.HookEvent;
import com.anthropic.claudecode.types.Hooks.HookOutcome;
import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.Tool.CanUseToolFn;
import com.anthropic.claudecode.tools.Tool.ToolUseContext;
import com.anthropic.claudecode.tools.ToolRegistry;
import com.anthropic.claudecode.types.Message;
import com.anthropic.claudecode.types.Permission;
import com.anthropic.claudecode.types.Tools.ToolProgressData;
import com.anthropic.claudecode.types.Tools.ValidationResult;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.function.Consumer;

/**
 * ToolExecutor - orchestrates tool execution with permission checks and hooks.
 * Pipeline: validate -> permission check -> pre-hook -> execute -> post-hook.
 */
public class ToolExecutor {
    private static final Logger log = LoggerFactory.getLogger(ToolExecutor.class);

    private final ToolRegistry toolRegistry;
    private final HookEngine hookEngine;

    public ToolExecutor(ToolRegistry toolRegistry, HookEngine hookEngine) {
        this.toolRegistry = toolRegistry;
        this.hookEngine = hookEngine;
    }

    public ToolExecutor(ToolRegistry toolRegistry) { this(toolRegistry, null); }

    @SuppressWarnings("unchecked")
    public ToolExecutionResult execute(String toolName, ObjectNode rawInput, ToolUseContext context,
                                        CanUseToolFn canUseTool, Message.Assistant parentMessage,
                                        Consumer<ToolProgressData> onProgress) {
        // 1. Find tool
        Tool<?, ?> tool = toolRegistry.get(toolName);
        if (tool == null) return new ToolExecutionResult(toolName, null, "Unknown tool: " + toolName, true, 0, false, false);

        Tool<Object, Object> typedTool = (Tool<Object, Object>) tool;

        // 2. Parse input
        Object input;
        try { input = typedTool.parseInput(rawInput); }
        catch (Exception e) { return new ToolExecutionResult(toolName, null, "Invalid input: " + e.getMessage(), true, 0, false, false); }

        // 3. Validate input
        var validation = typedTool.validateInput(input, context);
        if (validation instanceof ValidationResult.Failure f)
            return new ToolExecutionResult(toolName, null, "Validation failed: " + f.message(), true, 0, false, false);

        // 4. Check permissions
        var permission = typedTool.checkPermissions(input, context);
        if (permission instanceof Permission.PermissionResult.Deny d)
            return new ToolExecutionResult(toolName, null, "Permission denied: " + d.message(), true, 0, true, false);

        // 5. Pre-tool hooks
        if (hookEngine != null) {
            var preResult = hookEngine.execute(HookEvent.PRE_TOOL_USE, Map.of("tool_name", toolName)).blockingGet();
            if (preResult.overallOutcome() == HookOutcome.BLOCKING) {
                String msg = preResult.results().isEmpty() ? "" : preResult.results().get(preResult.results().size() - 1).message();
                return new ToolExecutionResult(toolName, null, "Blocked by pre-tool hook: " + (msg != null ? msg : ""), true, 0, false, true);
            }
        }

        // 6. Execute tool
        long startTime = System.currentTimeMillis();
        try {
            var result = typedTool.call(input, context, canUseTool, parentMessage, onProgress);
            long durationMs = System.currentTimeMillis() - startTime;

            // 7. Post-tool hooks
            if (hookEngine != null) {
                hookEngine.execute(HookEvent.POST_TOOL_USE, Map.of(
                        "tool_name", toolName, "is_error", result.isError(), "duration_ms", durationMs)).blockingGet();
            }

            log.info("Tool {} completed in {}ms, error={}", toolName, durationMs, result.isError());
            String output = result.output() != null ? result.output().toString() : null;
            return new ToolExecutionResult(toolName, output, null, result.isError(), durationMs, false, false);
        } catch (Exception e) {
            long durationMs = System.currentTimeMillis() - startTime;
            log.error("Tool execution failed: {}", toolName, e);
            if (hookEngine != null) {
                hookEngine.execute(HookEvent.POST_TOOL_USE_FAILURE, Map.of(
                        "tool_name", toolName, "error", e.getMessage() != null ? e.getMessage() : "Unknown error")).blockingGet();
            }
            return new ToolExecutionResult(toolName, null, "Execution failed: " + e.getMessage(), true, durationMs, false, false);
        }
    }

    public record ToolExecutionResult(String toolName, String output, String error, boolean isError,
                                       long durationMs, boolean permissionDenied, boolean blockedByHook) {}
}
