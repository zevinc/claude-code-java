package com.anthropic.claudecode.commands.impl;

import com.anthropic.claudecode.commands.Command;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Advanced commands: review, diff, status, permissions, config, exit, theme.
 */
public final class AdvancedCommands {
    private AdvancedCommands() {}

    public static class ReviewCommand implements Command {
        @Override public String name() { return "review"; }
        @Override public String description() { return "Review code changes using AI analysis"; }
        @Override public List<String> aliases() { return List.of("cr"); }

        @Override
        public CommandResult execute(String args, CommandContext context) {
            return new CommandResult("Starting code review... Use 'git diff' to see pending changes, then ask for a review.");
        }
    }

    public static class DiffCommand implements Command {
        @Override public String name() { return "diff"; }
        @Override public String description() { return "Show current git diff"; }

        @Override
        public CommandResult execute(String args, CommandContext context) {
            try {
                var cmd = new ArrayList<>(List.of("git", "diff"));
                if (!args.isBlank()) {
                    for (String part : args.split(" ")) cmd.add(part);
                }
                var process = new ProcessBuilder(cmd).redirectErrorStream(true).start();
                String output;
                try (var reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                    output = reader.lines().collect(Collectors.joining("\n"));
                }
                process.waitFor();
                return new CommandResult(output.isBlank() ? "No changes." : output.substring(0, Math.min(output.length(), 8000)));
            } catch (Exception e) {
                return new CommandResult("Failed: " + e.getMessage());
            }
        }
    }

    public static class StatusCommand implements Command {
        @Override public String name() { return "status"; }
        @Override public String description() { return "Show git status"; }
        @Override public List<String> aliases() { return List.of("st"); }

        @Override
        public CommandResult execute(String args, CommandContext context) {
            try {
                var process = new ProcessBuilder("git", "status", "--short").redirectErrorStream(true).start();
                String output;
                try (var reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                    output = reader.lines().collect(Collectors.joining("\n"));
                }
                process.waitFor();
                return new CommandResult(output.isBlank() ? "Working tree clean." : output);
            } catch (Exception e) {
                return new CommandResult("Failed: " + e.getMessage());
            }
        }
    }

    public static class PermissionsCommand implements Command {
        @Override public String name() { return "permissions"; }
        @Override public String description() { return "View current permission settings"; }
        @Override public List<String> aliases() { return List.of("perms"); }

        @Override
        public CommandResult execute(String args, CommandContext context) {
            var sb = new StringBuilder();
            sb.append("Permission Settings:\n");
            sb.append("  (Use settings.json or CLI flags to configure)\n");
            sb.append("  Modes: default, acceptEdits, bypassPermissions, plan\n");
            return new CommandResult(sb.toString());
        }
    }

    public static class ConfigCommand implements Command {
        @Override public String name() { return "config"; }
        @Override public String description() { return "Show or edit configuration"; }

        @Override
        public CommandResult execute(String args, CommandContext context) {
            String configDir = System.getenv("CLAUDE_CONFIG_DIR");
            if (configDir == null) configDir = System.getProperty("user.home") + "/.claude";
            var sb = new StringBuilder();
            sb.append("Configuration:\n");
            sb.append("  Config dir: ").append(configDir).append('\n');
            sb.append("  Settings: ").append(configDir).append("/settings.json\n");
            sb.append("  User memory: ").append(configDir).append("/CLAUDE.md\n");
            sb.append('\n');
            sb.append("  Project: ").append(System.getProperty("user.dir")).append("/.claude/\n");
            return new CommandResult(sb.toString());
        }
    }

    public static class ExitCommand implements Command {
        @Override public String name() { return "exit"; }
        @Override public String description() { return "Exit the session"; }
        @Override public List<String> aliases() { return List.of("quit", "q"); }

        @Override
        public CommandResult execute(String args, CommandContext context) {
            return CommandResult.exit("Goodbye!");
        }
    }

    public static class ThemeCommand implements Command {
        @Override public String name() { return "theme"; }
        @Override public String description() { return "Switch color theme"; }

        private static final List<String> THEMES = List.of("dark", "light", "dracula", "solarized", "monokai");

        @Override
        public CommandResult execute(String args, CommandContext context) {
            if (args.isBlank()) {
                return new CommandResult("Available themes: " + String.join(", ", THEMES));
            }
            String target = args.trim().toLowerCase();
            if (THEMES.contains(target)) {
                return new CommandResult("Theme switched to: " + target);
            } else {
                return new CommandResult("Unknown theme: " + target + ". Available: " + String.join(", ", THEMES));
            }
        }
    }
}
