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
 * AskUserQuestionTool - asks the user a question with optional choices.
 */
public final class AskUserQuestionTool implements Tool<AskUserQuestionTool.Input, AskUserQuestionTool.Output> {
    private static final Logger log = LoggerFactory.getLogger(AskUserQuestionTool.class);

    @Override public String name() { return "AskUserQuestionTool"; }
    @Override public ToolInputJSONSchema inputJSONSchema() {
        return new ToolInputJSONSchema("Ask the user a question to gather preferences, clarify instructions, or get decisions.", null);
    }

    @Override public Input parseInput(ObjectNode raw) {
        var questions = new java.util.ArrayList<QuestionDef>();
        if (raw.has("questions") && raw.get("questions").isArray()) {
            for (var qNode : raw.get("questions")) {
                var opts = new java.util.ArrayList<QuestionOption>();
                if (qNode.has("options") && qNode.get("options").isArray()) {
                    for (var oNode : qNode.get("options"))
                        opts.add(new QuestionOption(oNode.path("label").asText(""), oNode.path("description").asText("")));
                }
                questions.add(new QuestionDef(qNode.path("question").asText(""), qNode.path("header").asText(""),
                        qNode.path("multiSelect").asBoolean(false), List.copyOf(opts)));
            }
        }
        return new Input(List.copyOf(questions));
    }

    @Override
    public ToolResult<Output> call(Input input, ToolUseContext ctx, CanUseToolFn canUse,
                                   Message.Assistant parent, Consumer<ToolProgressData> onProgress) {
        log.info("Asking user: {}", input.questions.stream().map(QuestionDef::question).toList());
        return ToolResult.success(new Output(input.questions, "awaiting_response"));
    }

    @Override public String description(Input input, DescriptionOptions opts) {
        return "Ask user: " + (input.questions.isEmpty() ? "question" : input.questions.getFirst().question().substring(0, Math.min(40, input.questions.getFirst().question().length())));
    }
    @Override public Permission.PermissionResult checkPermissions(Input input, ToolUseContext ctx) { return new Permission.PermissionResult.Allow(); }
    @Override public boolean isReadOnly(Input input) { return true; }

    public record QuestionDef(String question, String header, boolean multiSelect, List<QuestionOption> options) {}
    public record QuestionOption(String label, String description) {}
    public record Input(List<QuestionDef> questions) {}
    public record Output(List<QuestionDef> questions, String status) {}
}
