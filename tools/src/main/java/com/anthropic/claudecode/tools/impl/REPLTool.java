package com.anthropic.claudecode.tools.impl;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.types.Message;
import com.anthropic.claudecode.types.Permission;
import com.anthropic.claudecode.types.Tools.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * REPLTool - execute code in a REPL environment (Python or Node.js).
 */
public final class REPLTool implements Tool<REPLTool.Input, REPLTool.Output> {
    private static final Logger log = LoggerFactory.getLogger(REPLTool.class);
    private static final long TIMEOUT_MS = 60_000L;
    private static final int MAX_OUTPUT = 20_000;

    @Override public String name() { return "REPLTool"; }
    @Override public ToolInputJSONSchema inputJSONSchema() {
        return new ToolInputJSONSchema("Execute code in a REPL (Python or Node.js). Returns stdout, stderr, and exit code.", null);
    }

    @Override public Input parseInput(ObjectNode raw) {
        return new Input(req(raw, "code"), raw.has("language") ? raw.get("language").asText() : "python");
    }

    @Override
    public ToolResult<Output> call(Input input, ToolUseContext ctx, CanUseToolFn canUse,
                                   Message.Assistant parent, Consumer<ToolProgressData> onProgress) {
        log.info("REPL execute: {}, {}", input.language, input.code.substring(0, Math.min(60, input.code.length())));
        List<String> interpreter = switch (input.language.toLowerCase()) {
            case "python", "py" -> List.of("python3", "-c");
            case "node", "javascript", "js" -> List.of("node", "-e");
            default -> null;
        };
        if (interpreter == null) return ToolResult.error(new Output(null, null, null, "Unsupported language: " + input.language));

        try {
            var cmd = new java.util.ArrayList<>(interpreter);
            cmd.add(input.code);
            Process p = new ProcessBuilder(cmd).redirectErrorStream(false).start();
            String stdout = new String(p.getInputStream().readAllBytes());
            String stderr = new String(p.getErrorStream().readAllBytes());
            if (!p.waitFor(TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                p.destroyForcibly();
                return ToolResult.error(new Output(null, null, null, "Execution timed out"));
            }
            var out = new Output(stdout.substring(0, Math.min(MAX_OUTPUT, stdout.length())),
                    stderr.substring(0, Math.min(MAX_OUTPUT, stderr.length())), p.exitValue(), null);
            return new ToolResult<>(out, p.exitValue() != 0);
        } catch (Exception e) {
            log.error("REPL failed", e);
            return ToolResult.error(new Output(null, null, null, e.getMessage()));
        }
    }

    @Override public String description(Input input, DescriptionOptions opts) { return "Run " + input.language + ": " + input.code.substring(0, Math.min(40, input.code.length())); }
    @Override public Permission.PermissionResult checkPermissions(Input input, ToolUseContext ctx) {
        return new Permission.PermissionResult.Ask("Execute " + input.language + " code?", null, null);
    }
    private static String req(ObjectNode n, String f) { if (!n.has(f)) throw new IllegalArgumentException("Missing: " + f); return n.get(f).asText(); }

    public record Input(String code, String language) {}
    public record Output(String stdout, String stderr, Integer exitCode, String error) {}
}
