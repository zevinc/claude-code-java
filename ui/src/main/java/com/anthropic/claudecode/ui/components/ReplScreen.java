package com.anthropic.claudecode.ui.components;

import com.anthropic.claudecode.types.ContentBlock;
import com.anthropic.claudecode.types.Message;
import com.googlecode.lanterna.SGR;
import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.TextColor;
import com.googlecode.lanterna.graphics.TextGraphics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * ReplScreen - main REPL screen layout with messages, input, and status.
 * Contains: ReplScreen, ReplScreenState, MessageList, PromptInput, StatusBar.
 */
public class ReplScreen {
    private static final Logger log = LoggerFactory.getLogger(ReplScreen.class);

    private final MessageList messageList = new MessageList();
    private final PromptInput promptInput = new PromptInput();
    private final StatusBar statusBar = new StatusBar();

    public void render(TextGraphics graphics, TerminalSize size, ReplScreenState state) {
        int headerHeight = 1, inputHeight = 3, statusHeight = 1;
        int messageHeight = size.getRows() - headerHeight - inputHeight - statusHeight;

        renderHeader(graphics, size, state);
        messageList.render(graphics, headerHeight, size.getColumns(), messageHeight,
                state.messages(), state.isStreaming(), state.streamingText());
        promptInput.render(graphics, headerHeight + messageHeight, size.getColumns(), inputHeight,
                state.inputBuffer(), state.cursorPosition(), !state.isQueryInProgress());
        statusBar.render(graphics, size.getRows() - statusHeight, size.getColumns(),
                state.model(), state.statusText(), state.messages().size());
    }

    private void renderHeader(TextGraphics graphics, TerminalSize size, ReplScreenState state) {
        String title = " Claude Code (Java) ";
        String modelInfo = " [" + state.model() + "] ";
        int padding = size.getColumns() - title.length() - modelInfo.length();

        graphics.setForegroundColor(TextColor.ANSI.WHITE);
        graphics.setBackgroundColor(TextColor.ANSI.BLUE);
        graphics.enableModifiers(SGR.BOLD);
        graphics.putString(0, 0, title + " ".repeat(Math.max(0, padding)) + modelInfo);
        graphics.disableModifiers(SGR.BOLD);
        graphics.setBackgroundColor(TextColor.ANSI.DEFAULT);
    }

    public record ReplScreenState(
        List<Message> messages,
        String inputBuffer,
        int cursorPosition,
        String model,
        boolean isQueryInProgress,
        boolean isStreaming,
        String streamingText,
        String statusText
    ) {
        public ReplScreenState() { this(List.of(), "", 0, "claude-sonnet-4-20250514", false, false, "", ""); }
        public ReplScreenState(String model) { this(List.of(), "", 0, model, false, false, "", ""); }
    }

    private record RenderLine(String text, TextColor color) {}

    public static class MessageList {
        private int scrollOffset = 0;

        public void render(TextGraphics graphics, int offsetY, int width, int height,
                           List<Message> messages, boolean isStreaming, String streamingText) {
            var lines = new ArrayList<RenderLine>();

            for (var message : messages) {
                lines.addAll(messageToLines(message, width));
                lines.add(new RenderLine("", TextColor.ANSI.DEFAULT));
            }

            if (isStreaming && !streamingText.isEmpty()) {
                lines.add(new RenderLine("  Claude > ", TextColor.ANSI.GREEN));
                for (String line : streamingText.split("\n", -1)) {
                    lines.add(new RenderLine("    " + line, TextColor.ANSI.WHITE));
                }
                lines.add(new RenderLine("    ...", TextColor.ANSI.YELLOW));
            }

            if (lines.size() > height) scrollOffset = lines.size() - height;

            var visibleLines = lines.subList(
                    Math.min(scrollOffset, lines.size()),
                    Math.min(scrollOffset + height, lines.size()));

            for (int idx = 0; idx < visibleLines.size(); idx++) {
                var line = visibleLines.get(idx);
                graphics.setForegroundColor(line.color());
                graphics.setBackgroundColor(TextColor.ANSI.DEFAULT);
                String displayText = line.text().length() > width
                        ? line.text().substring(0, width - 3) + "..."
                        : line.text() + " ".repeat(Math.max(0, width - line.text().length()));
                graphics.putString(0, offsetY + idx, displayText);
            }

            graphics.setForegroundColor(TextColor.ANSI.DEFAULT);
            for (int i = visibleLines.size(); i < height; i++) {
                graphics.putString(0, offsetY + i, " ".repeat(width));
            }
        }

