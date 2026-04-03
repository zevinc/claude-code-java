package com.anthropic.claudecode.tools.impl;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.types.Message;
import com.anthropic.claudecode.types.Permission;
import com.anthropic.claudecode.types.Tools.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.function.Consumer;

/**
 * PlanMode tools - EnterPlanModeTool and ExitPlanModeTool.
 */
public final class PlanModeTools {
    private PlanModeTools() {}

    public static final class EnterPlanModeTool implements Tool<EnterPlanModeTool.Input, PlanModeOutput> {
        private static final Logger log = LoggerFactory.getLogger(EnterPlanModeTool.class);

        @Override public String name() { return "EnterPlanModeTool"; }
        @Override public ToolInputJSONSchema inputJSONSchema() {
            return new ToolInputJSONSchema("Enter plan mode to design an implementation approach before coding.", null);
        }
        @Override public Input parseInput(ObjectNode raw) { return new Input(raw.path("plan_file_name").asText("plan")); }

        @Override
        public ToolResult<PlanModeOutput> call(Input input, ToolUseContext ctx, CanUseToolFn canUse,
                                               Message.Assistant parent, Consumer<ToolProgressData> onProgress) {
            log.info("Entering plan mode: {}", input.planFileName);
            return ToolResult.success(new PlanModeOutput("plan", input.planFileName, null, true));
        }

        @Override public String description(Input input, DescriptionOptions opts) { return "Enter plan mode"; }
        @Override public Permission.PermissionResult checkPermissions(Input input, ToolUseContext ctx) { return new Permission.PermissionResult.Allow(); }
        @Override public boolean isReadOnly(Input input) { return true; }

        public record Input(String planFileName) {}
    }

    public static final class ExitPlanModeTool implements Tool<ExitPlanModeTool.Input, PlanModeOutput> {
        private static final Logger log = LoggerFactory.getLogger(ExitPlanModeTool.class);

        @Override public String name() { return "ExitPlanModeTool"; }
        @Override public ToolInputJSONSchema inputJSONSchema() {
            return new ToolInputJSONSchema("Exit plan mode after presenting plan. Transitions to implementation.", null);
        }
        @Override public Input parseInput(ObjectNode raw) {
            return new Input(raw.path("overview").asText(""), raw.has("specFilePath") ? raw.get("specFilePath").asText() : null);
        }

        @Override
        public ToolResult<PlanModeOutput> call(Input input, ToolUseContext ctx, CanUseToolFn canUse,
                                               Message.Assistant parent, Consumer<ToolProgressData> onProgress) {
            log.info("Exiting plan mode: {}", input.overview.substring(0, Math.min(60, input.overview.length())));
            return ToolResult.success(new PlanModeOutput("implement", null, input.overview, false));
        }

        @Override public String description(Input input, DescriptionOptions opts) { return "Exit plan mode"; }
        @Override public Permission.PermissionResult checkPermissions(Input input, ToolUseContext ctx) { return new Permission.PermissionResult.Allow(); }

        public record Input(String overview, String specFilePath) {}
    }

    public record PlanModeOutput(String mode, String planFileName, String overview, boolean active) {}
}
