package com.anthropic.claudecode.services.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.reactivex.rxjava3.core.Single;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * MCP manager - manages multiple MCP server connections and tool routing
 * MCP 管理器 - 管理多个 MCP 服务器连接和工具路由
 */
public class McpManager {
    private static final Logger log = LoggerFactory.getLogger(McpManager.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final Map<String, McpClient> clients = new ConcurrentHashMap<>();
    private final Map<String, McpToolInfo> toolMap = new ConcurrentHashMap<>();

    public record McpToolInfo(String serverName, String toolName, String description, ObjectNode inputSchema) {}

    public record McpServerConfig(String command, List<String> args, Map<String, String> env) {}

    /**
     * Connect to an MCP server and register its tools
     */
    public Single<Boolean> connectServer(String name, McpServerConfig config, String workingDir) {
        McpClient client = new McpClient(name, config.command(), config.args(), workingDir);
        clients.put(name, client);

        return client.connect().flatMap(connected -> {
            if (!connected) return Single.just(false);

            return client.listTools().map(toolsNode -> {
                if (toolsNode.isArray()) {
                    for (JsonNode toolNode : toolsNode) {
                        String toolName = toolNode.path("name").asText();
                        String fullName = "mcp__" + name + "__" + toolName;
                        String desc = toolNode.path("description").asText("");
                        ObjectNode schema = toolNode.has("inputSchema")
                            ? (ObjectNode) toolNode.get("inputSchema")
                            : MAPPER.createObjectNode();
                        toolMap.put(fullName, new McpToolInfo(name, toolName, desc, schema));
                        log.debug("Registered MCP tool: {}", fullName);
                    }
                }
                log.info("Connected MCP server '{}' with {} tools", name, toolMap.size());
                return true;
            });
        });
    }

    /**
     * Call an MCP tool by its full name (mcp__server__tool)
     */
    public Single<JsonNode> callTool(String fullToolName, ObjectNode input) {
        McpToolInfo toolInfo = toolMap.get(fullToolName);
        if (toolInfo == null) {
            return Single.error(new IllegalArgumentException("Unknown MCP tool: " + fullToolName));
        }

        McpClient client = clients.get(toolInfo.serverName());
        if (client == null || !client.isConnected()) {
            return Single.error(new IllegalStateException("MCP server not connected: " + toolInfo.serverName()));
        }

        return client.callTool(toolInfo.toolName(), input);
    }

    /**
     * Get all registered MCP tools
     */
    public Map<String, McpToolInfo> getRegisteredTools() {
        return Collections.unmodifiableMap(toolMap);
    }

    /**
     * Check if a tool name is an MCP tool
     */
    public boolean isMcpTool(String toolName) {
        return toolName.startsWith("mcp__") && toolMap.containsKey(toolName);
    }

    /**
     * Disconnect all servers
     */
    public void closeAll() {
        clients.values().forEach(McpClient::close);
        clients.clear();
        toolMap.clear();
    }
}
