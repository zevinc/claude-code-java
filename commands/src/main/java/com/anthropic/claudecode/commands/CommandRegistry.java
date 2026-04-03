package com.anthropic.claudecode.commands;

import com.anthropic.claudecode.commands.impl.AdvancedCommands;
import com.anthropic.claudecode.commands.impl.CoreCommands;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * CommandRegistry - manages available slash commands.
 */
public class CommandRegistry implements Command.CommandRegistryRef {
    private static final Logger log = LoggerFactory.getLogger(CommandRegistry.class);
    private final Map<String, Command> commands = new LinkedHashMap<>();
    private final Map<String, String> aliasMap = new LinkedHashMap<>();

    public CommandRegistry() {
        register(new CoreCommands.HelpCommand());
        register(new CoreCommands.ClearCommand());
        register(new CoreCommands.CostCommand());
        register(new CoreCommands.CompactCommand());
        register(new CoreCommands.InitCommand());
        register(new CoreCommands.DoctorCommand());
        register(new CoreCommands.MemoryCommand());
        register(new CoreCommands.ModelCommand());

        register(new AdvancedCommands.ReviewCommand());
        register(new AdvancedCommands.DiffCommand());
        register(new AdvancedCommands.StatusCommand());
        register(new AdvancedCommands.PermissionsCommand());
        register(new AdvancedCommands.ConfigCommand());
        register(new AdvancedCommands.ExitCommand());
        register(new AdvancedCommands.ThemeCommand());
    }

    public void register(Command command) {
        commands.put(command.name(), command);
        for (String alias : command.aliases()) {
            aliasMap.put(alias, command.name());
        }
        log.debug("Registered command: /{}", command.name());
    }

    public Command findCommand(String name) {
        String cleanName = name.startsWith("/") ? name.substring(1).toLowerCase() : name.toLowerCase();
        Command cmd = commands.get(cleanName);
        if (cmd != null) return cmd;
        String resolved = aliasMap.get(cleanName);
        return resolved != null ? commands.get(resolved) : null;
    }

    public Command.CommandResult executeCommand(String input, Command.CommandContext context) {
        if (!input.startsWith("/")) return null;

        String withoutSlash = input.substring(1);
        int spaceIdx = withoutSlash.indexOf(' ');
        String cmdName = spaceIdx >= 0 ? withoutSlash.substring(0, spaceIdx) : withoutSlash;
        String args = spaceIdx >= 0 ? withoutSlash.substring(spaceIdx + 1) : "";

        Command command = findCommand(cmdName);
        if (command == null) {
            return new Command.CommandResult("Unknown command: /" + cmdName + ". Type /help for available commands.");
        }

        try {
            return command.execute(args, context);
        } catch (Exception e) {
            log.error("Command /{} failed", cmdName, e);
            return new Command.CommandResult("Command failed: " + e.getMessage());
        }
    }

    @Override
    public List<Command> getAllCommands() {
        return commands.values().stream().filter(c -> !c.isHidden()).toList();
    }
}
