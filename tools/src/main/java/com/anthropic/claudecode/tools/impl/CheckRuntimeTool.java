package com.anthropic.claudecode.tools.impl;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.types.Message;
import com.anthropic.claudecode.types.Permission;
import com.anthropic.claudecode.types.Tools.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * CheckRuntimeTool - detects installed runtime environments.
 */
public final class CheckRuntimeTool implements Tool<CheckRuntimeTool.Input, CheckRuntimeTool.Output> {
    private static final Logger log = LoggerFactory.getLogger(CheckRuntimeTool.class);
    private static final Map<String, List<String>> RUNTIME_COMMANDS = Map.of(
            "node", List.of("node"), "python", List.of("python3", "python"),
            "ruby", List.of("ruby"), "java", List.of("java"), "go", List.of("go"), "rust", List.of("rustc"));

    @Override public String name() { return "CheckRuntimeTool"; }
    @Override public List<String> aliases() { return List.of("CheckRuntime", "check_runtime"); }
    @Override public ToolInputJSONSchema inputJSONSchema() {
        return new ToolInputJSONSchema("Detect whether a runtime (node, python, ruby, java, go, rust) is installed.", null);
    }

    @Override public Input parseInput(ObjectNode raw) { return new Input(req(raw, "runtime")); }

    @Override
    public ToolResult<Output> call(Input input, ToolUseContext ctx, CanUseToolFn canUse,
                                   Message.Assistant parent, Consumer<ToolProgressData> onProgress) {
        String rt = input.runtime.toLowerCase();
        log.info("Checking runtime: {}", rt);
        List<String> commands = RUNTIME_COMMANDS.get(rt);
        if (commands == null) return ToolResult.error(new Output(rt, false, null, null, null, List.of(), "Unknown runtime: " + rt));

        for (String cmd : commands) {
            try {
                Process p = new ProcessBuilder(cmd, "--version").redirectErrorStream(true).start();
                String out = new String(p.getInputStream().readAllBytes()).trim();
                if (p.waitFor(5, TimeUnit.SECONDS) && p.exitValue() == 0) {
                    String ver = extractVersion(out);
                    return ToolResult.success(new Output(rt, true, cmd, ver, out.substring(0, Math.min(200, out.length())), List.of(), null));
                }
            } catch (Exception ignored) {}
        }
        return ToolResult.success(new Output(rt, false, null, null, null, getSuggestions(rt), null));
    }

    private String extractVersion(String output) {
        var m = java.util.regex.Pattern.compile("(\\d+\\.\\d+(?:\\.\\d+)?)").matcher(output);
        return m.find() ? m.group(1) : output.substring(0, Math.min(50, output.length()));
    }

    private List<String> getSuggestions(String rt) {
        return switch (rt) {
            case "node" -> List.of("brew install node", "nvm install --lts");
            case "python" -> List.of("brew install python3", "pyenv install 3.12");
            case "ruby" -> List.of("brew install ruby", "rbenv install 3.3");
            case "java" -> List.of("brew install openjdk", "sdk install java");
            case "go" -> List.of("brew install go");
            case "rust" -> List.of("curl --proto '=https' --tlsv1.2 -sSf https://sh.rustup.rs | sh");
            default -> List.of();
        };
    }

    @Override public String description(Input input, DescriptionOptions opts) { return "Check " + input.runtime; }
    @Override public Permission.PermissionResult checkPermissions(Input input, ToolUseContext ctx) { return new Permission.PermissionResult.Allow(); }
    @Override public boolean isReadOnly(Input input) { return true; }
    private static String req(ObjectNode n, String f) { if (!n.has(f)) throw new IllegalArgumentException("Missing: " + f); return n.get(f).asText(); }

    public record Input(String runtime) {}
    public record Output(String runtime, boolean found, String executable, String version,
                         String rawOutput, List<String> suggestions, String error) {}
}
