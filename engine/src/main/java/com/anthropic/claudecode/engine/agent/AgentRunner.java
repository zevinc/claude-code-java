package com.anthropic.claudecode.engine.agent;

import com.anthropic.claudecode.engine.execution.ToolExecutor;
import com.anthropic.claudecode.services.api.AnthropicClient;
import com.anthropic.claudecode.services.api.ApiTypes;
import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.ToolRegistry;
import com.anthropic.claudecode.types.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * AgentRunner - manages subagent lifecycle with multi-turn tool use.
 * Each subagent runs with isolated message history and its own tool subset.
 */
public class AgentRunner {
    private static final Logger log = LoggerFactory.getLogger(AgentRunner.class);
    public static final int MAX_AGENT_ITERATIONS = 15;

    private final AnthropicClient apiClient;
    private final ToolRegistry parentToolRegistry;
    private final ToolExecutor toolExecutor;
    private final String model;
    private final Map<String, AgentState> runningAgents = new ConcurrentHashMap<>();
    private final AtomicInteger agentCounter = new AtomicInteger(0);

    public AgentRunner(AnthropicClient apiClient, ToolRegistry parentToolRegistry,
                       ToolExecutor toolExecutor, String model) {
        this.apiClient = apiClient;
        this.parentToolRegistry = parentToolRegistry;
        this.toolExecutor = toolExecutor;
        this.model = model != null ? model : "claude-sonnet-4-20250514";
    }

    public AgentResult spawn(String prompt, String agentType, Consumer<AgentProgress> onProgress) {
        String agentId = "agent-" + agentCounter.incrementAndGet() + "-" + System.currentTimeMillis();
        log.info("Spawning agent {} (type={})", agentId, agentType);

        var state = new AgentState(agentId, agentType, AgentStatus.RUNNING);
        runningAgents.put(agentId, state);

        try {
            if (onProgress != null) onProgress.accept(new AgentProgress(agentId, "spawning", "Initializing agent..."));

            String systemPrompt = buildAgentSystemPrompt(agentType, prompt);
            var agentTools = getToolsForAgentType(agentType);
            var agentToolDefs = agentTools.stream()
                    .map(t -> new ApiTypes.ApiTool(t.name(), t.inputJSONSchema().description() != null ? t.inputJSONSchema().description() : "", t.inputJSONSchema().schema()))
                    .toList();

            List<ApiTypes.ApiMessage> messages = new ArrayList<>();
            messages.add(new ApiTypes.ApiMessage("user", prompt));

            if (onProgress != null) onProgress.accept(new AgentProgress(agentId, "running", "Processing..."));

            String finalText = "";
            int iteration = 0;
            int totalToolResults = 0;

            while (iteration < MAX_AGENT_ITERATIONS) {
                iteration++;
                if (onProgress != null) onProgress.accept(new AgentProgress(agentId, "iteration_" + iteration,
                        "Agent iteration " + iteration + "/" + MAX_AGENT_ITERATIONS));

                var request = new ApiTypes.MessageRequest(model, List.copyOf(messages), systemPrompt, 16000,
                        agentToolDefs.isEmpty() ? null : agentToolDefs, false);
                var response = apiClient.sendMessage(request).blockingGet();

                List<String> textParts = new ArrayList<>();
                List<ToolUseBlock> toolUseBlocks = new ArrayList<>();

                if (response.content() != null) {
                    for (var block : response.content()) {
                        String type = block.path("type").asText("");
                        if ("text".equals(type)) textParts.add(block.path("text").asText(""));
                        else if ("tool_use".equals(type)) {
                            toolUseBlocks.add(new ToolUseBlock(
                                    block.path("id").asText(""), block.path("name").asText(""),
                                    block.has("input") ? (ObjectNode) block.get("input") : com.fasterxml.jackson.databind.ObjectMapper.class.getDeclaredConstructor().newInstance().createObjectNode()));
                        }
                    }
                }

                String responseText = String.join("\n", textParts);
                messages.add(new ApiTypes.ApiMessage("assistant", responseText));

                if (toolUseBlocks.isEmpty()) { finalText = responseText; break; }

                List<String> toolResultParts = new ArrayList<>();
                for (var tb : toolUseBlocks) {
                    log.info("Agent {} executing tool: {}", agentId, tb.name);
                    if (onProgress != null) onProgress.accept(new AgentProgress(agentId, "tool_use", "Using tool: " + tb.name));
                    var result = executeAgentTool(agentId, tb, agentTools);
                    totalToolResults++;
                    toolResultParts.add("[" + tb.name + "]: " + (result.isError() ? "Error: " + result.error() : (result.output() != null ? result.output() : "OK")));
                }
                messages.add(new ApiTypes.ApiMessage("user", String.join("\n\n", toolResultParts)));
                finalText = responseText;
            }

            state.status = AgentStatus.COMPLETED;
            if (onProgress != null) onProgress.accept(new AgentProgress(agentId, "completed", "Completed in " + iteration + " iteration(s)"));
            return new AgentResult(agentId, agentType, "completed", finalText.isEmpty() ? "Agent completed with no text output" : finalText, null, iteration, totalToolResults);
        } catch (Exception e) {
            log.error("Agent {} failed", agentId, e);
            state.status = AgentStatus.FAILED;
            return new AgentResult(agentId, agentType, "failed", null, e.getMessage(), 0, 0);
        } finally {
            runningAgents.remove(agentId);
        }
    }

