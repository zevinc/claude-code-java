package com.anthropic.claudecode.commands.impl;

import com.anthropic.claudecode.commands.Command;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Core built-in commands: help, clear, cost, compact, init, doctor, memory, model.
 */
public final class CoreCommands {
    private CoreCommands() {}

    public static class HelpCommand implements Command {
        @Override public String name() { return "help"; }
        @Override public String description() { return "Show available commands and usage information"; }
        @Override public List<String> aliases() { return List.of("?", "h"); }

        @Override
        public CommandResult execute(String args, CommandContext context) {
            var cmds = context.commandRegistry().getAllCommands().stream()
                    .sorted((a, b) -> a.name().compareTo(b.name())).toList();
            var sb = new StringBuilder();
            sb.append("Available commands:\n\n");
            for (var cmd : cmds) {
                String aliasStr = cmd.aliases().isEmpty() ? "" :
                        " (" + cmd.aliases().stream().map(a -> "/" + a).collect(Collectors.joining(", ")) + ")";
                sb.append("  /").append(cmd.name()).append(aliasStr).append(" - ").append(cmd.description()).append('\n');
            }
            sb.append("\nType /help <command> for detailed help on a specific command.\n");
            return new CommandResult(sb.toString());
        }
    }

    public static class ClearCommand implements Command {
        @Override public String name() { return "clear"; }
        @Override public String description() { return "Clear conversation history"; }

        @Override
        public CommandResult execute(String args, CommandContext context) {
            return new CommandResult("Conversation history cleared.", true);
        }
    }

    public static class CostCommand implements Command {
        @Override public String name() { return "cost"; }
        @Override public String description() { return "Show current session cost and token usage"; }
        @Override public List<String> aliases() { return List.of("usage"); }

        @Override
        public CommandResult execute(String args, CommandContext context) {
            var stats = context.sessionStats();
            var sb = new StringBuilder();
            sb.append("Session Cost:\n");
            sb.append("  Input tokens:  ").append(stats.inputTokens()).append('\n');
            sb.append("  Output tokens: ").append(stats.outputTokens()).append('\n');
            sb.append("  Cache read:    ").append(stats.cacheReadTokens()).append('\n');
            sb.append("  Cache create:  ").append(stats.cacheCreateTokens()).append('\n');
            sb.append("  Total cost:    $").append(String.format("%.4f", stats.totalCostUsd())).append('\n');
            sb.append("  API calls:     ").append(stats.apiCalls()).append('\n');
            return new CommandResult(sb.toString());
        }
    }

    public static class CompactCommand implements Command {
        @Override public String name() { return "compact"; }
        @Override public String description() { return "Compact conversation history to reduce context size"; }

        @Override
        public CommandResult execute(String args, CommandContext context) {
            return CommandResult.compact(
                    "Compacting conversation history...",
                    args.isBlank() ? null : args
            );
        }
    }

    public static class InitCommand implements Command {
        @Override public String name() { return "init"; }
        @Override public String description() { return "Initialize CLAUDE.md for this project"; }

        @Override
        public CommandResult execute(String args, CommandContext context) {
            String projectDir = System.getProperty("user.dir");
            var claudeMd = new java.io.File(projectDir + "/CLAUDE.md");

            if (claudeMd.exists()) {
                return new CommandResult("CLAUDE.md already exists in this project. Use /memory to edit it.");
            }

            String template = """
                    # Project Instructions
                    
                    ## Overview
                    Describe your project here.
                    
                    ## Development
                    - Build: `./gradlew build`
                    - Test: `./gradlew test`
                    - Lint: `./gradlew lint`
                    
                    ## Code Style
                    Describe coding conventions here.
                    """;

            try {
                java.nio.file.Files.writeString(claudeMd.toPath(), template);
                return new CommandResult("Created CLAUDE.md in " + projectDir + ". Edit it to customize project instructions.");
            } catch (Exception e) {
                return new CommandResult("Failed to create CLAUDE.md: " + e.getMessage());
            }
        }
    }

    public static class DoctorCommand implements Command {
        @Override public String name() { return "doctor"; }
        @Override public String description() { return "Run diagnostic checks"; }

        @Override
        public CommandResult execute(String args, CommandContext context) {
            var sb = new StringBuilder();
            sb.append("Doctor:\n\n");

            String apiKey = System.getenv("ANTHROPIC_API_KEY");
            sb.append("  API Key: ").append(apiKey != null ? "OK Set" : "X Not set").append('\n');

            boolean gitOk = checkCommand("git", "--version");
            sb.append("  Git: ").append(gitOk ? "OK Available" : "X Not found").append('\n');

            boolean rgOk = checkCommand("rg", "--version");
            sb.append("  Ripgrep: ").append(rgOk ? "OK Available" : "Warning Not found (grep fallback)").append('\n');

            var claudeMd = new java.io.File(System.getProperty("user.dir") + "/CLAUDE.md");
            sb.append("  CLAUDE.md: ").append(claudeMd.exists() ? "OK Found" : "Warning Not found (use /init)").append('\n');

            var settingsFile = new java.io.File(System.getProperty("user.home") + "/.claude/settings.json");
            sb.append("  Settings: ").append(settingsFile.exists() ? "OK Found" : "Warning Not found").append('\n');

            sb.append("\nAll checks complete.\n");
            return new CommandResult(sb.toString());
        }

        private boolean checkCommand(String... cmd) {
            try {
                return new ProcessBuilder(cmd).start().waitFor() == 0;
            } catch (Exception e) {
                return false;
            }
        }
    }

    public static class MemoryCommand implements Command {
        @Override public String name() { return "memory"; }
        @Override public String description() { return "View or edit CLAUDE.md project memory"; }

        @Override
        public CommandResult execute(String args, CommandContext context) {
            String projectDir = System.getProperty("user.dir");
            var claudeMd = new java.io.File(projectDir + "/CLAUDE.md");

            if (!claudeMd.exists()) {
                return new CommandResult("No CLAUDE.md found. Use /init to create one.");
            }

            try {
                String content = java.nio.file.Files.readString(claudeMd.toPath());
                return new CommandResult("CLAUDE.md contents (" + content.length() + " chars):\n\n" + content);
            } catch (Exception e) {
                return new CommandResult("Failed to read CLAUDE.md: " + e.getMessage());
            }
        }
    }

    public static class ModelCommand implements Command {
        @Override public String name() { return "model"; }
        @Override public String description() { return "View or switch the current model"; }

        private static final List<String> AVAILABLE_MODELS = List.of(
                "claude-sonnet-4-20250514",
                "claude-opus-4-20250514",
                "claude-haiku-3-5-20241022"
        );

        @Override
        public CommandResult execute(String args, CommandContext context) {
            if (args.isBlank()) {
                return new CommandResult("Current model: " + context.currentModel());
            }

            String target = args.trim();
            String matched = AVAILABLE_MODELS.stream()
                    .filter(m -> m.toLowerCase().contains(target.toLowerCase()))
                    .findFirst().orElse(null);

            if (matched != null) {
                return CommandResult.switchModel("Switching to model: " + matched, matched);
            } else {
                return new CommandResult("Unknown model: " + target + "\nAvailable: " + String.join(", ", AVAILABLE_MODELS));
            }
        }
    }
}
