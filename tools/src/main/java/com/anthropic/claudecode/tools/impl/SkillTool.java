package com.anthropic.claudecode.tools.impl;

import com.anthropic.claudecode.services.skill.SkillRegistry;
import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.types.Message;
import com.anthropic.claudecode.types.Permission;
import com.anthropic.claudecode.types.Tools.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * SkillTool - invokes registered skills (slash commands).
 */
public final class SkillTool implements Tool<SkillTool.Input, SkillTool.Output> {
    private static final Logger log = LoggerFactory.getLogger(SkillTool.class);

    @Override public String name() { return "SkillTool"; }
    @Override public List<String> aliases() { return List.of("Skill"); }
    @Override public ToolInputJSONSchema inputJSONSchema() {
        return new ToolInputJSONSchema("Execute a skill within the conversation. Skills provide expert-level implementations.", null);
    }

    @Override public Input parseInput(ObjectNode raw) {
        return new Input(req(raw, "skill"), raw.has("args") ? raw.get("args").asText() : null);
    }

    @Override
    public ToolResult<Output> call(Input input, ToolUseContext ctx, CanUseToolFn canUse,
                                   Message.Assistant parent, Consumer<ToolProgressData> onProgress) {
        log.info("Invoking skill: {}", input.skill);
        if (onProgress != null) onProgress.accept(new ToolProgressData.SkillToolProgress(input.skill, "resolving"));

        SkillRegistry registry = SkillRegistry.createDefault();
        var skillDef = registry.get(input.skill);
        if (skillDef.isEmpty()) {
            log.warn("Skill not found: {}", input.skill);
            String available = registry.getAll().stream().map(SkillRegistry.SkillDefinition::name).collect(Collectors.joining(", "));
            return new ToolResult<>(new Output(input.skill, "error", null, "Skill '" + input.skill + "' not found. Available: " + available), true);
        }

        if (onProgress != null) onProgress.accept(new ToolProgressData.SkillToolProgress(input.skill, "executing"));
        var def = skillDef.get();
        String result = "Skill: " + def.name() + "\nDescription: " + def.description()
                + (input.args != null ? "\nArguments: " + input.args : "")
                + "\n\nInstructions:\n" + def.instructions();
        return ToolResult.success(new Output(input.skill, "completed", result, null));
    }

    @Override public String description(Input input, DescriptionOptions opts) { return "Run skill: " + input.skill; }
    @Override public Permission.PermissionResult checkPermissions(Input input, ToolUseContext ctx) { return new Permission.PermissionResult.Allow(); }
    private static String req(ObjectNode n, String f) { if (!n.has(f)) throw new IllegalArgumentException("Missing: " + f); return n.get(f).asText(); }

    public record Input(String skill, String args) {}
    public record Output(String skill, String status, String result, String error) {}
}
