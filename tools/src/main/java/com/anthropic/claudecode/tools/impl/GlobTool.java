package com.anthropic.claudecode.tools.impl;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.types.Message;
import com.anthropic.claudecode.types.Permission;
import com.anthropic.claudecode.types.Tools.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.function.Consumer;

/**
 * GlobTool - fast file pattern matching.
 */
public final class GlobTool implements Tool<GlobTool.Input, GlobTool.Output> {
    private static final Logger log = LoggerFactory.getLogger(GlobTool.class);
    private static final int DEFAULT_LIMIT = 200;
    private static final Set<String> SKIP_DIRS = Set.of("node_modules", "build", "dist", ".git", ".gradle", "__pycache__", "target", ".idea");

    @Override public String name() { return "GlobTool"; }
    @Override public ToolInputJSONSchema inputJSONSchema() {
        return new ToolInputJSONSchema("Fast file pattern matching. Returns matching file paths sorted by modification time.", null);
    }

    @Override public Input parseInput(ObjectNode raw) {
        return new Input(req(raw, "pattern"), raw.has("path") ? raw.get("path").asText() : null,
                raw.has("limit") ? raw.get("limit").asInt() : null);
    }

    @Override
    public ToolResult<Output> call(Input input, ToolUseContext ctx, CanUseToolFn canUse,
                                   Message.Assistant parent, Consumer<ToolProgressData> onProgress) {
        String baseDir = input.path != null ? input.path : System.getProperty("user.dir");
        Path basePath = Path.of(baseDir);
        if (!Files.isDirectory(basePath)) return ToolResult.error(new Output(List.of(), 0, false, "Directory not found: " + baseDir));

        try {
            PathMatcher matcher = FileSystems.getDefault().getPathMatcher("glob:" + input.pattern);
            List<long[]> matches = new ArrayList<>(); // [modTime, index]
            List<String> paths = new ArrayList<>();
            int maxResults = input.limit != null ? input.limit : DEFAULT_LIMIT;

            Files.walkFileTree(basePath, new SimpleFileVisitor<>() {
                @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    Path rel = basePath.relativize(file);
                    if (matcher.matches(rel) || matcher.matches(file)) {
                        paths.add(rel.toString());
                        matches.add(new long[]{attrs.lastModifiedTime().toMillis(), paths.size() - 1});
                    }
                    return matches.size() >= maxResults * 2 ? FileVisitResult.TERMINATE : FileVisitResult.CONTINUE;
                }
                @Override public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    String name = dir.getFileName() != null ? dir.getFileName().toString() : "";
                    return (name.startsWith(".") || SKIP_DIRS.contains(name)) ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
                }
                @Override public FileVisitResult visitFileFailed(Path file, IOException exc) { return FileVisitResult.CONTINUE; }
            });

            matches.sort((a, b) -> Long.compare(b[0], a[0]));
            List<String> result = matches.stream().limit(maxResults).map(m -> paths.get((int) m[1])).toList();
            return ToolResult.success(new Output(result, matches.size(), matches.size() > maxResults, null));
        } catch (Exception e) {
            log.error("Glob failed for pattern: {}", input.pattern, e);
            return ToolResult.error(new Output(List.of(), 0, false, e.getMessage()));
        }
    }

    @Override public String description(Input input, DescriptionOptions opts) { return "Glob: " + input.pattern; }
    @Override public Permission.PermissionResult checkPermissions(Input input, ToolUseContext ctx) { return new Permission.PermissionResult.Allow(); }
    @Override public boolean isReadOnly(Input input) { return true; }
    @Override public boolean isConcurrencySafe(Input input) { return true; }
    @Override public boolean isSearchOrReadCommand(Input input) { return true; }
    @Override public String getActivityDescription(Input input) { return "Searching: " + input.pattern; }
    private static String req(ObjectNode n, String f) { if (!n.has(f)) throw new IllegalArgumentException("Missing: " + f); return n.get(f).asText(); }

    public record Input(String pattern, String path, Integer limit) {}
    public record Output(List<String> matches, int totalMatches, boolean truncated, String error) {}
}
