package com.anthropic.claudecode.tools.impl;

import com.anthropic.claudecode.services.mcp.McpManager;
import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.types.Message;
import com.anthropic.claudecode.types.Permission;
import com.anthropic.claudecode.types.Tools.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.function.Consumer;

/**
 * MCPTool - wraps an MCP server tool as a native Claude tool.
 */
public final class MCPTool implements Tool<MCPTool.Input, MCPTool.Output> {
    private static final Logger log = LoggerFactory.getLogger(MCPTool.class);

    private final String serverName;
    private final String toolName;
    private final String toolDescription;
    private final ObjectNode toolInputSchema;
    private final McpManager mcpManager;

    public MCPTool(String serverName, String toolName, String toolDescription, ObjectNode toolInputSchema, McpManager mcpManager) {
        this.serverName = serverName;
        this.toolName = toolName;
        this.toolDescription = toolDescription;
        this.toolInputSchema = toolInputSchema;
        this.mcpManager = mcpManager;
    }

    @Override public String name() { return "mcp__" + serverName + "__" + toolName; }
    @Override public ToolInputJSONSchema inputJSONSchema() { return new ToolInputJSONSchema(toolDescription, toolInputSchema); }

    @Override public Input parseInput(ObjectNode raw) { return new Input(serverName, toolName, raw); }

    @Override
    public ToolResult<Output> call(Input input, ToolUseContext ctx, CanUseToolFn canUse,
                                   Message.Assistant parent, Consumer<ToolProgressData> onProgress) {
        log.info("MCP call: {}/{}", input.serverName, input.toolName);
        if (onProgress != null) onProgress.accept(new ToolProgressData.MCPProgress(input.serverName, "calling", null));
        try {
            String fullToolName = "mcp__" + input.serverName + "__" + input.toolName;
            JsonNode result = mcpManager.callTool(fullToolName, input.arguments).blockingGet();
            String text = result != null ? result.toString() : "OK";
            return new ToolResult<>(new Output(input.serverName, input.toolName, text, false), false);
        } catch (Exception e) {
            return ToolResult.error(new Output(input.serverName, input.toolName, e.getMessage(), true));
        }
    }

    @Override public String description(Input input, DescriptionOptions opts) { return input.serverName + "/" + input.toolName; }
    @Override public Permission.PermissionResult checkPermissions(Input input, ToolUseContext ctx) { return new Permission.PermissionResult.Allow(); }

    public record Input(String serverName, String toolName, ObjectNode arguments) {}
    public record Output(String serverName, String toolName, String content, boolean isError) {}
}
