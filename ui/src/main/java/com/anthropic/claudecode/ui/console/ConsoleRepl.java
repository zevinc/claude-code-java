package com.anthropic.claudecode.ui.console;

import com.anthropic.claudecode.commands.Command;
import com.anthropic.claudecode.commands.Command.CommandContext;
import com.anthropic.claudecode.commands.Command.SessionStats;
import com.anthropic.claudecode.commands.CommandRegistry;
import com.anthropic.claudecode.engine.conversation.ConversationManager;
import com.anthropic.claudecode.services.session.SessionManager;
import com.anthropic.claudecode.tools.ToolRegistry;
import com.anthropic.claudecode.types.ContentBlock;
import com.anthropic.claudecode.types.Message;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Simple console-based REPL that uses stdin/stdout directly.
 */
public class ConsoleRepl {
    private static final Logger log = LoggerFactory.getLogger(ConsoleRepl.class);
    private static final String RESET = "\u001B[0m";
    private static final String BOLD = "\u001B[1m";
    private static final String DIM = "\u001B[2m";
    private static final String CYAN = "\u001B[36m";
    private static final String GREEN = "\u001B[32m";
    private static final String YELLOW = "\u001B[33m";
    private static final String RED = "\u001B[31m";

    private final ConversationManager conversationManager;
    private final CommandRegistry commandRegistry;
    private final SessionManager sessionManager;
    private final ToolRegistry toolRegistry;
    private final String model;
    private final String sessionId;
    private final List<Message> messages = new ArrayList<>();
    private final BufferedReader reader = new BufferedReader(new InputStreamReader(System.in));

    public ConsoleRepl(ConversationManager conversationManager, CommandRegistry commandRegistry,
                       SessionManager sessionManager, ToolRegistry toolRegistry,
                       String model, String sessionId) {
        this.conversationManager = conversationManager;
        this.commandRegistry = commandRegistry;
        this.sessionManager = sessionManager;
        this.toolRegistry = toolRegistry;
        this.model = model;
        this.sessionId = sessionId;
    }

    public void run(String initialPrompt) {
        printWelcome();

        if (initialPrompt != null) {
            System.out.println(DIM + "> " + initialPrompt + RESET);
            handleQuery(initialPrompt);
        }

        while (true) {
            System.out.print(BOLD + CYAN + "> " + RESET);
            System.out.flush();

            String input;
            try { input = reader.readLine(); }
            catch (Exception e) { input = null; }

            if (input == null) { System.out.println("\n" + DIM + "Goodbye!" + RESET); break; }

            String trimmed = input.trim();
            if (trimmed.isEmpty()) continue;
            if (trimmed.equals("/exit") || trimmed.equals("/quit")) {
                System.out.println(DIM + "Goodbye!" + RESET);
                break;
            }
            if (trimmed.startsWith("/")) { handleSlashCommand(trimmed); continue; }
            handleQuery(trimmed);
        }
    }

    public void run() { run(null); }

    private void printWelcome() {
        System.out.println();
        System.out.println(BOLD + CYAN + "\u256d\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u256e" + RESET);
        System.out.println(BOLD + CYAN + "\u2502  Claude Code " + DIM + "(Java)" + RESET + BOLD + CYAN + "                 \u2502" + RESET);
        System.out.println(BOLD + CYAN + "\u2502  " + RESET + DIM + "Model: " + model + RESET + BOLD + CYAN + "  \u2502" + RESET);
        System.out.println(BOLD + CYAN + "\u2570\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u256f" + RESET);
        System.out.println();
        System.out.println(DIM + "Type your message, or /help for commands. Ctrl+D to exit." + RESET);
        System.out.println();
    }

    private void handleSlashCommand(String input) {
        String withoutSlash = input.substring(1);
        int spaceIdx = withoutSlash.indexOf(' ');
        String commandName = spaceIdx >= 0 ? withoutSlash.substring(0, spaceIdx) : withoutSlash;
        String args = spaceIdx >= 0 ? withoutSlash.substring(spaceIdx + 1) : "";

        Command command = commandRegistry.findCommand(commandName);
        if (command == null) {
            System.out.println(RED + "Unknown command: /" + commandName + RESET);
            System.out.println(DIM + "Type /help for available commands." + RESET);
            return;
        }

        try {
            var context = new CommandContext(commandRegistry, new SessionStats(), model);
            var result = command.execute(args, context);
            System.out.println(result.output());
        } catch (Exception e) {
            System.out.println(RED + "Command error: " + e.getMessage() + RESET);
            log.error("Slash command failed: /{}", commandName, e);
        }
    }

    private void handleQuery(String input) {
        var userMsg = new Message.User("user-" + System.currentTimeMillis(),
                Instant.now().toString(), List.of(new ContentBlock.Text(input)));
        messages.add(userMsg);

        if (sessionId != null) {
            try { sessionManager.appendMessage(userMsg); }
            catch (Exception e) { log.warn("Failed to persist user message", e); }
        }

        System.out.print(DIM + "Thinking..." + RESET);
        System.out.flush();

        try {
            var turnResult = conversationManager.sendMessage(input, null, null);

            System.out.print("\r" + " ".repeat(20) + "\r");
            System.out.println();
            System.out.println(BOLD + GREEN + "Assistant:" + RESET);
            System.out.println(turnResult.text());
            System.out.println();

            if (!turnResult.toolResults().isEmpty()) {
                System.out.println(DIM + "[" + turnResult.toolResults().size() + " tool(s) used, " + turnResult.iterations() + " iteration(s)]" + RESET);
            }
            if (turnResult.costUsd() > 0) {
                System.out.println(DIM + "[Cost: $" + String.format("%.4f", turnResult.costUsd()) + "]" + RESET);
            }
            System.out.println();

            var assistantMsg = new Message.Assistant("asst-" + System.currentTimeMillis(),
                    Instant.now().toString(), List.of(new ContentBlock.Text(turnResult.text())), null, null, null);
            messages.add(assistantMsg);

            if (sessionId != null) {
                try { sessionManager.appendMessage(assistantMsg); }
                catch (Exception e) { log.warn("Failed to persist assistant message", e); }
            }
        } catch (Exception e) {
            System.out.print("\r" + " ".repeat(20) + "\r");
            System.out.println(RED + "Error: " + e.getMessage() + RESET);
            log.error("Query failed", e);
        }
    }
}
