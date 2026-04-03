package com.anthropic.claudecode.tools.impl;

import com.anthropic.claudecode.services.mcp.McpManager;
import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.types.Message;
import com.anthropic.claudecode.types.Permission;
import com.anthropic.claudecode.types.Tools.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * LoadMcpTool - dynamically loads MCP tools from configured servers.
 */
public final class LoadMcpTool implements Tool<LoadMcpTool.Input, LoadMcpTool.Output> {
    private static final Logger log = LoggerFactory.getLogger(LoadMcpTool.class);

    @Override public String name() { return "LoadMcpTool"; }
    @Override public List<String> aliases() { return List.of("LoadMcp"); }
    @Override public ToolInputJSONSchema inputJSONSchema() {
        return new ToolInputJSONSchema("Load MCP tool(s) from configured servers to make them available.", null);
    }

    @Override public Input parseInput(ObjectNode raw) {
        List<ToolSpec> toolsList = null;
        if (raw.has("tools") && raw.get("tools").isArray()) {
            toolsList = new ArrayList<>();
            for (var elem : raw.get("tools")) {
                toolsList.add(new ToolSpec(elem.path("server").asText(""), elem.path("tool").asText("")));
            }
        }
        return new Input(raw.has("server") ? raw.get("server").asText() : null,
                raw.has("tool") ? raw.get("tool").asText() : null, toolsList);
    }

    @Override
    public ToolResult<Output> call(Input input, ToolUseContext ctx, CanUseToolFn canUse,
                                   Message.Assistant parent, Consumer<ToolProgressData> onProgress) {
        log.info("Loading MCP tools");
        List<ToolSpec> specs = input.tools != null ? input.tools :
                (input.server != null && input.tool != null ? List.of(new ToolSpec(input.server, input.tool)) : null);
        if (specs == null) return ToolResult.error(new Output("error", List.of(), null, null, "Specify server+tool or tools array"));

        List<String> loaded = new ArrayList<>(), errors = new ArrayList<>();
        McpManager mcpManager = new McpManager();
        for (ToolSpec spec : specs) {
            if (onProgress != null) onProgress.accept(new ToolProgressData.MCPProgress(spec.server, "loading " + spec.tool, null));
            try {
                String cmd = System.getenv("MCP_SERVER_" + spec.server.toUpperCase() + "_CMD");
                String argsStr = System.getenv("MCP_SERVER_" + spec.server.toUpperCase() + "_ARGS");
                if (cmd != null) {
                    var config = new McpManager.McpServerConfig(cmd,
                            argsStr != null ? List.of(argsStr.split(" ")) : List.of(), java.util.Map.of());
                    mcpManager.connectServer(spec.server, config, System.getProperty("user.dir")).blockingGet();
                }
                String fullName = "mcp__" + spec.server + "__" + spec.tool;
                if (mcpManager.isMcpTool(fullName)) loaded.add(fullName);
                else errors.add(spec.server + "/" + spec.tool + ": not found");
            } catch (Exception e) {
                log.warn("Failed to load {}/{}", spec.server, spec.tool, e);
                errors.add(spec.server + "/" + spec.tool + ": " + e.getMessage());
            }
        }
        String msg = loaded.size() + " tool(s) loaded" + (errors.isEmpty() ? "" : ", " + errors.size() + " error(s)");
        return new ToolResult<>(new Output(errors.isEmpty() ? "success" : "partial", loaded, errors.isEmpty() ? null : errors, msg, null),
                loaded.isEmpty() && !errors.isEmpty());
    }

    @Override public String description(Input input, DescriptionOptions opts) { return "Load MCP tools"; }
    @Override public Permission.PermissionResult checkPermissions(Input input, ToolUseContext ctx) { return new Permission.PermissionResult.Allow(); }

    public record ToolSpec(String server, String tool) {}
    public record Input(String server, String tool, List<ToolSpec> tools) {}
    public record Output(String status, List<String> loadedTools, List<String> errors, String message, String error) {}
}
