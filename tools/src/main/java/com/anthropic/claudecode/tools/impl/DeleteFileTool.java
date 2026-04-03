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

/**
 * DeleteFileTool - safely deletes files from the filesystem.
 */
public final class DeleteFileTool implements Tool<DeleteFileTool.Input, DeleteFileTool.Output> {
    private static final Logger log = LoggerFactory.getLogger(DeleteFileTool.class);

    @Override public String name() { return "DeleteFileTool"; }
    @Override public List<String> aliases() { return List.of("DeleteFile", "delete_file"); }
    @Override public ToolInputJSONSchema inputJSONSchema() {
        return new ToolInputJSONSchema("Delete a file. Requires absolute path. Cannot delete directories.", null);
    }

    @Override public Input parseInput(ObjectNode raw) {
        return new Input(req(raw, "file_path"));
    }

    @Override
    public ToolResult<Output> call(Input input, ToolUseContext ctx, CanUseToolFn canUse,
                                   Message.Assistant parent, Consumer<ToolProgressData> onProgress) {
        File file = new File(input.filePath);
        if (!file.isAbsolute()) return ToolResult.error(new Output(null, false, null, "Path must be absolute"));
        if (!file.exists()) return ToolResult.error(new Output(null, false, null, "File not found"));
        if (file.isDirectory()) return ToolResult.error(new Output(null, false, null, "Cannot delete directories"));
        try {
            long size = file.length();
            if (file.delete()) {
                log.info("Deleted file: {} ({} bytes)", input.filePath, size);
                return ToolResult.success(new Output(input.filePath, true, size, null));
            }
            return ToolResult.error(new Output(null, false, null, "Failed to delete"));
        } catch (Exception e) {
            return ToolResult.error(new Output(null, false, null, e.getMessage()));
        }
    }

    @Override public String description(Input input, DescriptionOptions opts) { return "Delete " + new File(input.filePath).getName(); }
    @Override public Permission.PermissionResult checkPermissions(Input input, ToolUseContext ctx) {
        return new Permission.PermissionResult.Ask("Delete file: " + input.filePath + "?", null, null);
    }
    @Override public boolean isDestructive(Input input) { return true; }
    private static String req(ObjectNode n, String f) { if (!n.has(f)) throw new IllegalArgumentException("Missing: " + f); return n.get(f).asText(); }

    public record Input(String filePath) {}
    public record Output(String filePath, boolean deleted, Long sizeBytes, String error) {}
}
