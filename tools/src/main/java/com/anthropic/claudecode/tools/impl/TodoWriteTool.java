package com.anthropic.claudecode.tools.impl;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.types.Message;
import com.anthropic.claudecode.types.Permission;
import com.anthropic.claudecode.types.Tools.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * TodoWriteTool - manages task lists with file persistence.
 */
public final class TodoWriteTool implements Tool<TodoWriteTool.Input, TodoWriteTool.Output> {
    private static final Logger log = LoggerFactory.getLogger(TodoWriteTool.class);
    private static final ObjectMapper mapper = new ObjectMapper();

    @Override public String name() { return "TodoWriteTool"; }
    @Override public List<String> aliases() { return List.of("TodoWrite"); }
    @Override public ToolInputJSONSchema inputJSONSchema() {
        return new ToolInputJSONSchema("Create and manage a structured task list for tracking progress.", null);
    }

    @Override public Input parseInput(ObjectNode raw) {
        List<TodoItem> todos = new ArrayList<>();
        if (raw.has("todos") && raw.get("todos").isArray()) {
            for (var elem : raw.get("todos")) {
                todos.add(new TodoItem(elem.path("content").asText(""), elem.path("status").asText("pending"), elem.path("activeForm").asText("")));
            }
        }
        return new Input(List.copyOf(todos));
    }

    @Override
    public ToolResult<Output> call(Input input, ToolUseContext ctx, CanUseToolFn canUse,
                                   Message.Assistant parent, Consumer<ToolProgressData> onProgress) {
        log.info("TodoWrite: {} items", input.todos.size());
        File todoFile = new File(System.getProperty("user.dir"), ".claude/todos.json");
        try {
            todoFile.getParentFile().mkdirs();
            ArrayNode arr = mapper.createArrayNode();
            for (TodoItem t : input.todos) {
                ObjectNode node = mapper.createObjectNode();
                node.put("content", t.content); node.put("status", t.status); node.put("activeForm", t.activeForm);
                arr.add(node);
            }
            mapper.writerWithDefaultPrettyPrinter().writeValue(todoFile, arr);
        } catch (Exception e) { log.debug("Failed to persist todos: {}", e.getMessage()); }

        int pending = (int) input.todos.stream().filter(t -> "pending".equals(t.status)).count();
        int inProgress = (int) input.todos.stream().filter(t -> "in_progress".equals(t.status)).count();
        int completed = (int) input.todos.stream().filter(t -> "completed".equals(t.status)).count();
        return ToolResult.success(new Output(input.todos.size(), pending, inProgress, completed,
                "Todos updated: " + completed + " completed, " + inProgress + " in progress, " + pending + " pending"));
    }

    @Override public String description(Input input, DescriptionOptions opts) { return "Update task list"; }
    @Override public Permission.PermissionResult checkPermissions(Input input, ToolUseContext ctx) { return new Permission.PermissionResult.Allow(); }

    public record TodoItem(String content, String status, String activeForm) {}
    public record Input(List<TodoItem> todos) {}
    public record Output(int totalItems, int pending, int inProgress, int completed, String message) {}
}
