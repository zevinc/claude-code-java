package com.anthropic.claudecode.ui.controller;

import com.anthropic.claudecode.commands.Command;
import com.anthropic.claudecode.commands.Command.CommandContext;
import com.anthropic.claudecode.commands.Command.SessionStats;
import com.anthropic.claudecode.commands.CommandRegistry;
import com.anthropic.claudecode.engine.conversation.ConversationManager;
import com.anthropic.claudecode.services.session.SessionManager;
import com.anthropic.claudecode.tools.ToolRegistry;
import com.anthropic.claudecode.types.ContentBlock;
import com.anthropic.claudecode.types.Message;
import com.anthropic.claudecode.ui.components.ReplScreen;
import com.anthropic.claudecode.ui.components.ReplScreen.ReplScreenState;
import com.anthropic.claudecode.ui.components.Screen;
import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.graphics.TextGraphics;
import com.googlecode.lanterna.input.KeyStroke;
import com.googlecode.lanterna.input.KeyType;
import io.reactivex.rxjava3.subjects.BehaviorSubject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * ReplController - orchestrates the REPL interaction loop.
 */
public class ReplController implements Screen {
    private static final Logger log = LoggerFactory.getLogger(ReplController.class);

    private final ConversationManager conversationManager;
    private final CommandRegistry commandRegistry;
    private final SessionManager sessionManager;
    private final ToolRegistry toolRegistry;
    private final String model;
    private final String sessionId;
    private final ReplScreen replScreen = new ReplScreen();
    private final List<String> inputHistory = new ArrayList<>();
    private int historyIndex = -1;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "repl-query");
        t.setDaemon(true);
        return t;
    });

    private final BehaviorSubject<ReplScreenState> state;
    private final List<Message> messages = new ArrayList<>();

    public ReplController(ConversationManager conversationManager, CommandRegistry commandRegistry,
                          SessionManager sessionManager, ToolRegistry toolRegistry,
                          String model, String sessionId) {
        this.conversationManager = conversationManager;
        this.commandRegistry = commandRegistry;
        this.sessionManager = sessionManager;
        this.toolRegistry = toolRegistry;
        this.model = model;
        this.sessionId = sessionId;
        this.state = BehaviorSubject.createDefault(new ReplScreenState(model));
    }

    public io.reactivex.rxjava3.core.Observable<ReplScreenState> observeState() { return state.hide(); }

    @Override
    public void render(TextGraphics graphics, TerminalSize size) {
        replScreen.render(graphics, size, state.getValue());
    }

    @Override
    public void onKeyStroke(KeyStroke keyStroke) {
        switch (keyStroke.getKeyType()) {
            case Enter -> handleSubmit();
            case Backspace -> handleBackspace();
            case ArrowUp -> handleHistoryUp();
            case ArrowDown -> handleHistoryDown();
            case Escape -> handleEscape();
            case Character -> handleCharacter(keyStroke.getCharacter());
            default -> {}
        }
    }

    public void processInitialPrompt(String prompt) {
        executor.submit(() -> submitQuery(prompt));
    }

    private void handleCharacter(char ch) {
        var s = state.getValue();
        if (s.isQueryInProgress()) return;
        state.onNext(new ReplScreenState(s.messages(), s.inputBuffer() + ch,
                s.cursorPosition() + 1, s.model(), s.isQueryInProgress(), s.isStreaming(), s.streamingText(), s.statusText()));
    }

    private void handleBackspace() {
        var s = state.getValue();
        if (s.isQueryInProgress() || s.inputBuffer().isEmpty()) return;
        state.onNext(new ReplScreenState(s.messages(), s.inputBuffer().substring(0, s.inputBuffer().length() - 1),
                Math.max(0, s.cursorPosition() - 1), s.model(), s.isQueryInProgress(), s.isStreaming(), s.streamingText(), s.statusText()));
    }

    private void handleHistoryUp() {
        if (inputHistory.isEmpty()) return;
        historyIndex = Math.min(historyIndex + 1, inputHistory.size() - 1);
        String item = inputHistory.get(inputHistory.size() - 1 - historyIndex);
        var s = state.getValue();
        state.onNext(new ReplScreenState(s.messages(), item, item.length(), s.model(), s.isQueryInProgress(), s.isStreaming(), s.streamingText(), s.statusText()));
    }

    private void handleHistoryDown() {
        var s = state.getValue();
        if (historyIndex <= 0) {
            historyIndex = -1;
            state.onNext(new ReplScreenState(s.messages(), "", 0, s.model(), s.isQueryInProgress(), s.isStreaming(), s.streamingText(), s.statusText()));
            return;
        }
        historyIndex--;
        String item = inputHistory.get(inputHistory.size() - 1 - historyIndex);
        state.onNext(new ReplScreenState(s.messages(), item, item.length(), s.model(), s.isQueryInProgress(), s.isStreaming(), s.streamingText(), s.statusText()));
    }

    private void handleEscape() {
        var s = state.getValue();
        if (s.isQueryInProgress()) {
            state.onNext(new ReplScreenState(s.messages(), s.inputBuffer(), s.cursorPosition(), s.model(), false, false, "", "Query cancelled"));
        }
    }

    private void handleSubmit() {
        var s = state.getValue();
        String input = s.inputBuffer().trim();
        if (input.isEmpty() || s.isQueryInProgress()) return;

        inputHistory.add(input);
        historyIndex = -1;

        state.onNext(new ReplScreenState(s.messages(), "", 0, s.model(), s.isQueryInProgress(), s.isStreaming(), s.streamingText(), s.statusText()));

        if (input.startsWith("/")) { handleSlashCommand(input); return; }
        executor.submit(() -> submitQuery(input));
    }

    private void handleSlashCommand(String input) {
        String withoutSlash = input.substring(1);
        int spaceIdx = withoutSlash.indexOf(' ');
        String commandName = spaceIdx >= 0 ? withoutSlash.substring(0, spaceIdx) : withoutSlash;
        String args = spaceIdx >= 0 ? withoutSlash.substring(spaceIdx + 1) : "";

        Command command = commandRegistry.findCommand(commandName);
        if (command == null) { addSystemMessage("Unknown command: /" + commandName + ". Type /help for available commands."); return; }

        executor.submit(() -> {
            try {
                var context = new CommandContext(commandRegistry, new SessionStats(), model);
                var result = command.execute(args, context);
                addSystemMessage(result.output());
            } catch (Exception e) {
                addSystemMessage("Command error: " + e.getMessage());
            }
        });
    }

    private void submitQuery(String input) {
        var userMsg = new Message.User("user-" + System.currentTimeMillis(),
                Instant.now().toString(), List.of(new ContentBlock.Text(input)));
        messages.add(userMsg);

        var s = state.getValue();
        state.onNext(new ReplScreenState(List.copyOf(messages), "", 0, s.model(), true, true, "", "Thinking..."));

        if (sessionId != null) {
            try { sessionManager.appendMessage(userMsg); } catch (Exception ignored) {}
        }

        try {
            var turnResult = conversationManager.sendMessage(input, null, null);

            var assistantMsg = new Message.Assistant("asst-" + System.currentTimeMillis(),
                    Instant.now().toString(), List.of(new ContentBlock.Text(turnResult.text())), null, null, null);
            messages.add(assistantMsg);

            if (sessionId != null) {
                try { sessionManager.appendMessage(assistantMsg); } catch (Exception ignored) {}
            }

            state.onNext(new ReplScreenState(List.copyOf(messages), "", 0, model, false, false, "", "Ready"));
        } catch (Exception e) {
            log.error("Query failed", e);
            addSystemMessage("Error: " + e.getMessage());
            state.onNext(new ReplScreenState(List.copyOf(messages), "", 0, model, false, false, "", "Error"));
        }
    }

    private void addSystemMessage(String text) {
        messages.add(new Message.System("sys-" + System.currentTimeMillis(),
                Instant.now().toString(), text));
        var s = state.getValue();
        state.onNext(new ReplScreenState(List.copyOf(messages), s.inputBuffer(), s.cursorPosition(),
                s.model(), s.isQueryInProgress(), s.isStreaming(), s.streamingText(), s.statusText()));
    }
}
