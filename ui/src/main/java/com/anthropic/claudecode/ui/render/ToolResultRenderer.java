package com.anthropic.claudecode.ui.render;

import com.anthropic.claudecode.engine.execution.ToolExecutor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/**
 * ToolResultRenderer - formats tool execution results for terminal display.
 */
public class ToolResultRenderer {
    private static final Logger log = LoggerFactory.getLogger(ToolResultRenderer.class);
    public static final int MAX_LINES = 50;
    public static final int MAX_CHARS = 5000;

    private final int maxOutputLines;
    private final int maxOutputChars;
    private final AnsiColors ansi;

    public ToolResultRenderer() { this(MAX_LINES, MAX_CHARS, true); }
    public ToolResultRenderer(int maxOutputLines, int maxOutputChars, boolean colorEnabled) {
        this.maxOutputLines = maxOutputLines;
        this.maxOutputChars = maxOutputChars;
        this.ansi = colorEnabled ? AnsiColors.ENABLED : AnsiColors.DISABLED;
    }

    public String render(ToolExecutor.ToolExecutionResult result) {
        var sb = new StringBuilder();
        String duration = result.durationMs() > 0 ? " (" + formatDuration(result.durationMs()) + ")" : "";

        if (result.isError()) {
            sb.append(ansi.red()).append(ansi.bold()).append(result.toolName()).append(ansi.reset())
                    .append(' ').append(ansi.dim()).append("failed").append(duration).append(ansi.reset()).append('\n');
            if (result.error() != null) {
                sb.append(ansi.red()).append("  ").append(truncate(result.error())).append(ansi.reset()).append('\n');
            }
        } else {
            sb.append(ansi.green()).append(ansi.bold()).append(result.toolName()).append(ansi.reset())
                    .append(ansi.dim()).append(duration).append(ansi.reset()).append('\n');
            if (result.output() != null) {
                sb.append(renderOutput(result.toolName(), result.output()));
            }
        }
        return sb.toString();
    }

    public String renderCollapsed(ToolExecutor.ToolExecutionResult result) {
        String icon = result.isError() ? ansi.red() + "x" + ansi.reset() : ansi.green() + "+" + ansi.reset();
        String duration = result.durationMs() > 0 ? " " + ansi.dim() + formatDuration(result.durationMs()) + ansi.reset() : "";
        return icon + " " + result.toolName() + duration;
    }

    private String renderOutput(String toolName, String output) {
        String lowerName = toolName.toLowerCase();
        if (lowerName.contains("bash")) return renderBashOutput(output);
        if (lowerName.contains("fileread")) return renderFileOutput(output);
        if (lowerName.contains("fileedit")) return renderDiffOutput(output);
        if (lowerName.contains("grep")) return renderGrepOutput(output);
        if (lowerName.contains("glob")) return renderFileListOutput(output);
        return renderGenericOutput(output);
    }

    private String renderBashOutput(String output) {
        var lines = truncateLines(Arrays.asList(output.split("\n", -1)));
        return lines.stream().map(l -> "  " + ansi.dim() + "|" + ansi.reset() + " " + l).collect(Collectors.joining("\n")) + "\n";
    }

    private String renderFileOutput(String output) {
        var lines = truncateLines(Arrays.asList(output.split("\n", -1)));
        return lines.stream().map(l -> l.matches("^\\s*\\d+[\\t|].*") ? "  " + ansi.dim() + l + ansi.reset() : "  " + l)
                .collect(Collectors.joining("\n")) + "\n";
    }

    private String renderDiffOutput(String output) {
        var lines = Arrays.asList(output.split("\n", -1));
        return lines.stream().limit(maxOutputLines).map(l -> {
            if (l.startsWith("+")) return "  " + ansi.green() + l + ansi.reset();
            if (l.startsWith("-")) return "  " + ansi.red() + l + ansi.reset();
            if (l.startsWith("@")) return "  " + ansi.cyan() + l + ansi.reset();
            return "  " + l;
        }).collect(Collectors.joining("\n")) + "\n";
    }

    private String renderGrepOutput(String output) {
        var lines = truncateLines(Arrays.asList(output.split("\n", -1)));
        return lines.stream().map(l -> {
            int colonIdx = l.indexOf(':');
            if (colonIdx > 0 && colonIdx < 200) {
                return "  " + ansi.cyan() + l.substring(0, colonIdx) + ansi.reset() + l.substring(colonIdx);
            }
            return "  " + l;
        }).collect(Collectors.joining("\n")) + "\n";
    }

    private String renderFileListOutput(String output) {
        var lines = truncateLines(Arrays.asList(output.split("\n", -1)));
        return lines.stream().map(l -> "  " + ansi.dim() + l + ansi.reset()).collect(Collectors.joining("\n")) + "\n";
    }

    private String renderGenericOutput(String output) {
        String truncated = truncate(output);
        return Arrays.stream(truncated.split("\n", -1)).map(l -> "  " + l).collect(Collectors.joining("\n")) + "\n";
    }

    private List<String> truncateLines(List<String> lines) {
        if (lines.size() > maxOutputLines) {
            var result = new java.util.ArrayList<>(lines.subList(0, maxOutputLines));
            result.add(ansi.dim() + "... (" + (lines.size() - maxOutputLines) + " more lines)" + ansi.reset());
            return result;
        }
        return lines;
    }

    private String truncate(String text) {
        return text.length() > maxOutputChars ? text.substring(0, maxOutputChars) + "...(truncated)" : text;
    }

    private String formatDuration(long ms) {
        if (ms < 1000) return ms + "ms";
        if (ms < 60_000) return String.format("%.1fs", ms / 1000.0);
        return String.format("%.1fm", ms / 60_000.0);
    }
}
