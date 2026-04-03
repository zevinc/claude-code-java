package com.anthropic.claudecode.ui.render;

/**
 * ANSI color codes for terminal output.
 */
public record AnsiColors(
    String red,
    String green,
    String yellow,
    String blue,
    String cyan,
    String bold,
    String dim,
    String reset
) {
    public static final AnsiColors ENABLED = new AnsiColors(
            "\u001b[31m", "\u001b[32m", "\u001b[33m", "\u001b[34m",
            "\u001b[36m", "\u001b[1m", "\u001b[2m", "\u001b[0m");

    public static final AnsiColors DISABLED = new AnsiColors("", "", "", "", "", "", "", "");
}
