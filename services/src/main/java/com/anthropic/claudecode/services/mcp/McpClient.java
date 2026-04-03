package com.anthropic.claudecode.services.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.schedulers.Schedulers;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * MCP client - communicates via JSON-RPC over stdio with MCP servers
 * MCP 客户端 - 通过 stdio 上的 JSON-RPC 与 MCP 服务器通信
 */
public class McpClient {
    private static final Logger log = LoggerFactory.getLogger(McpClient.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final String serverName;
    private final String command;
    private final List<String> args;
    private final String workingDirectory;
    private final AtomicInteger requestId = new AtomicInteger(0);

    private Process process;
    private BufferedWriter writer;
    private BufferedReader reader;
    private volatile boolean connected = false;

    public McpClient(String serverName, String command, List<String> args, String workingDirectory) {
        this.serverName = serverName;
        this.command = command;
        this.args = args;
        this.workingDirectory = workingDirectory;
    }

    public Single<Boolean> connect() {
        return Single.<Boolean>fromCallable(() -> {
            try {
                var cmd = new java.util.ArrayList<String>();
                cmd.add(command);
                cmd.addAll(args);

                ProcessBuilder pb = new ProcessBuilder(cmd);
                pb.directory(Path.of(workingDirectory).toFile());
                pb.redirectErrorStream(false);

                process = pb.start();
                writer = new BufferedWriter(new OutputStreamWriter(process.getOutputStream()));
                reader = new BufferedReader(new InputStreamReader(process.getInputStream()));

                // Send initialize request
                ObjectNode initRequest = createRequest("initialize", MAPPER.createObjectNode()
                    .put("protocolVersion", "2024-11-05"));
                sendRequest(initRequest);

                String response = reader.readLine();
                if (response != null) {
                    JsonNode parsed = MAPPER.readTree(response);
                    if (parsed.has("result")) {
                        connected = true;
                        // Send initialized notification
                        sendNotification("notifications/initialized");
                        log.info("Connected to MCP server: {}", serverName);
                        return true;
                    }
                }
                log.warn("Failed to initialize MCP server: {}", serverName);
                return false;
            } catch (Exception e) {
                log.error("Failed to connect to MCP server {}: {}", serverName, e.getMessage());
                return false;
            }
        }).subscribeOn(Schedulers.io());
    }

    public Single<JsonNode> callTool(String toolName, ObjectNode arguments) {
        return Single.<JsonNode>fromCallable(() -> {
            ObjectNode params = MAPPER.createObjectNode();
            params.put("name", toolName);
            params.set("arguments", arguments);

            ObjectNode request = createRequest("tools/call", params);
            sendRequest(request);

            String response = reader.readLine();
            if (response != null) {
                JsonNode parsed = MAPPER.readTree(response);
                return parsed.path("result");
            }
            return MAPPER.createObjectNode().put("error", "No response from MCP server");
        }).subscribeOn(Schedulers.io());
    }

    public Single<JsonNode> listTools() {
        return Single.<JsonNode>fromCallable(() -> {
            ObjectNode request = createRequest("tools/list", MAPPER.createObjectNode());
            sendRequest(request);

            String response = reader.readLine();
            if (response != null) {
                JsonNode parsed = MAPPER.readTree(response);
                return parsed.path("result").path("tools");
            }
            return MAPPER.createArrayNode();
        }).subscribeOn(Schedulers.io());
    }

    public boolean isConnected() { return connected; }
    public String getServerName() { return serverName; }

    public void close() {
        connected = false;
        try {
            if (writer != null) writer.close();
            if (reader != null) reader.close();
            if (process != null) process.destroyForcibly();
        } catch (Exception e) {
            log.debug("Error closing MCP client: {}", e.getMessage());
        }
    }

    private ObjectNode createRequest(String method, JsonNode params) {
        ObjectNode request = MAPPER.createObjectNode();
        request.put("jsonrpc", "2.0");
        request.put("id", requestId.incrementAndGet());
        request.put("method", method);
        request.set("params", params);
        return request;
    }

    private void sendRequest(ObjectNode request) throws IOException {
        String json = MAPPER.writeValueAsString(request);
        writer.write(json);
        writer.newLine();
        writer.flush();
    }

    private void sendNotification(String method) throws IOException {
        ObjectNode notification = MAPPER.createObjectNode();
        notification.put("jsonrpc", "2.0");
        notification.put("method", method);
        String json = MAPPER.writeValueAsString(notification);
        writer.write(json);
        writer.newLine();
        writer.flush();
    }
}