        private List<RenderLine> messageToLines(Message message, int width) {
            var lines = new ArrayList<RenderLine>();
            switch (message) {
                case Message.User u -> {
                    lines.add(new RenderLine("  You > ", TextColor.ANSI.CYAN));
                    for (var block : u.content()) {
                        if (block instanceof ContentBlock.Text t) {
                            for (String line : t.text().split("\n", -1))
                                lines.add(new RenderLine("    " + line, TextColor.ANSI.WHITE));
                        } else if (block instanceof ContentBlock.ToolResult tr) {
                            lines.add(new RenderLine("    [Tool Result: " + tr.toolUseId() + "]",
                                    tr.isError() ? TextColor.ANSI.RED : TextColor.ANSI.GREEN));
                        }
                    }
                }
                case Message.Assistant a -> {
                    lines.add(new RenderLine("  Claude > ", TextColor.ANSI.GREEN));
                    for (var block : a.content()) {
                        if (block instanceof ContentBlock.Text t) {
                            for (String line : t.text().split("\n", -1))
                                lines.add(new RenderLine("    " + line, TextColor.ANSI.WHITE));
                        } else if (block instanceof ContentBlock.ToolUse tu) {
                            lines.add(new RenderLine("    [Tool: " + tu.name() + "]", TextColor.ANSI.YELLOW));
                        }
                    }
                }
                case Message.System s -> {
                    TextColor color = "error".equals(s.subtype()) ? TextColor.ANSI.RED : TextColor.ANSI.BLUE;
                    String prefix = "error".equals(s.subtype()) ? "  Error: " : "  System: ";
                    lines.add(new RenderLine(prefix + s.content(), color));
                }
                case Message.Progress p -> lines.add(new RenderLine("  [Progress: " + p.toolUseId() + "]", TextColor.ANSI.YELLOW));
                case Message.Attachment a -> lines.add(new RenderLine("  [Attachment]", TextColor.ANSI.MAGENTA));
                case Message.Tombstone t -> {}
            }
            return lines;
        }

        public void scrollUp(int amount) { scrollOffset = Math.max(0, scrollOffset - amount); }
        public void scrollDown(int amount) { scrollOffset += amount; }
    }

    public static class PromptInput {
        public void render(TextGraphics graphics, int offsetY, int width, int height,
                           String inputText, int cursorPosition, boolean isEnabled) {
            graphics.setForegroundColor(TextColor.ANSI.WHITE);
            graphics.putString(0, offsetY, "\u2500".repeat(width));

            String promptPrefix = isEnabled ? " > " : " \u231b ";
            graphics.setForegroundColor(isEnabled ? TextColor.ANSI.CYAN : TextColor.ANSI.YELLOW);
            graphics.putString(0, offsetY + 1, promptPrefix);

            int displayWidth = width - promptPrefix.length();
            String displayText = inputText.length() > displayWidth
                    ? "..." + inputText.substring(inputText.length() - displayWidth + 3)
                    : inputText + " ".repeat(Math.max(0, displayWidth - inputText.length()));
            graphics.setForegroundColor(TextColor.ANSI.WHITE);
            graphics.putString(promptPrefix.length(), offsetY + 1, displayText);

            String hint = isEnabled ? "Enter to submit | Ctrl+C to exit | /help for commands" : "Waiting for response...";
            graphics.setForegroundColor(TextColor.ANSI.BLACK_BRIGHT);
            String hintText = hint.length() > width ? hint.substring(0, width) : hint + " ".repeat(Math.max(0, width - hint.length()));
            graphics.putString(0, offsetY + 2, hintText);
        }
    }

    public static class StatusBar {
        public void render(TextGraphics graphics, int offsetY, int width,
                           String model, String statusText, int messageCount) {
            String left = " " + statusText;
            String right = messageCount + " msgs | " + model + " ";
            int padding = width - left.length() - right.length();

            graphics.setForegroundColor(TextColor.ANSI.WHITE);
            graphics.setBackgroundColor(TextColor.ANSI.BLACK_BRIGHT);
            graphics.putString(0, offsetY, left + " ".repeat(Math.max(1, padding)) + right);
            graphics.setBackgroundColor(TextColor.ANSI.DEFAULT);
        }
    }
}
