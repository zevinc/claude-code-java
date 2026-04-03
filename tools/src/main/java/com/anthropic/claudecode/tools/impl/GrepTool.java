package com.anthropic.claudecode.tools.impl;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.types.Message;
import com.anthropic.claudecode.types.Permission;
import com.anthropic.claudecode.types.Tools.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * GrepTool - search file contents using regex patterns. Built on ripgrep.
 */
public final class GrepTool implements Tool<GrepTool.Input, GrepTool.Output> {
    private static final Logger log = LoggerFactory.getLogger(GrepTool.class);

    @Override public String name() { return "GrepTool"; }
    @Override public ToolInputJSONSchema inputJSONSchema() {
        return new ToolInputJSONSchema("Search file contents using regex patterns. Supports context lines and output modes.", null);
    }

    @Override public Input parseInput(ObjectNode raw) {
        return new Input(req(raw, "pattern"), str(raw, "path"), str(raw, "glob"), str(raw, "type"),
                intOr(raw, "-C"), intOr(raw, "-B"), intOr(raw, "-A"),
                raw.path("-n").asBoolean(false), raw.path("-i").asBoolean(false),
                raw.path("output_mode").asText("files_with_matches"), intOr(raw, "head_limit"));
    }

    @Override
    public ToolResult<Output> call(Input input, ToolUseContext ctx, CanUseToolFn canUse,
                                   Message.Assistant parent, Consumer<ToolProgressData> onProgress) {
        log.info("Grep: pattern='{}' path={}", input.pattern, input.path != null ? input.path : ".");
        String searchPath = input.path != null ? input.path : System.getProperty("user.dir");
        boolean useRg = isRipgrepAvailable();
        List<String> cmd = useRg ? buildRgCmd(input, searchPath) : buildGrepCmd(input, searchPath);

        try {
            Process p = new ProcessBuilder(cmd).directory(new File(searchPath)).redirectErrorStream(true).start();
            String output = new String(p.getInputStream().readAllBytes());
            int exitCode = p.waitFor();
            if (exitCode > 1)
                return ToolResult.error(new Output(List.of(), 0, false, useRg, "Search failed (exit " + exitCode + ")"));
            List<String> lines = output.lines().filter(l -> !l.isBlank()).toList();
            List<String> limited = input.headLimit != null ? lines.subList(0, Math.min(input.headLimit, lines.size())) : lines;
            return ToolResult.success(new Output(limited, lines.size(), input.headLimit != null && lines.size() > input.headLimit, useRg, null));
        } catch (Exception e) {
            log.error("Grep failed", e);
            return ToolResult.error(new Output(List.of(), 0, false, useRg, e.getMessage()));
        }
    }

    private List<String> buildRgCmd(Input input, String path) {
        var cmd = new ArrayList<>(List.of("rg"));
        switch (input.outputMode) { case "files_with_matches" -> cmd.add("-l"); case "count" -> cmd.add("-c"); }
        if (input.caseInsensitive) cmd.add("-i");
        if (input.showLineNumbers && "content".equals(input.outputMode)) cmd.add("-n");
        if (input.contextLines != null) { cmd.add("-C"); cmd.add(input.contextLines.toString()); }
        if (input.beforeContext != null) { cmd.add("-B"); cmd.add(input.beforeContext.toString()); }
        if (input.afterContext != null) { cmd.add("-A"); cmd.add(input.afterContext.toString()); }
        if (input.glob != null) { cmd.add("--glob"); cmd.add(input.glob); }
        if (input.type != null) { cmd.add("--type"); cmd.add(input.type); }
        cmd.add(input.pattern); cmd.add(path);
        return cmd;
    }

    private List<String> buildGrepCmd(Input input, String path) {
        var cmd = new ArrayList<>(List.of("grep", "-r"));
        switch (input.outputMode) { case "files_with_matches" -> cmd.add("-l"); case "count" -> cmd.add("-c"); }
        if (input.caseInsensitive) cmd.add("-i");
        if (input.showLineNumbers && "content".equals(input.outputMode)) cmd.add("-n");
        if (input.contextLines != null) { cmd.add("-C"); cmd.add(input.contextLines.toString()); }
        if (input.beforeContext != null) { cmd.add("-B"); cmd.add(input.beforeContext.toString()); }
        if (input.afterContext != null) { cmd.add("-A"); cmd.add(input.afterContext.toString()); }
        if (input.glob != null) { cmd.add("--include"); cmd.add(input.glob); }
        cmd.add(input.pattern); cmd.add(path);
        return cmd;
    }

    private boolean isRipgrepAvailable() {
        try { return new ProcessBuilder("rg", "--version").start().waitFor() == 0; }
        catch (Exception e) { return false; }
    }

    @Override public String description(Input input, DescriptionOptions opts) { return "Search: " + input.pattern; }
    @Override public Permission.PermissionResult checkPermissions(Input input, ToolUseContext ctx) { return new Permission.PermissionResult.Allow(); }
    @Override public boolean isReadOnly(Input input) { return true; }
    @Override public boolean isConcurrencySafe(Input input) { return true; }
    @Override public boolean isSearchOrReadCommand(Input input) { return true; }
    @Override public String getActivityDescription(Input input) { return "Searching: " + input.pattern; }
    private static String req(ObjectNode n, String f) { if (!n.has(f)) throw new IllegalArgumentException("Missing: " + f); return n.get(f).asText(); }
    private static String str(ObjectNode n, String f) { return n.has(f) ? n.get(f).asText() : null; }
    private static Integer intOr(ObjectNode n, String f) { return n.has(f) ? n.get(f).asInt() : null; }

    public record Input(String pattern, String path, String glob, String type,
                        Integer contextLines, Integer beforeContext, Integer afterContext,
                        boolean showLineNumbers, boolean caseInsensitive, String outputMode, Integer headLimit) {}
    public record Output(List<String> lines, int totalMatches, boolean truncated, boolean usedRipgrep, String error) {}
}
