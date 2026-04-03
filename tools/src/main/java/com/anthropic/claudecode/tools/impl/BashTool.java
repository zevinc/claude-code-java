package com.anthropic.claudecode.tools.impl;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.types.Message;
import com.anthropic.claudecode.types.Permission;
import com.anthropic.claudecode.types.Tools.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * BashTool - executes shell commands in a persistent working directory.
 */
public final class BashTool implements Tool<BashTool.Input, BashTool.Output> {
    private static final Logger log = LoggerFactory.getLogger(BashTool.class);
    private static final int DEFAULT_TIMEOUT_MS = 120_000;
    private static final int MAX_TIMEOUT_MS = 600_000;
    private static final int PROGRESS_LINE_INTERVAL = 100;
    private static final Pattern CD_REGEX = Pattern.compile("^cd\\s+(.+)");
    private static final List<Pattern> DANGEROUS_PATTERNS = List.of(
            Pattern.compile("rm\\s+-rf\\s+/(?!\\S)"),
            Pattern.compile(":>\\s*/"),
            Pattern.compile("mkfs\\."),
            Pattern.compile("dd\\s+.*of=/dev/"),
            Pattern.compile(">\\s*/dev/sd[a-z]")
    );

    private String cwd = System.getProperty("user.dir");

    @Override public String name() { return "Bash"; }
    @Override public List<String> aliases() { return List.of("bash", "shell", "terminal"); }

    @Override
    public ToolInputJSONSchema inputJSONSchema() {
        return new ToolInputJSONSchema("Execute a bash command in the terminal. Working directory persists between calls.", null);
    }

    @Override
    public Input parseInput(ObjectNode raw) {
        String command = raw.has("command") ? raw.get("command").asText() : null;
        if (command == null) throw new IllegalArgumentException("Missing required field: command");
        Integer timeout = raw.has("timeout") ? raw.get("timeout").asInt() : null;
        String desc = raw.has("description") ? raw.get("description").asText() : null;
        boolean bg = raw.has("run_in_background") && raw.get("run_in_background").asBoolean();
        return new Input(command, timeout, desc, bg);
    }

    @Override
    public ToolResult<Output> call(Input input, ToolUseContext context, CanUseToolFn canUseTool,
                                   Message.Assistant parentMessage, Consumer<ToolProgressData> onProgress) {
        log.info("Executing bash command: {}", input.command.substring(0, Math.min(100, input.command.length())));
        long timeout = Math.min(input.timeout != null ? input.timeout : DEFAULT_TIMEOUT_MS, MAX_TIMEOUT_MS);

        try {
            Matcher cdMatch = CD_REGEX.matcher(input.command.trim());
            Process process = new ProcessBuilder("/bin/bash", "-c", input.command)
                    .directory(new File(cwd))
                    .redirectErrorStream(true)
                    .start();

            StringBuilder output = new StringBuilder();
            Thread reader = Thread.ofVirtual().start(() -> {
                try (var br = new java.io.BufferedReader(new java.io.InputStreamReader(process.getInputStream()))) {
                    String line;
                    int lineCount = 0;
                    while ((line = br.readLine()) != null) {
                        output.append(line).append("\n");
                        lineCount++;
                        if (lineCount % PROGRESS_LINE_INTERVAL == 0 && onProgress != null) {
                            onProgress.accept(new ToolProgressData.BashProgress(
                                    "Lines read: " + lineCount, null, null, false, "running"));
                        }
                    }
                } catch (IOException ignored) {}
            });

            boolean completed = process.waitFor(timeout, java.util.concurrent.TimeUnit.MILLISECONDS);
            boolean interrupted = !completed;
            if (interrupted) {
                process.destroyForcibly();
                reader.interrupt();
            }
            reader.join(2000);

            int exitCode = interrupted ? -1 : process.exitValue();

            if (cdMatch.matches() && !interrupted && exitCode == 0) {
                updateCwd(input.command);
            }

            String stdout = output.length() > maxResultSizeChars()
                    ? output.substring(0, maxResultSizeChars()) + "\n... [output truncated at " + maxResultSizeChars() + " chars]"
                    : output.toString();

            String returnCodeInterpretation = interpretReturnCode(input.command, exitCode);
            var result = new Output(stdout.stripTrailing(), "", exitCode, interrupted, returnCodeInterpretation);
            return new ToolResult<>(result, exitCode != 0 && returnCodeInterpretation == null);
        } catch (Exception e) {
            log.error("Bash command execution failed", e);
            return new ToolResult<>(new Output("", "Error: " + e.getMessage(), -1, false, null), true);
        }
    }

    @Override
    public String description(Input input, DescriptionOptions options) {
        return input.description != null ? input.description : "Execute: " + input.command.substring(0, Math.min(60, input.command.length()));
    }

    @Override
    public Permission.PermissionResult checkPermissions(Input input, ToolUseContext context) {
        String cmd = input.command.trim();
        for (Pattern p : DANGEROUS_PATTERNS) {
            if (p.matcher(cmd).find()) {
                return new Permission.PermissionResult.Ask("Command may be dangerous: " + cmd.substring(0, Math.min(80, cmd.length())), null, null);
            }
        }
        return new Permission.PermissionResult.Allow();
    }

    @Override public boolean isDestructive(Input input) { return true; }
    @Override public String getActivityDescription(Input input) {
        return input.description != null ? input.description : "Running: " + input.command.substring(0, Math.min(40, input.command.length()));
    }

    private void updateCwd(String command) {
        Matcher m = CD_REGEX.matcher(command.trim());
        if (!m.matches()) return;
        String target = m.group(1).trim();
        String newDir;
        if (target.startsWith("/")) newDir = target;
        else if (target.startsWith("~")) newDir = target.replaceFirst("~", System.getProperty("user.home"));
        else newDir = new File(cwd, target).getAbsolutePath();
        try { newDir = new File(newDir).getCanonicalPath(); } catch (IOException ignored) {}
        if (new File(newDir).isDirectory()) {
            cwd = newDir;
            log.debug("Working directory changed to: {}", cwd);
        }
    }

    private String interpretReturnCode(String command, int exitCode) {
        if (exitCode == 0) return null;
        String base = command.trim().split("\\s+")[0];
        return switch (base) {
            case "grep", "rg", "egrep", "fgrep" -> exitCode == 1 ? "No matches found" : null;
            case "diff" -> exitCode == 1 ? "Files differ" : null;
            case "test", "[" -> exitCode == 1 ? "Condition is false" : null;
            case "find" -> exitCode == 1 ? "Some directories were inaccessible" : null;
            default -> null;
        };
    }

    public record Input(String command, Integer timeout, String description, boolean runInBackground) {}
    public record Output(String stdout, String stderr, int exitCode, boolean interrupted, String returnCodeInterpretation) {
        @Override public String toString() {
            var sb = new StringBuilder();
            if (!stdout.isBlank()) sb.append(stdout);
            if (!stderr.isBlank()) { if (!sb.isEmpty()) sb.append("\n"); sb.append("STDERR: ").append(stderr); }
            if (interrupted) sb.append("\n[Command interrupted by timeout]");
            if (returnCodeInterpretation != null) sb.append("\n[Exit code ").append(exitCode).append(": ").append(returnCodeInterpretation).append("]");
            return sb.toString();
        }
    }
}
