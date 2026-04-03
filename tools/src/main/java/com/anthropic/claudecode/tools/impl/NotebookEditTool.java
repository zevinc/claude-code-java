package com.anthropic.claudecode.tools.impl;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.types.Message;
import com.anthropic.claudecode.types.Permission;
import com.anthropic.claudecode.types.Tools.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

/**
 * NotebookEditTool - edits Jupyter notebook (.ipynb) cells.
 * Supports replace, insert, and delete operations on notebook cells.
 */
public final class NotebookEditTool implements Tool<NotebookEditTool.Input, NotebookEditTool.Output> {
    private static final Logger log = LoggerFactory.getLogger(NotebookEditTool.class);
    private static final ObjectMapper mapper = new ObjectMapper();

    @Override public String name() { return "NotebookEditTool"; }
    @Override public ToolInputJSONSchema inputJSONSchema() {
        return new ToolInputJSONSchema(
                "Edit Jupyter notebook (.ipynb) cells. Supports replace, insert, and delete operations.", null);
    }

    @Override public Input parseInput(ObjectNode raw) {
        String notebookPath = raw.has("notebook_path") ? raw.get("notebook_path").asText() : null;
        if (notebookPath == null) throw new IllegalArgumentException("Missing: notebook_path");
        return new Input(
                notebookPath,
                raw.has("cell_id") ? raw.get("cell_id").asText() : null,
                raw.has("cell_index") ? raw.get("cell_index").asInt() : null,
                raw.has("new_source") ? raw.get("new_source").asText() : "",
                raw.has("cell_type") ? raw.get("cell_type").asText() : "code",
                raw.has("edit_mode") ? raw.get("edit_mode").asText() : "replace"
        );
    }

    @Override
    public ToolResult<Output> call(Input input, ToolUseContext ctx, CanUseToolFn canUse,
                                   Message.Assistant parent, Consumer<ToolProgressData> onProgress) {
        Path path = Path.of(input.notebookPath);
        if (!Files.exists(path)) {
            return new ToolResult<>(new Output(false, null, null, 0, "Notebook not found: " + input.notebookPath), true);
        }

        try {
            ObjectNode notebook = (ObjectNode) mapper.readTree(Files.readString(path, StandardCharsets.UTF_8));
            JsonNode cellsNode = notebook.get("cells");
            if (cellsNode == null || !cellsNode.isArray()) {
                return new ToolResult<>(new Output(false, null, null, 0, "Invalid notebook: no cells array"), true);
            }
            ArrayNode cells = (ArrayNode) cellsNode;

            Integer targetIndex = resolveTargetIndex(cells, input);
            if (targetIndex == null) {
                return new ToolResult<>(new Output(false, null, null, 0, "Cell not found"), true);
            }

            switch (input.editMode) {
                case "replace" -> {
                    if (targetIndex >= cells.size()) {
                        return new ToolResult<>(new Output(false, null, null, 0, "Cell index out of range"), true);
                    }
                    ObjectNode existingCell = (ObjectNode) cells.get(targetIndex);
                    existingCell.set("source", buildSourceArray(input.newSource));
                    cells.set(targetIndex, existingCell);
                }
                case "insert" -> {
                    ObjectNode newCell = mapper.createObjectNode();
                    newCell.put("cell_type", input.cellType);
                    newCell.set("source", buildSourceArray(input.newSource));
                    newCell.set("metadata", mapper.createObjectNode());
                    if ("code".equals(input.cellType)) {
                        newCell.set("outputs", mapper.createArrayNode());
                        newCell.putNull("execution_count");
                    }
                    int insertIdx = Math.min(targetIndex, cells.size());
                    cells.insert(insertIdx, newCell);
                }
                case "delete" -> {
                    if (targetIndex >= cells.size()) {
                        return new ToolResult<>(new Output(false, null, null, 0, "Cell index out of range"), true);
                    }
                    cells.remove(targetIndex);
                }
                default -> {
                    return new ToolResult<>(new Output(false, null, null, 0, "Unknown edit_mode: " + input.editMode), true);
                }
            }

            notebook.set("cells", cells);
            Files.writeString(path, mapper.writerWithDefaultPrettyPrinter().writeValueAsString(notebook), StandardCharsets.UTF_8);

            var result = new Output(true, input.editMode, targetIndex, cells.size(), null);
            return new ToolResult<>(result, false);
        } catch (Exception e) {
            log.error("NotebookEdit failed", e);
            return new ToolResult<>(new Output(false, null, null, 0, "Error: " + e.getMessage()), true);
        }
    }

    private ArrayNode buildSourceArray(String source) {
        ArrayNode arr = mapper.createArrayNode();
        String[] lines = source.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            arr.add(lines[i] + (i < lines.length - 1 ? "\n" : ""));
        }
        return arr;
    }

    private Integer resolveTargetIndex(ArrayNode cells, Input input) {
        if (input.cellIndex != null) return input.cellIndex;

        if (input.cellId != null) {
            for (int i = 0; i < cells.size(); i++) {
                JsonNode id = cells.get(i).get("id");
                if (id != null && input.cellId.equals(id.asText())) return i;
            }
            return null;
        }

        return "insert".equals(input.editMode) ? cells.size() : 0;
    }

    @Override public String description(Input input, DescriptionOptions opts) {
        return input.editMode.substring(0, 1).toUpperCase() + input.editMode.substring(1)
                + " cell in " + input.notebookPath;
    }

    @Override public Permission.PermissionResult checkPermissions(Input input, ToolUseContext ctx) {
        return new Permission.PermissionResult.Allow();
    }

    @Override public ValidationResult validateInput(Input input, ToolUseContext ctx) {
        if (!input.notebookPath.endsWith(".ipynb")) {
            return new ValidationResult.Failure("File must be a .ipynb notebook", "400");
        }
        if (!List.of("replace", "insert", "delete").contains(input.editMode)) {
            return new ValidationResult.Failure("edit_mode must be: replace, insert, or delete", "400");
        }
        return ValidationResult.Success.INSTANCE;
    }

    @Override public boolean isDestructive(Input input) { return true; }
    @Override public String getActivityDescription(Input input) { return "Editing notebook " + input.notebookPath; }

    public record Input(String notebookPath, String cellId, Integer cellIndex,
                        String newSource, String cellType, String editMode) {}
    public record Output(boolean success, String editMode, Integer cellIndex, int totalCells, String error) {
        @Override public String toString() {
            return error != null ? error : (success ? editMode + " successful" : "Edit failed");
        }
    }
}
