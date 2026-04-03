package com.anthropic.claudecode.ui.render;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.PrintStream;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * SpinnerRenderer - animated progress indicator for tool execution.
 */
public class SpinnerRenderer {
    private static final Logger log = LoggerFactory.getLogger(SpinnerRenderer.class);

    private final PrintStream output;
    private final SpinnerStyle style;
    private volatile String currentMessage = "";
    private volatile int frameIndex = 0;
    private Thread spinnerThread;
    private final AtomicBoolean running = new AtomicBoolean(false);

    public SpinnerRenderer() { this(System.err, SpinnerStyle.DOTS); }
    public SpinnerRenderer(PrintStream output, SpinnerStyle style) {
        this.output = output;
        this.style = style;
    }

    public void start(String message) {
        currentMessage = message;
        frameIndex = 0;
        running.set(true);

        spinnerThread = new Thread(() -> {
            while (running.get()) {
                render();
                try { Thread.sleep(style.intervalMs()); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
                frameIndex = (frameIndex + 1) % style.frames().size();
            }
            clearLine();
        }, "spinner-renderer");
        spinnerThread.setDaemon(true);
        spinnerThread.start();
    }

    public void updateMessage(String message) { currentMessage = message; }

    public void stop() {
        running.set(false);
        if (spinnerThread != null) spinnerThread.interrupt();
        spinnerThread = null;
        clearLine();
    }

    public void stopWithMessage(String message) { stop(); output.println(message); }

    private void render() {
        String frame = style.frames().get(frameIndex);
        clearLine();
        if (!currentMessage.isBlank()) {
            output.print("\r" + AnsiColors.ENABLED.cyan() + frame + AnsiColors.ENABLED.reset() + " " + currentMessage);
        } else {
            output.print("\r" + AnsiColors.ENABLED.cyan() + frame + AnsiColors.ENABLED.reset());
        }
        output.flush();
    }

    private void clearLine() { output.print("\r\u001b[2K"); output.flush(); }

    public record SpinnerStyle(List<String> frames, long intervalMs, String color) {
        public SpinnerStyle(List<String> frames, long intervalMs) {
            this(frames, intervalMs, AnsiColors.ENABLED.cyan());
        }

        public static final SpinnerStyle DOTS = new SpinnerStyle(
                List.of("\u280b", "\u2819", "\u2839", "\u2838", "\u283c", "\u2834", "\u2826", "\u2827", "\u2807", "\u280f"), 80);
        public static final SpinnerStyle LINE = new SpinnerStyle(List.of("|", "/", "-", "\\"), 120);
        public static final SpinnerStyle ARROW = new SpinnerStyle(
                List.of("\u2190", "\u2196", "\u2191", "\u2197", "\u2192", "\u2198", "\u2193", "\u2199"), 120);
        public static final SpinnerStyle PULSE = new SpinnerStyle(
                List.of("\u25d0", "\u25d3", "\u25d1", "\u25d2"), 150);
    }
}
