package com.anthropic.claudecode.tools.impl;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.types.Message;
import com.anthropic.claudecode.types.Permission;
import com.anthropic.claudecode.types.Tools.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.function.Consumer;

/**
 * FileEditTool - performs exact string replacements in files.
 */
public final class FileEditTool implements Tool<FileEditTool.Input, FileEditTool.Output> {
    private static final Logger log = LoggerFactory.getLogger(FileEditTool.class);
    private static final long MAX_FILE_SIZE = 1L * 1024 * 1024 * 1024;

    @Override public String name() { return "Edit"; }
    @Override public List<String> aliases() { return List.of("edit", "FileEdit", "sed"); }
    @Override public ToolInputJSONSchema inputJSONSchema() {
        return new ToolInputJSONSchema("Performs exact string replacements in files. The old_string must be unique.", null);
    }

    @Override public Input parseInput(ObjectNode raw) {
        return new Input(
                req(raw, "file_path"), req(raw, "old_string"), req(raw, "new_string"),
                raw.has("replace_all") && raw.get("replace_all").asBoolean());
    }

    @Override
    public ToolResult<Output> call(Input input, ToolUseContext ctx, CanUseToolFn canUse,
                                   Message.Assistant parent, Consumer<ToolProgressData> onProgress) {
        log.info("Editing file: {}", input.filePath);
        if (!input.filePath.startsWith("/"))
            return new ToolResult<>(new Output(input.filePath, false, 0, "File path must be absolute"), true);
        File file = new File(input.filePath);
        if (!file.exists()) return new ToolResult<>(new Output(input.filePath, false, 0, "File not found"), true);
        if (file.length() > MAX_FILE_SIZE)
            return new ToolResult<>(new Output(input.filePath, false, 0, "File too large"), true);
        try {
            String content = Files.readString(file.toPath(), StandardCharsets.UTF_8);
            int occ = countOccurrences(content, input.oldString);
            if (occ == 0) {
                String norm = normalizeQuotes(input.oldString);
                int normOcc = !norm.equals(input.oldString) ? countOccurrences(content, norm) : 0;
                if (normOcc > 0) return performReplacement(file, content, norm, input.newString, input.replaceAll, normOcc);
                return new ToolResult<>(new Output(input.filePath, false, 0,
                        "old_string not found in file. Make sure it matches exactly."), true);
            }
            if (occ > 1 && !input.replaceAll)
                return new ToolResult<>(new Output(input.filePath, false, 0,
                        "old_string found " + occ + " times. Use replace_all=true or provide more context."), true);
            return performReplacement(file, content, input.oldString, input.newString, input.replaceAll, occ);
        } catch (Exception e) {
            log.error("Failed to edit file: {}", input.filePath, e);
            return new ToolResult<>(new Output(input.filePath, false, 0, "Error: " + e.getMessage()), true);
        }
    }

    private ToolResult<Output> performReplacement(File file, String content, String old, String rep, boolean all, int occ) throws Exception {
        String newContent = all ? content.replace(old, rep) : content.replaceFirst(java.util.regex.Pattern.quote(old), java.util.regex.Matcher.quoteReplacement(rep));
        Files.writeString(file.toPath(), newContent, StandardCharsets.UTF_8);
        int replacements = all ? occ : 1;
        return new ToolResult<>(new Output(file.getAbsolutePath(), true, replacements,
                "Replaced " + replacements + " occurrence(s) in " + file.getName()), false);
    }

    private int countOccurrences(String content, String search) {
        int count = 0, idx = 0;
        while ((idx = content.indexOf(search, idx)) >= 0) { count++; idx += search.length(); }
        return count;
    }

    private String normalizeQuotes(String text) {
        return text.replace('\u2018', '\'').replace('\u2019', '\'').replace('\u201C', '"').replace('\u201D', '"');
    }

    @Override public String description(Input input, DescriptionOptions opts) { return "Edit " + new File(input.filePath).getName(); }
    @Override public Permission.PermissionResult checkPermissions(Input input, ToolUseContext ctx) {
        return new Permission.PermissionResult.Ask("Edit " + input.filePath + "?", null, null);
    }
    @Override public boolean isDestructive(Input input) { return true; }
    @Override public String getActivityDescription(Input input) { return "Editing " + new File(input.filePath).getName(); }

    private static String req(ObjectNode n, String f) {
        if (!n.has(f)) throw new IllegalArgumentException("Missing: " + f);
        return n.get(f).asText();
    }

    public record Input(String filePath, String oldString, String newString, boolean replaceAll) {}
    public record Output(String filePath, boolean success, int replacements, String message) {
        @Override public String toString() { return message != null ? message : success ? "Edit successful" : "Edit failed"; }
    }
}
