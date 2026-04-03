package com.anthropic.claudecode.tools.impl;

import com.anthropic.claudecode.services.api.AnthropicClient;
import com.anthropic.claudecode.services.api.ApiTypes;
import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.types.*;
import com.anthropic.claudecode.types.Tools.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.*;
import java.util.function.Consumer;

/**
 * AgentTool - spawns subagents with multi-turn tool use.
 */
public final class AgentTool implements Tool<AgentTool.Input, AgentTool.Output> {
    private static final Logger log = LoggerFactory.getLogger(AgentTool.class);
    private static final int MAX_AGENT_ITERATIONS = 15;
    private static final ObjectMapper mapper = new ObjectMapper();

    @Override public String name() { return "AgentTool"; }
    @Override public List<String> aliases() { return List.of("Agent", "Task"); }
    @Override public ToolInputJSONSchema inputJSONSchema() {
        return new ToolInputJSONSchema("Launch a subagent to handle a complex, multi-step task autonomously.", null);
    }

    @Override public Input parseInput(ObjectNode raw) {
        return new Input(req(raw, "prompt"), raw.has("description") ? raw.get("description").asText() : null,
                raw.path("subagent_type").asText("general-purpose"));
    }

    @Override
    public ToolResult<Output> call(Input input, ToolUseContext ctx, CanUseToolFn canUse,
                                   Message.Assistant parent, Consumer<ToolProgressData> onProgress) {
        log.info("Launching subagent: type={}, prompt={}", input.subagentType, input.prompt.substring(0, Math.min(80, input.prompt.length())));
        String agentId = "agent-" + System.currentTimeMillis();
        AnthropicClient apiClient = ctx.getAppState().get().apiClient();
        if (apiClient == null) return ToolResult.error(new Output(agentId, input.subagentType, "error", null, "Agent requires API client", 0, 0));

        if (onProgress != null) onProgress.accept(new ToolProgressData.AgentToolProgress(agentId, "spawning", null));
        try {
            var result = runAgent(agentId, apiClient, input, ctx, onProgress);
            if (onProgress != null) onProgress.accept(new ToolProgressData.AgentToolProgress(agentId, "completed", null));
            return ToolResult.success(new Output(agentId, input.subagentType, "completed", result.text, null, result.iterations, result.toolUseCount));
        } catch (Exception e) {
            log.error("Agent {} failed", agentId, e);
            return ToolResult.error(new Output(agentId, input.subagentType, "failed", null, e.getMessage(), 0, 0));
        }
    }

    private AgentLoopResult runAgent(String agentId, AnthropicClient apiClient, Input input,
                                     ToolUseContext ctx, Consumer<ToolProgressData> onProgress) throws Exception {
        String systemPrompt = buildAgentSystemPrompt(input.subagentType);
        List<Tool<?, ?>> agentTools = filterToolsForAgentType(input.subagentType, ctx.options().tools());

        List<ApiTypes.ApiTool> apiToolDefs = agentTools.stream().map(t ->
                new ApiTypes.ApiTool(t.name(), t.inputJSONSchema().description() != null ? t.inputJSONSchema().description() : "", t.inputJSONSchema().schema())
        ).toList();

        List<ApiTypes.ApiMessage> messages = new ArrayList<>();
        messages.add(new ApiTypes.ApiMessage("user", input.prompt));
        String finalText = "";
        int totalToolUses = 0;

        for (int iter = 1; iter <= MAX_AGENT_ITERATIONS; iter++) {
            if (onProgress != null) onProgress.accept(new ToolProgressData.AgentToolProgress(agentId, "iteration_" + iter, null));

            var request = new ApiTypes.MessageRequest(
                    ctx.options().mainLoopModel(), List.copyOf(messages), systemPrompt, 16000,
                    apiToolDefs.isEmpty() ? null : apiToolDefs, false);
            var response = apiClient.sendMessage(request).blockingGet();

            List<String> textParts = new ArrayList<>();
            List<ToolUseBlock> toolUseBlocks = new ArrayList<>();

            if (response.content() != null) {
                for (ObjectNode block : response.content()) {
                    String type = block.path("type").asText("");
                    if ("text".equals(type)) textParts.add(block.path("text").asText(""));
                    else if ("tool_use".equals(type)) {
                        String id = block.path("id").asText("");
                        String name = block.path("name").asText("");
                        ObjectNode inputNode = block.has("input") ? (ObjectNode) block.get("input") : mapper.createObjectNode();
                        toolUseBlocks.add(new ToolUseBlock(id, name, inputNode));
                    }
                }
            }

            String responseText = String.join("\n", textParts);
            messages.add(new ApiTypes.ApiMessage("assistant", responseText));

            if (toolUseBlocks.isEmpty()) return new AgentLoopResult(responseText, iter, totalToolUses);

            List<String> toolResults = new ArrayList<>();
            for (var tu : toolUseBlocks) {
                totalToolUses++;
                if (onProgress != null) onProgress.accept(new ToolProgressData.AgentToolProgress(agentId, "tool:" + tu.name, null));
                Tool<?, ?> tool = agentTools.stream().filter(t -> t.name().equals(tu.name)).findFirst().orElse(null);
                if (tool == null) { toolResults.add("[" + tu.name + "]: Error - tool not found"); continue; }
                try {
                    @SuppressWarnings("unchecked") Tool<Object, Object> typedTool = (Tool<Object, Object>) tool;
                    Object parsedInput = typedTool.parseInput(tu.input);
                    var dummyCtx = new ToolUseContext(new ToolUseOptions(false, ctx.options().mainLoopModel(), ctx.options().tools(), false, false, null, null, null),
                            () -> new AppState(), s -> s, List.of(), null, null, null, null, null, null);
                    var dummyParent = new Message.Assistant("agent-" + agentId, Instant.now().toString(), List.of(new ContentBlock.Text("agent")), null, null, null);
                    CanUseToolFn canUseAll = (n, i) -> new Permission.PermissionResult.Allow();
                    var result = typedTool.call(parsedInput, dummyCtx, canUseAll, dummyParent, null);
                    String out = result.data() != null ? result.data().toString() : "OK";
                    toolResults.add("[" + tu.name + "]: " + out.substring(0, Math.min(2000, out.length())));
                } catch (Exception e) {
                    toolResults.add("[" + tu.name + "]: Error - " + e.getMessage());
                }
            }
            messages.add(new ApiTypes.ApiMessage("user", String.join("\n\n", toolResults)));
            finalText = responseText;
        }
        return new AgentLoopResult(finalText, MAX_AGENT_ITERATIONS, totalToolUses);
    }

