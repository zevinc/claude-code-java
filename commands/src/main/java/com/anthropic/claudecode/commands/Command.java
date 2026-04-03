package com.anthropic.claudecode.commands;

import java.util.List;

/**
 * Slash command interface - base contract for all slash commands.
 */
public interface Command {
    String name();
    String description();

    default List<String> aliases() { return List.of(); }
    default boolean isHidden() { return false; }

    CommandResult execute(String args, CommandContext context);

    record CommandContext(
        CommandRegistryRef commandRegistry,
        SessionStats sessionStats,
        String currentModel
    ) {
        public CommandContext(CommandRegistryRef commandRegistry) {
            this(commandRegistry, new SessionStats(), "claude-sonnet-4-20250514");
        }
    }

    interface CommandRegistryRef {
        List<Command> getAllCommands();
    }

    record SessionStats(
        long inputTokens,
        long outputTokens,
        long cacheReadTokens,
        long cacheCreateTokens,
        double totalCostUsd,
        int apiCalls
    ) {
        public SessionStats() { this(0, 0, 0, 0, 0.0, 0); }
    }

    record CommandResult(
        String output,
        boolean shouldClearHistory,
        boolean shouldCompact,
        String compactInstruction,
        String switchModel,
        boolean shouldExit
    ) {
        public CommandResult(String output) {
            this(output, false, false, null, null, false);
        }
        public CommandResult(String output, boolean shouldClearHistory) {
            this(output, shouldClearHistory, false, null, null, false);
        }

        public static CommandResult compact(String output, String instruction) {
            return new CommandResult(output, false, true, instruction, null, false);
        }
        public static CommandResult switchModel(String output, String model) {
            return new CommandResult(output, false, false, null, model, false);
        }
        public static CommandResult exit(String output) {
            return new CommandResult(output, false, false, null, null, true);
        }
    }
}