    @SuppressWarnings("unchecked")
    private ToolExecutor.ToolExecutionResult executeAgentTool(String agentId, ToolUseBlock toolBlock, List<Tool<?, ?>> agentTools) {
        if (toolExecutor == null)
            return new ToolExecutor.ToolExecutionResult(toolBlock.name, null, "No ToolExecutor", true, 0, false, false);

        var context = new Tool.ToolUseContext(
                new Tool.ToolUseOptions(false, model, agentTools, false, false, null, null, null),
                Tool.AppState::new, s -> s, List.of(), null, null, null, "subagent", null, null);

        var parentMessage = new Message.Assistant("agent-msg-" + System.currentTimeMillis(),
                Instant.now().toString(), List.of(new ContentBlock.Text("Agent tool use")), null, null, null);

        Tool.CanUseToolFn canUseTool = (n, i) -> new Permission.PermissionResult.Allow();
        return toolExecutor.execute(toolBlock.name, toolBlock.input, context, canUseTool, parentMessage, null);
    }

    private List<Tool<?, ?>> getToolsForAgentType(String agentType) {
        var allTools = parentToolRegistry.getEnabledTools();
        Set<String> allowed = switch (agentType) {
            case "explore-agent" -> Set.of("Read", "FileRead", "Glob", "GlobTool", "Grep", "GrepTool", "Bash");
            case "code-reviewer" -> Set.of("Read", "FileRead", "Glob", "GlobTool", "Grep", "GrepTool", "Bash", "WebSearch", "WebFetch");
            case "browser-agent" -> Set.of("Read", "FileRead", "Glob", "GlobTool", "Grep", "GrepTool", "WebFetch", "WebSearch");
            case "plan-agent" -> Set.of("Read", "FileRead", "Glob", "GlobTool", "Grep", "GrepTool", "Bash");
            default -> allTools.stream().map(Tool::name).collect(Collectors.toSet());
        };
        return allTools.stream().filter(t -> allowed.contains(t.name())).toList();
    }

    private String buildAgentSystemPrompt(String agentType, String taskPrompt) {
        String role = switch (agentType) {
            case "explore-agent" -> "You are a fast codebase exploration agent. Find files, search code, and answer questions quickly.";
            case "code-reviewer" -> "You are a code review agent. Review changes for correctness, security, performance, and test impact.";
            case "plan-agent" -> "You are a software architect agent. Design implementation plans with step-by-step approaches.";
            case "browser-agent" -> "You are a browser automation agent. Navigate websites, fill forms, and extract information.";
            default -> "You are a general-purpose coding agent. Handle complex multi-step tasks autonomously.";
        };
        return role + "\n\nTask: " + taskPrompt + "\n\nWork autonomously to complete the task. Use tools as needed. Return a concise result when done.";
    }

    public boolean cancel(String agentId) {
        var state = runningAgents.get(agentId);
        if (state == null) return false;
        state.status = AgentStatus.CANCELLED;
        return true;
    }

    public int getRunningCount() { return runningAgents.size(); }

    // Types
    private record ToolUseBlock(String id, String name, ObjectNode input) {}
    public static class AgentState { String agentId; String agentType; AgentStatus status;
        AgentState(String id, String type, AgentStatus s) { agentId = id; agentType = type; status = s; } }
    public enum AgentStatus { PENDING, RUNNING, COMPLETED, FAILED, CANCELLED }
    public record AgentProgress(String agentId, String status, String message) {}
    public record AgentResult(String agentId, String agentType, String status, String result,
                               String error, int iterations, int toolResults) {}
}
