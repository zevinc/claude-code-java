package com.anthropic.claudecode.tools.impl;

import com.anthropic.claudecode.services.mcp.McpManager;
import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.types.Message;
import com.anthropic.claudecode.types.Permission;
import com.anthropic.claudecode.types.Tools.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * ConnectSupabaseTool - connects to Supabase via MCP protocol.
 * Starts the supabase MCP server process and establishes
 * JSON-RPC communication, then lists available tools.
 */
public final class ConnectSupabaseTool implements Tool<ConnectSupabaseTool.Input, ConnectSupabaseTool.Output> {
    private static final Logger log = LoggerFactory.getLogger(ConnectSupabaseTool.class);

    @Override public String name() { return "ConnectSupabaseTool"; }
    @Override public List<String> aliases() { return List.of("ConnectSupabase"); }
    @Override public ToolInputJSONSchema inputJSONSchema() {
        return new ToolInputJSONSchema(
                "Connect to a Supabase MCP server to enable database tools (execute SQL, manage tables, etc.).", null);
    }

    @Override public Input parseInput(ObjectNode raw) { return new Input(); }

    @Override
    public ToolResult<Output> call(Input input, ToolUseContext ctx, CanUseToolFn canUse,
                                   Message.Assistant parent, Consumer<ToolProgressData> onProgress) {
        log.info("Connecting to Supabase MCP server...");
        if (onProgress != null) onProgress.accept(new ToolProgressData.MCPProgress("supabase", "connecting", null));

        String supabaseCmd = System.getenv("SUPABASE_MCP_CMD") != null ? System.getenv("SUPABASE_MCP_CMD") : "npx";
        String argsEnv = System.getenv("SUPABASE_MCP_ARGS");
        List<String> supabaseArgs = argsEnv != null
                ? List.of(argsEnv.split(" "))
                : List.of("-y", "@supabase/mcp-server");

        try {
            McpManager mcpManager = new McpManager();
            var serverConfig = new McpManager.McpServerConfig(supabaseCmd, supabaseArgs, buildSupabaseEnv());
            mcpManager.connectServer("supabase", serverConfig, System.getProperty("user.dir")).blockingGet();

            if (onProgress != null) onProgress.accept(new ToolProgressData.MCPProgress("supabase", "listing_tools", null));

            var registeredTools = mcpManager.getRegisteredTools();
            List<String> toolNames = registeredTools.keySet().stream()
                    .filter(k -> k.startsWith("mcp__supabase__")).collect(Collectors.toList());

            if (onProgress != null) onProgress.accept(new ToolProgressData.MCPProgress("supabase", "connected", null));

            log.info("Supabase connected: {} tools available", toolNames.size());
            var out = new Output("connected",
                    "Supabase MCP server connected. " + toolNames.size() + " tools available: " + String.join(", ", toolNames),
                    toolNames);
            return new ToolResult<>(out, false);
        } catch (Exception e) {
            log.error("Supabase MCP connection failed", e);
            if (onProgress != null) onProgress.accept(new ToolProgressData.MCPProgress("supabase", "error", null));
            var out = new Output("error",
                    "Failed to connect: " + e.getMessage() + ". Ensure Supabase MCP server is available.",
                    List.of());
            return new ToolResult<>(out, true);
        }
    }

    private Map<String, String> buildSupabaseEnv() {
        Map<String, String> env = new HashMap<>();
        for (String key : List.of("SUPABASE_URL", "SUPABASE_ANON_KEY", "SUPABASE_SERVICE_ROLE_KEY", "SUPABASE_ACCESS_TOKEN")) {
            String val = System.getenv(key);
            if (val != null) env.put(key, val);
        }
        return env;
    }

    @Override public String description(Input input, DescriptionOptions opts) { return "Connect Supabase"; }
    @Override public Permission.PermissionResult checkPermissions(Input input, ToolUseContext ctx) {
        return new Permission.PermissionResult.Allow();
    }

    public record Input() {}
    public record Output(String status, String message, List<String> availableTools) {
        @Override public String toString() { return message != null ? message : status; }
    }
}
