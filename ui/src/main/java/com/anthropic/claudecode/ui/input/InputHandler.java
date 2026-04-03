package com.anthropic.claudecode.ui.input;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;

/**
 * InputHandler - handles user input with history and multi-line support.
 */
public class InputHandler {
    private static final Logger log = LoggerFactory.getLogger(InputHandler.class);
    public static final int MAX_HISTORY = 500;

    private final int maxHistorySize;
    private final List<String> history = new ArrayList<>();
    private int historyIndex = -1;
    private final BufferedReader reader = new BufferedReader(new InputStreamReader(System.in));

    public InputHandler() { this(MAX_HISTORY); }
    public InputHandler(int maxHistorySize) { this.maxHistorySize = maxHistorySize; }

    public String readLine(String prompt) {
        System.out.print(prompt);
        System.out.flush();

        try {
            String line = reader.readLine();
            if (line == null) return null;
            String trimmed = line.trim();

            if (trimmed.endsWith("\\")) {
                var multiLine = new StringBuilder(trimmed.substring(0, trimmed.length() - 1));
                while (true) {
                    System.out.print("... ");
                    System.out.flush();
                    String nextLine = reader.readLine();
                    if (nextLine == null) break;
                    String nextTrimmed = nextLine.trim();
                    if (nextTrimmed.endsWith("\\")) {
                        multiLine.append("\n").append(nextTrimmed, 0, nextTrimmed.length() - 1);
                    } else {
                        multiLine.append("\n").append(nextTrimmed);
                        break;
                    }
                }
                String result = multiLine.toString();
                addToHistory(result);
                return result;
            }

            if (!trimmed.isBlank()) addToHistory(trimmed);
            return trimmed;
        } catch (Exception e) {
            return null;
        }
    }

    public String readLine() { return readLine("> "); }

    public String readMultiLine(String prompt, String continuation) {
        System.out.print(prompt);
        System.out.flush();

        try {
            var lines = new ArrayList<String>();
            boolean first = true;
            while (true) {
                if (!first) { System.out.print(continuation); System.out.flush(); }
                first = false;
                String line = reader.readLine();
                if (line == null) break;
                if (line.isBlank() && !lines.isEmpty()) break;
                lines.add(line);
            }
            if (lines.isEmpty()) return null;
            String result = String.join("\n", lines);
            addToHistory(result);
            return result;
        } catch (Exception e) {
            return null;
        }
    }

    private void addToHistory(String input) {
        if (!history.isEmpty() && history.getLast().equals(input)) return;
        history.add(input);
        if (history.size() > maxHistorySize) history.removeFirst();
        historyIndex = -1;
    }

    public String previousHistory() {
        if (history.isEmpty()) return null;
        if (historyIndex < 0) historyIndex = history.size();
        historyIndex--;
        return historyIndex >= 0 ? history.get(historyIndex) : null;
    }

    public String nextHistory() {
        if (history.isEmpty()) return null;
        historyIndex++;
        if (historyIndex < history.size()) return history.get(historyIndex);
        historyIndex = -1;
        return null;
    }

    public List<String> getHistory() { return List.copyOf(history); }
    public void clearHistory() { history.clear(); historyIndex = -1; }

    /**
     * TabCompletionProvider interface.
     */
    public interface TabCompletionProvider {
        List<Completion> getCompletions(String input, int cursorPosition);
    }

    public record Completion(String text, String displayText, String description, CompletionType type) {
        public Completion(String text) { this(text, text, null, CompletionType.GENERAL); }
    }

    public enum CompletionType { COMMAND, FILE, TOOL, GENERAL }

    /**
     * SlashCommandCompletion - completes slash commands.
     */
    public static class SlashCommandCompletion implements TabCompletionProvider {
        private final List<String> commandNames;

        public SlashCommandCompletion(List<String> commandNames) { this.commandNames = commandNames; }

        @Override
        public List<Completion> getCompletions(String input, int cursorPosition) {
            if (!input.startsWith("/")) return List.of();
            String prefix = input.substring(1).toLowerCase();
            return commandNames.stream()
                    .filter(n -> n.startsWith(prefix))
                    .map(n -> new Completion("/" + n, "/" + n, null, CompletionType.COMMAND))
                    .toList();
        }
    }
}
