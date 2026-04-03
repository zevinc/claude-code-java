package com.anthropic.claudecode.ui.input;

import com.anthropic.claudecode.commands.CommandRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * InputProcessor - handles advanced input features: multi-line, tab completion, history.
 */
public class InputProcessor {
    private static final Logger log = LoggerFactory.getLogger(InputProcessor.class);

    private final CommandRegistry commandRegistry;
    private final List<String> history = new ArrayList<>();
    private int historyIndex = -1;
    private final StringBuilder multiLineBuffer = new StringBuilder();
    private boolean isMultiLineMode = false;

    public InputProcessor() { this(null); }
    public InputProcessor(CommandRegistry commandRegistry) { this.commandRegistry = commandRegistry; }

    public boolean isMultiLineMode() { return isMultiLineMode; }

    public InputAction processChar(char ch, String currentInput) {
        return new InputAction.Append(ch);
    }

    public InputAction processEnter(String currentInput) {
        if (currentInput.endsWith("\\")) {
            multiLineBuffer.append(currentInput, 0, currentInput.length() - 1).append("\n");
            isMultiLineMode = true;
            return InputAction.CONTINUE_LINE;
        }
        if (isMultiLineMode) {
            multiLineBuffer.append(currentInput);
            String fullInput = multiLineBuffer.toString();
            multiLineBuffer.setLength(0);
            isMultiLineMode = false;
            addToHistory(fullInput);
            return new InputAction.Submit(fullInput);
        }
        if (!currentInput.isBlank()) addToHistory(currentInput);
        return new InputAction.Submit(currentInput);
    }

    public String tabComplete(String currentInput) {
        if (!currentInput.startsWith("/")) return null;
        if (commandRegistry == null) return null;
        String prefix = currentInput.substring(1).toLowerCase();
        var commands = commandRegistry.getAllCommands();
        var matches = commands.stream()
                .filter(c -> c.name().startsWith(prefix) || c.aliases().stream().anyMatch(a -> a.startsWith(prefix)))
                .toList();
        if (matches.isEmpty()) return null;
        if (matches.size() == 1) return "/" + matches.getFirst().name() + " ";
        var names = matches.stream().map(c -> c.name()).toList();
        String common = commonPrefix(names);
        return common.length() > prefix.length() ? "/" + common : null;
    }

    private String commonPrefix(List<String> strings) {
        if (strings.isEmpty()) return "";
        String first = strings.getFirst();
        int len = first.length();
        for (int i = 1; i < strings.size(); i++) {
            len = Math.min(len, strings.get(i).length());
            for (int j = 0; j < len; j++) {
                if (first.charAt(j) != strings.get(i).charAt(j)) { len = j; break; }
            }
        }
        return first.substring(0, len);
    }

    public String historyUp() {
        if (history.isEmpty()) return null;
        historyIndex = Math.min(historyIndex + 1, history.size() - 1);
        return history.get(history.size() - 1 - historyIndex);
    }

    public String historyDown() {
        if (historyIndex <= 0) { historyIndex = -1; return ""; }
        historyIndex--;
        return history.get(history.size() - 1 - historyIndex);
    }

    private void addToHistory(String input) {
        if (input.isBlank()) return;
        if (!history.isEmpty() && history.getLast().equals(input)) return;
        history.add(input);
        historyIndex = -1;
    }

    public int getHistorySize() { return history.size(); }

    /**
     * InputAction sealed hierarchy.
     */
    public sealed interface InputAction permits InputAction.Append, InputAction.Submit, InputAction.ContinueLine, InputAction.NoOp {
        record Append(char ch) implements InputAction {}
        record Submit(String text) implements InputAction {}
        record ContinueLine() implements InputAction {}
        record NoOp() implements InputAction {}

        InputAction CONTINUE_LINE = new ContinueLine();
        InputAction NO_OP = new NoOp();
    }
}