    private List<Tool<?, ?>> filterToolsForAgentType(String agentType, List<Tool<?, ?>> allTools) {
        Set<String> allowed = switch (agentType) {
            case "explore-agent" -> Set.of("Read", "FileRead", "Glob", "GlobTool", "Grep", "GrepTool", "Bash", "BashTool");
            case "code-reviewer" -> Set.of("Read", "FileRead", "Glob", "GlobTool", "Grep", "GrepTool", "Bash", "BashTool", "WebSearch", "WebFetch");
            case "browser-agent" -> Set.of("Read", "FileRead", "Glob", "GlobTool", "Grep", "GrepTool", "WebFetch", "WebSearch");
            case "plan-agent" -> Set.of("Read", "FileRead", "Glob", "GlobTool", "Grep", "GrepTool", "Bash", "BashTool");
            default -> new HashSet<>(allTools.stream().map(Tool::name).toList());
        };
        return allTools.stream().filter(t -> allowed.contains(t.name())).toList();
    }

    private String buildAgentSystemPrompt(String agentType) {
        String role = switch (agentType) {
            case "explore-agent" -> "You are a fast codebase exploration agent. Find files, search code, and answer questions quickly.";
            case "code-reviewer" -> "You are a code review agent. Review changes for correctness, security, performance, and test impact.";
            case "plan-agent" -> "You are a software architect agent. Design implementation plans with step-by-step approaches.";
            case "browser-agent" -> "You are a browser automation agent. Navigate websites, fill forms, and extract information.";
            default -> "You are a general-purpose coding agent. Handle complex multi-step tasks autonomously.";
        };
        return role + "\n\nWork autonomously. Use tools as needed. Return a concise result when done.";
    }

    @Override public String description(Input input, DescriptionOptions opts) { return input.description != null ? input.description : "Launch " + input.subagentType + " agent"; }
    @Override public Permission.PermissionResult checkPermissions(Input input, ToolUseContext ctx) { return new Permission.PermissionResult.Allow(); }
    @Override public String getActivityDescription(Input input) { return input.description != null ? input.description : "Running " + input.subagentType + " agent"; }
    private static String req(ObjectNode n, String f) { if (!n.has(f)) throw new IllegalArgumentException("Missing: " + f); return n.get(f).asText(); }

    private record ToolUseBlock(String id, String name, ObjectNode input) {}
    private record AgentLoopResult(String text, int iterations, int toolUseCount) {}
    public record Input(String prompt, String description, String subagentType) {}
    public record Output(String agentId, String subagentType, String status, String result, String error, int iterations, int toolResults) {}
}
