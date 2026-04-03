package com.anthropic.claudecode.tools.impl;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.types.Message;
import com.anthropic.claudecode.types.Permission;
import com.anthropic.claudecode.types.Tools.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Task tools: TaskStore, TaskCreateTool, TaskUpdateTool, TaskListTool.
 */
public final class TaskTools {
    private TaskTools() {}

    // ─── In-memory task store ─────────────────────────────────
    public static final class TaskStore {
        private static final ConcurrentHashMap<String, TaskItem> tasks = new ConcurrentHashMap<>();
        private static final AtomicInteger idCounter = new AtomicInteger(1);

        public static TaskItem create(TaskItem item) {
            String id = "task-" + idCounter.getAndIncrement();
            TaskItem task = new TaskItem(id, item.content(), item.status(), item.activeForm(), item.owner(), item.metadata());
            tasks.put(id, task);
            return task;
        }
        public static TaskItem update(String id, java.util.function.UnaryOperator<TaskItem> updater) {
            TaskItem existing = tasks.get(id);
            if (existing == null) return null;
            TaskItem updated = updater.apply(existing);
            tasks.put(id, updated);
            return updated;
        }
        public static TaskItem get(String id) { return tasks.get(id); }
        public static List<TaskItem> getAll() { return List.copyOf(tasks.values()); }
        public static boolean delete(String id) { return tasks.remove(id) != null; }
    }

    public record TaskItem(String id, String content, String status, String activeForm, String owner, Map<String, String> metadata) {
        public TaskItem(String id, String content, String status, String activeForm) { this(id, content, status, activeForm, null, Map.of()); }
    }

    // ─── TaskCreateTool ───────────────────────────────────────
    public static final class TaskCreateTool implements Tool<TaskCreateTool.Input, TaskCreateTool.Output> {
        @Override public String name() { return "TaskCreateTool"; }
        @Override public ToolInputJSONSchema inputJSONSchema() { return new ToolInputJSONSchema("Create a new task for tracking work items.", null); }
        @Override public Input parseInput(ObjectNode raw) {
            return new Input(req(raw, "content"), raw.path("activeForm").asText(""), raw.path("status").asText("pending"));
        }
        @Override
        public ToolResult<Output> call(Input input, ToolUseContext ctx, CanUseToolFn canUse,
                                       Message.Assistant parent, Consumer<ToolProgressData> onProgress) {
            TaskItem task = TaskStore.create(new TaskItem("", input.content, input.status, input.activeForm));
            return ToolResult.success(new Output(task.id(), task.content(), task.status()));
        }
        @Override public String description(Input input, DescriptionOptions opts) { return "Create task: " + input.content.substring(0, Math.min(40, input.content.length())); }
        @Override public Permission.PermissionResult checkPermissions(Input input, ToolUseContext ctx) { return new Permission.PermissionResult.Allow(); }
        @Override public ValidationResult validateInput(Input input, ToolUseContext ctx) {
            return input.content.isBlank() ? new ValidationResult.Failure("Content cannot be empty", "400") : ValidationResult.Success.INSTANCE;
        }
        private static String req(ObjectNode n, String f) { if (!n.has(f)) throw new IllegalArgumentException("Missing: " + f); return n.get(f).asText(); }
        public record Input(String content, String activeForm, String status) {}
        public record Output(String taskId, String content, String status) {}
    }

    // ─── TaskUpdateTool ───────────────────────────────────────
    public static final class TaskUpdateTool implements Tool<TaskUpdateTool.Input, TaskUpdateTool.Output> {
        @Override public String name() { return "TaskUpdateTool"; }
        @Override public ToolInputJSONSchema inputJSONSchema() { return new ToolInputJSONSchema("Update an existing task's status or content.", null); }
        @Override public Input parseInput(ObjectNode raw) {
            return new Input(req(raw, "task_id"), raw.has("status") ? raw.get("status").asText() : null,
                    raw.has("content") ? raw.get("content").asText() : null, raw.has("activeForm") ? raw.get("activeForm").asText() : null);
        }
        @Override
        public ToolResult<Output> call(Input input, ToolUseContext ctx, CanUseToolFn canUse,
                                       Message.Assistant parent, Consumer<ToolProgressData> onProgress) {
            TaskItem updated = TaskStore.update(input.taskId, task ->
                    new TaskItem(task.id(),
                            input.content != null ? input.content : task.content(),
                            input.status != null ? input.status : task.status(),
                            input.activeForm != null ? input.activeForm : task.activeForm(),
                            task.owner(), task.metadata()));
            if (updated == null) return ToolResult.error(new Output(null, null, false, "Task not found: " + input.taskId));
            return ToolResult.success(new Output(updated.id(), updated.status(), true, null));
        }
        @Override public String description(Input input, DescriptionOptions opts) { return "Update task " + input.taskId; }
        @Override public Permission.PermissionResult checkPermissions(Input input, ToolUseContext ctx) { return new Permission.PermissionResult.Allow(); }
        private static String req(ObjectNode n, String f) { if (!n.has(f)) throw new IllegalArgumentException("Missing: " + f); return n.get(f).asText(); }
        public record Input(String taskId, String status, String content, String activeForm) {}
        public record Output(String taskId, String status, boolean success, String error) {}
    }

    // ─── TaskListTool ─────────────────────────────────────────
    public static final class TaskListTool implements Tool<TaskListTool.Input, TaskListTool.Output> {
        @Override public String name() { return "TaskListTool"; }
        @Override public ToolInputJSONSchema inputJSONSchema() { return new ToolInputJSONSchema("List all tasks, optionally filtered by status.", null); }
        @Override public Input parseInput(ObjectNode raw) { return new Input(raw.has("status") ? raw.get("status").asText() : null); }
        @Override
        public ToolResult<Output> call(Input input, ToolUseContext ctx, CanUseToolFn canUse,
                                       Message.Assistant parent, Consumer<ToolProgressData> onProgress) {
            List<TaskItem> tasks = TaskStore.getAll();
            if (input.statusFilter != null) tasks = tasks.stream().filter(t -> input.statusFilter.equals(t.status())).toList();
            return ToolResult.success(new Output(tasks, tasks.size()));
        }
        @Override public String description(Input input, DescriptionOptions opts) { return "List tasks" + (input.statusFilter != null ? " (status=" + input.statusFilter + ")" : ""); }
        @Override public Permission.PermissionResult checkPermissions(Input input, ToolUseContext ctx) { return new Permission.PermissionResult.Allow(); }
        @Override public boolean isReadOnly(Input input) { return true; }
        @Override public boolean isConcurrencySafe(Input input) { return true; }
        public record Input(String statusFilter) {}
        public record Output(List<TaskItem> tasks, int totalCount) {}
    }
}
