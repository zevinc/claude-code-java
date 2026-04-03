package com.anthropic.claudecode.tools.impl;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.types.Message;
import com.anthropic.claudecode.types.Permission;
import com.anthropic.claudecode.types.Tools.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * FileReadTool - reads files from the filesystem with encoding detection.
 */
public final class FileReadTool implements Tool<FileReadTool.Input, FileReadTool.Output> {
    private static final Logger log = LoggerFactory.getLogger(FileReadTool.class);
    private static final long MAX_FILE_SIZE_BYTES = 256L * 1024;
    private static final int MAX_LINE_LENGTH = 2000;
    private static final Set<String> IMAGE_EXTENSIONS = Set.of("png", "jpg", "jpeg", "gif", "webp", "svg");
    private static final Set<String> BINARY_EXTENSIONS = Set.of(
            "exe", "dll", "so", "dylib", "bin", "obj", "o", "a", "lib",
            "zip", "tar", "gz", "bz2", "xz", "7z", "rar",
            "class", "jar", "war", "ear", "pyc", "pyd", "whl",
            "mp3", "mp4", "avi", "mov", "mkv", "flac", "wav",
            "ttf", "otf", "woff", "woff2", "eot",
            "ico", "bmp", "tiff", "psd", "sqlite", "db", "mdb");
    private static final List<String> BLOCKED_PATHS = List.of(
            "/dev/zero", "/dev/random", "/dev/urandom", "/dev/stdin", "/dev/stdout", "/dev/stderr", "/dev/tty", "/dev/console");

    @Override public String name() { return "Read"; }
    @Override public List<String> aliases() { return List.of("read", "cat", "FileRead"); }
    @Override public ToolInputJSONSchema inputJSONSchema() {
        return new ToolInputJSONSchema("Read a file from the filesystem. The file_path must be an absolute path.", null);
    }

    @Override public Input parseInput(ObjectNode raw) {
        String fp = raw.has("file_path") ? raw.get("file_path").asText() : null;
        if (fp == null) throw new IllegalArgumentException("Missing required field: file_path");
        Integer offset = raw.has("offset") ? raw.get("offset").asInt() : null;
        Integer limit = raw.has("limit") ? raw.get("limit").asInt() : null;
        return new Input(fp, offset, limit);
    }

    @Override
    public ToolResult<Output> call(Input input, ToolUseContext ctx, CanUseToolFn canUse,
                                   Message.Assistant parent, Consumer<ToolProgressData> onProgress) {
        log.info("Reading file: {}", input.filePath);
        if (!input.filePath.startsWith("/"))
            return new ToolResult<>(new Output.Error("File path must be absolute: " + input.filePath), true);

        File file = new File(input.filePath);
        if (!file.exists())
            return new ToolResult<>(new Output.Error(buildNotFoundMessage(input.filePath)), true);
        if (file.isDirectory())
            return new ToolResult<>(new Output.Error("Path is a directory: " + input.filePath + ". Use ls via Bash tool."), true);
        if (BLOCKED_PATHS.stream().anyMatch(input.filePath::startsWith))
            return new ToolResult<>(new Output.Error("Cannot read blocked device file: " + input.filePath), true);
        if (file.length() > MAX_FILE_SIZE_BYTES)
            return new ToolResult<>(new Output.Error("File too large: " + file.length() / 1024 + "KB exceeds limit"), true);

        try {
            String ext = getExtension(file.getName()).toLowerCase();
            if (IMAGE_EXTENSIONS.contains(ext)) return readImage(file);
            if (BINARY_EXTENSIONS.contains(ext))
                return new ToolResult<>(new Output.Error("Cannot read binary file: " + input.filePath), true);
            return readTextFile(file, input.offset, input.limit);
        } catch (Exception e) {
            log.error("Failed to read file: {}", input.filePath, e);
            return new ToolResult<>(new Output.Error("Error reading file: " + e.getMessage()), true);
        }
    }

