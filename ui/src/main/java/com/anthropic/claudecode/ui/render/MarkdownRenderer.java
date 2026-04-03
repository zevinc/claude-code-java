package com.anthropic.claudecode.ui.render;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.regex.Pattern;

/**
 * MarkdownRenderer - renders markdown content for terminal display with ANSI colors.
 */
public class MarkdownRenderer {
    private static final Logger log = LoggerFactory.getLogger(MarkdownRenderer.class);

    private final boolean colorEnabled;
    private final int terminalWidth;
    private final String esc;
    private final String reset;

    public MarkdownRenderer() { this(true, 80); }
    public MarkdownRenderer(boolean colorEnabled, int terminalWidth) {
        this.colorEnabled = colorEnabled;
        this.terminalWidth = terminalWidth;
        this.esc = colorEnabled ? "\u001b[" : "";
        this.reset = colorEnabled ? "\u001b[0m" : "";
    }

    public String render(String markdown) {
        var lines = markdown.split("\n", -1);
        var result = new StringBuilder();
        boolean inCodeBlock = false;
        String codeBlockLang = "";

        for (String line : lines) {
            String trimmedStart = line.stripLeading();
            if (trimmedStart.startsWith("```")) {
                if (!inCodeBlock) {
                    codeBlockLang = trimmedStart.substring(3).trim();
                    inCodeBlock = true;
                    result.append(esc).append("2m").append(esc).append("36m--- ")
                            .append(codeBlockLang.isEmpty() ? "code" : codeBlockLang)
                            .append(" ---").append(reset).append('\n');
                } else {
                    inCodeBlock = false;
                    result.append(esc).append("2m").append(esc).append("36m---").append(reset).append('\n');
                }
                continue;
            }

            if (inCodeBlock) {
                result.append(esc).append("36m  ").append(line).append(reset).append('\n');
                continue;
            }

            result.append(renderLine(line)).append('\n');
        }

        return result.toString();
    }

    private String renderLine(String line) {
        String trimmed = line.stripLeading();

        if (trimmed.startsWith("# ")) return esc + "1m" + esc + "4m" + trimmed.substring(2) + reset;
        if (trimmed.startsWith("## ")) return esc + "1m" + trimmed.substring(3) + reset;
        if (trimmed.startsWith("### ")) return esc + "1m" + esc + "2m" + trimmed.substring(4) + reset;

        if (trimmed.matches("^-{3,}$") || trimmed.matches("^\\*{3,}$")) {
            return esc + "2m" + "\u2500".repeat((int)(terminalWidth * 0.6)) + reset;
        }

        if (trimmed.startsWith("> ")) {
            return esc + "2m\u2502" + reset + " " + renderInline(trimmed.substring(2));
        }

        if (trimmed.matches("^[-*+]\\s.*")) {
            int indent = line.length() - trimmed.length();
            return " ".repeat(indent) + "  \u2022 " + renderInline(trimmed.substring(2));
        }

        var olMatch = Pattern.compile("^(\\d+)\\.\\s(.*)").matcher(trimmed);
        if (olMatch.matches()) {
            int indent = line.length() - trimmed.length();
            return " ".repeat(indent) + "  " + olMatch.group(1) + ". " + renderInline(olMatch.group(2));
        }

        return renderInline(line);
    }

    public String renderInline(String text) {
        if (!colorEnabled) return text;
        String result = text;

        // Inline code
        result = result.replaceAll("`([^`]+)`", esc + "36m$1" + reset);
        // Bold
        result = result.replaceAll("\\*\\*([^*]+)\\*\\*", esc + "1m$1" + reset);
        // Italic
        result = result.replaceAll("(?<!\\*)\\*([^*]+)\\*(?!\\*)", esc + "3m$1" + reset);
        // Links [text](url)
        result = result.replaceAll("\\[([^]]+)]\\(([^)]+)\\)", esc + "4m" + esc + "34m$1" + reset + " " + esc + "2m($2)" + reset);
        // Strikethrough
        result = result.replaceAll("~~([^~]+)~~", esc + "9m$1" + reset);

        return result;
    }
}
