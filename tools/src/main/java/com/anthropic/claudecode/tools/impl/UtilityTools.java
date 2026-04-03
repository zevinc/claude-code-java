package com.anthropic.claudecode.tools.impl;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.types.Message;
import com.anthropic.claudecode.types.Permission;
import com.anthropic.claudecode.types.Tools.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Utility tools: SleepTool, ToolSearchTool, ListFilesTool.
 * Each inner class is a separate tool implementation.
 */
public final class UtilityTools {
    private UtilityTools() {}

    // ==================== SleepTool ====================
    public static final class SleepTool implements Tool<SleepTool.Input, SleepTool.Output> {
        private static final long MAX_SLEEP_MS = 300_000L;

        @Override public String name() { return "SleepTool"; }
        @Override public ToolInputJSONSchema inputJSONSchema() {
            return new ToolInputJSONSchema("Delay execution for a specified number of milliseconds.", null);
        }
        @Override public Input parseInput(ObjectNode raw) {
            long ms = raw.has("duration_ms") ? raw.get("duration_ms").asLong() : raw.has("duration") ? raw.get("duration").asLong() : 1000L;
            return new Input(ms);
        }
        @Override
        public ToolResult<Output> call(Input input, ToolUseContext ctx, CanUseToolFn canUse,
                                       Message.Assistant parent, Consumer<ToolProgressData> onProgress) {
            long capped = Math.min(input.durationMs, MAX_SLEEP_MS);
            try { Thread.sleep(capped); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            return ToolResult.success(new Output(capped));
        }
        @Override public String description(Input input, DescriptionOptions opts) { return "Sleep " + input.durationMs + "ms"; }
        @Override public Permission.PermissionResult checkPermissions(Input input, ToolUseContext ctx) { return new Permission.PermissionResult.Allow(); }
        @Override public boolean isReadOnly(Input input) { return true; }

        public record Input(long durationMs) {}
        public record Output(long sleptMs) {}
    }

    // ==================== ToolSearchTool ====================
    public static final class ToolSearchTool implements Tool<ToolSearchTool.Input, ToolSearchTool.Output> {
        @Override public String name() { return "ToolSearchTool"; }
        @Override public ToolInputJSONSchema inputJSONSchema() {
            return new ToolInputJSONSchema("Search available tools by name or description keyword.", null);
        }
        @Override public Input parseInput(ObjectNode raw) {
            return new Input(raw.has("query") ? raw.get("query").asText() : "");
        }
        @Override
        public ToolResult<Output> call(Input input, ToolUseContext ctx, CanUseToolFn canUse,
                                       Message.Assistant parent, Consumer<ToolProgressData> onProgress) {
            String q = input.query.toLowerCase();
            var matches = ctx.options().tools().stream().filter(t ->
                    t.name().toLowerCase().contains(q)
                    || (t.inputJSONSchema().description() != null && t.inputJSONSchema().description().toLowerCase().contains(q))
                    || t.aliases().stream().anyMatch(a -> a.toLowerCase().contains(q))
                    || (t.searchHint() != null && t.searchHint().toLowerCase().contains(q)))
                    .map(t -> new SearchResult(t.name(), t.inputJSONSchema().description() != null ? t.inputJSONSchema().description() : ""))
                    .toList();
            return ToolResult.success(new Output(matches, matches.size()));
        }
        @Override public String description(Input input, DescriptionOptions opts) { return "Search tools: " + input.query; }
        @Override public Permission.PermissionResult checkPermissions(Input input, ToolUseContext ctx) { return new Permission.PermissionResult.Allow(); }
        @Override public boolean isReadOnly(Input input) { return true; }

        public record Input(String query) {}
        public record SearchResult(String name, String description) {}
        public record Output(List<SearchResult> results, int totalFound) {}
    }

    // ==================== ListFilesTool ====================
    public static final class ListFilesTool implements Tool<ListFilesTool.Input, ListFilesTool.Output> {
        private static final int MAX_ENTRIES = 500;

        @Override public String name() { return "ListFilesTool"; }
        @Override public ToolInputJSONSchema inputJSONSchema() {
            return new ToolInputJSONSchema("List files and directories in a given path.", null);
        }
        @Override public Input parseInput(ObjectNode raw) {
            return new Input(raw.has("path") ? raw.get("path").asText() : System.getProperty("user.dir"),
                    raw.path("recursive").asBoolean(false));
        }
        @Override
        public ToolResult<Output> call(Input input, ToolUseContext ctx, CanUseToolFn canUse,
                                       Message.Assistant parent, Consumer<ToolProgressData> onProgress) {
            File dir = new File(input.path);
            if (!dir.isDirectory()) return ToolResult.error(new Output(List.of(), 0, "Not a directory: " + input.path));
            List<FileEntry> entries;
            if (input.recursive) {
                entries = Stream.of(dir.listFiles() != null ? dir.listFiles() : new File[0])
                        .limit(MAX_ENTRIES).map(f -> toEntry(f, dir)).toList();
            } else {
                entries = Stream.of(dir.listFiles() != null ? dir.listFiles() : new File[0])
                        .limit(MAX_ENTRIES).map(f -> toEntry(f, dir)).toList();
            }
            return ToolResult.success(new Output(entries, entries.size(), null));
        }

        private FileEntry toEntry(File f, File base) {
            return new FileEntry(f.getName(), f.isDirectory(), f.isFile() ? f.length() : null);
        }

        @Override public String description(Input input, DescriptionOptions opts) { return "List " + input.path; }
        @Override public Permission.PermissionResult checkPermissions(Input input, ToolUseContext ctx) { return new Permission.PermissionResult.Allow(); }
        @Override public boolean isReadOnly(Input input) { return true; }
        @Override public boolean isSearchOrReadCommand(Input input) { return true; }

        public record Input(String path, boolean recursive) {}
        public record FileEntry(String name, boolean isDirectory, Long size) {}
        public record Output(List<FileEntry> entries, int totalCount, String error) {}
    }
}