    private ToolResult<Output> readTextFile(File file, Integer offset, Integer limit) throws Exception {
        List<String> lines = java.nio.file.Files.readAllLines(file.toPath(), detectCharset(file));
        int total = lines.size();
        int start = Math.max(0, Math.min((offset != null ? offset - 1 : 0), total));
        int end = limit != null ? Math.min(start + limit, total) : total;
        List<String> selected = lines.subList(start, end);

        var sb = new StringBuilder();
        for (int i = 0; i < selected.size(); i++) {
            int lineNum = start + i + 1;
            String line = selected.get(i);
            if (line.length() > MAX_LINE_LENGTH) line = line.substring(0, MAX_LINE_LENGTH) + "...(truncated)";
            if (i > 0) sb.append("\n");
            sb.append(String.format("%6d\t%s", lineNum, line));
        }
        return new ToolResult<>(new Output.TextFile(file.getAbsolutePath(), sb.toString(), selected.size(), start + 1, total), false);
    }

    private ToolResult<Output> readImage(File file) throws Exception {
        byte[] bytes = java.nio.file.Files.readAllBytes(file.toPath());
        String base64 = Base64.getEncoder().encodeToString(bytes);
        String mediaType = switch (getExtension(file.getName()).toLowerCase()) {
            case "png" -> "image/png";
            case "jpg", "jpeg" -> "image/jpeg";
            case "gif" -> "image/gif";
            case "webp" -> "image/webp";
            case "svg" -> "image/svg+xml";
            default -> "application/octet-stream";
        };
        return new ToolResult<>(new Output.ImageFile(file.getAbsolutePath(), base64, mediaType, bytes.length), false);
    }

    private Charset detectCharset(File file) throws Exception {
        byte[] head = new byte[4];
        try (var is = new java.io.FileInputStream(file)) { is.read(head); }
        if (head.length >= 2 && (head[0] & 0xFF) == 0xFF && (head[1] & 0xFF) == 0xFE) return StandardCharsets.UTF_16LE;
        if (head.length >= 2 && (head[0] & 0xFF) == 0xFE && (head[1] & 0xFF) == 0xFF) return StandardCharsets.UTF_16BE;
        return StandardCharsets.UTF_8;
    }

    private String buildNotFoundMessage(String filePath) {
        var sb = new StringBuilder("File not found: " + filePath + "\n");
        File parent = new File(filePath).getParentFile();
        if (parent != null && parent.exists()) {
            String prefix = new File(filePath).getName().substring(0, Math.min(3, new File(filePath).getName().length()));
            File[] similar = parent.listFiles(f -> f.getName().startsWith(prefix));
            if (similar != null && similar.length > 0) {
                sb.append("Similar files in ").append(parent.getAbsolutePath()).append(":\n");
                for (int i = 0; i < Math.min(5, similar.length); i++) sb.append("  - ").append(similar[i].getName()).append("\n");
            }
        }
        return sb.toString();
    }

    private static String getExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot >= 0 ? name.substring(dot + 1) : "";
    }

    @Override public String description(Input input, DescriptionOptions opts) {
        return "Read " + new File(input.filePath).getName();
    }
    @Override public Permission.PermissionResult checkPermissions(Input input, ToolUseContext ctx) {
        return new Permission.PermissionResult.Allow();
    }
    @Override public boolean isConcurrencySafe(Input input) { return true; }
    @Override public boolean isReadOnly(Input input) { return true; }
    @Override public boolean isSearchOrReadCommand(Input input) { return true; }
    @Override public String getActivityDescription(Input input) { return "Reading " + new File(input.filePath).getName(); }

    public record Input(String filePath, Integer offset, Integer limit) {}
    public sealed interface Output {
        record TextFile(String filePath, String content, int numLines, int startLine, int totalLines) implements Output {
            @Override public String toString() { return content; }
        }
        record ImageFile(String filePath, String base64, String mediaType, long originalSize) implements Output {
            @Override public String toString() { return "[Image: " + filePath + " (" + originalSize + " bytes)]"; }
        }
        record Error(String message) implements Output {
            @Override public String toString() { return message; }
        }
    }
}
