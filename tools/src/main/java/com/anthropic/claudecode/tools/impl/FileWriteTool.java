package com.anthropic.claudecode.tools.impl;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.types.Message;
import com.anthropic.claudecode.types.Permission;
import com.anthropic.claudecode.types.Tools.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.nio.file.Files;
import java.util.List;
import java.util.function.Consumer;

/**
 * FileWriteTool - writes content to files.
 */
public final class FileWriteTool implements Tool<FileWriteTool.Input, FileWriteTool.Output> {
    private static final Logger log = LoggerFactory.getLogger(FileWriteTool.class);

    @Override public String name() { return "FileWriteTool"; }
    @Override public ToolInputJSONSchema inputJSONSchema() {
        return new ToolInputJSONSchema("Write content to a file. Creates new or overwrites existing. Absolute path required.", null);
    }

    @Override public Input parseInput(ObjectNode raw) {
        return new Input(req(raw, "file_path"), req(raw, "content"));
    }

    @Override
    public ToolResult<Output> call(Input input, ToolUseContext ctx, CanUseToolFn canUse,
                                   Message.Assistant parent, Consumer<ToolProgressData> onProgress) {
        File file = new File(input.filePath);
        boolean isNew = !file.exists();
        try {
            if (file.getParentFile() != null) file.getParentFile().mkdirs();
            Files.writeString(file.toPath(), input.content);
            int bytes = input.content.getBytes().length;
            log.info("{} file: {} ({} bytes)", isNew ? "Created" : "Updated", input.filePath, bytes);
            return ToolResult.success(new Output(input.filePath, bytes, isNew, null));
        } catch (Exception e) {
            log.error("FileWrite failed for {}", input.filePath, e);
            return ToolResult.error(new Output(null, 0, false, e.getMessage()));
        }
    }

    @Override public String description(Input input, DescriptionOptions opts) { return "Write " + input.filePath; }
    @Override public Permission.PermissionResult checkPermissions(Input input, ToolUseContext ctx) {
        String p = input.filePath;
        if (p.contains(".env") || p.contains("credentials") || p.contains("secret"))
            return new Permission.PermissionResult.Ask("Writing to potentially sensitive file: " + p, null, null);
        return new Permission.PermissionResult.Allow();
    }
    @Override public ValidationResult validateInput(Input input, ToolUseContext ctx) {
        if (!input.filePath.startsWith("/")) return new ValidationResult.Failure("file_path must be absolute", "400");
        return ValidationResult.Success.INSTANCE;
    }
    @Override public boolean isDestructive(Input input) { return true; }
    @Override public String getActivityDescription(Input input) { return "Writing " + input.filePath; }

    private static String req(ObjectNode n, String f) { if (!n.has(f)) throw new IllegalArgumentException("Missing: " + f); return n.get(f).asText(); }

    public record Input(String filePath, String content) {}
    public record Output(String filePath, int bytesWritten, boolean isNew, String error) {}
}
