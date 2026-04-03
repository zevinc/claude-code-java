package com.anthropic.claudecode.ui.core;

import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.TextColor;
import com.googlecode.lanterna.graphics.TextGraphics;
import com.googlecode.lanterna.input.KeyStroke;
import com.googlecode.lanterna.input.MouseAction;
import com.googlecode.lanterna.screen.Screen;
import com.googlecode.lanterna.screen.TerminalScreen;
import com.googlecode.lanterna.terminal.DefaultTerminalFactory;
import com.googlecode.lanterna.terminal.Terminal;
import io.reactivex.rxjava3.core.Observable;
import io.reactivex.rxjava3.subjects.PublishSubject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Terminal manager - wraps Lanterna terminal for application use.
 */
public class TerminalManager {
    private static final Logger log = LoggerFactory.getLogger(TerminalManager.class);

    private Terminal terminal;
    private Screen screen;
    private boolean isAltScreenActive = false;
    private final AtomicBoolean isTerminalFocused = new AtomicBoolean(true);

    private final PublishSubject<KeyStroke> keyEvents = PublishSubject.create();
    private final PublishSubject<MouseAction> mouseEvents = PublishSubject.create();
    private final PublishSubject<TerminalSize> resizeEvents = PublishSubject.create();

    private volatile boolean polling = false;
    private Thread inputThread;

    public Observable<KeyStroke> keyEvents() { return keyEvents.hide(); }
    public Observable<MouseAction> mouseEvents() { return mouseEvents.hide(); }
    public Observable<TerminalSize> resizeEvents() { return resizeEvents.hide(); }

    public void initialize() {
        log.info("Initializing terminal manager");
        var factory = new DefaultTerminalFactory();
        try {
            terminal = factory.createTerminal();
            terminal.addResizeListener((t, newSize) -> resizeEvents.onNext(newSize));

            screen = new TerminalScreen(terminal);
            screen.startScreen();
            screen.setCursorPosition(null);
        } catch (IOException e) {
            throw new RuntimeException("Failed to initialize terminal", e);
        }
        startInputPolling();
    }

    private void startInputPolling() {
        polling = true;
        inputThread = new Thread(() -> {
            while (polling) {
                try {
                    var keyStroke = screen.pollInput();
                    if (keyStroke != null) {
                        if (keyStroke instanceof MouseAction ma) {
                            mouseEvents.onNext(ma);
                        } else {
                            keyEvents.onNext(keyStroke);
                        }
                    } else {
                        Thread.sleep(10);
                    }
                } catch (IOException e) {
                    if (!polling) break;
                    log.error("Error reading terminal input", e);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }, "terminal-input-poller");
        inputThread.setDaemon(true);
        inputThread.start();
    }

    public TerminalSize getTerminalSize() {
        return screen != null ? screen.getTerminalSize() : new TerminalSize(80, 24);
    }

    public TextGraphics getTextGraphics() {
        return screen != null ? screen.newTextGraphics() : null;
    }

    public void refresh() {
        try { if (screen != null) screen.refresh(); }
        catch (IOException e) { log.error("Error refreshing screen", e); }
    }

    public void clear() { if (screen != null) screen.clear(); }

    public void enterAltScreen() {
        if (isAltScreenActive) return;
        try { if (terminal != null) terminal.enterPrivateMode(); }
        catch (IOException e) { log.error("Error entering alt screen", e); }
        isAltScreenActive = true;
    }

    public void exitAltScreen() {
        if (!isAltScreenActive) return;
        try { if (terminal != null) terminal.exitPrivateMode(); }
        catch (IOException e) { log.error("Error exiting alt screen", e); }
        isAltScreenActive = false;
    }

    public void showCursor() {
        if (screen != null) screen.setCursorPosition(screen.getCursorPosition());
    }

    public void hideCursor() {
        if (screen != null) screen.setCursorPosition(null);
    }

    public boolean isTerminalFocused() { return isTerminalFocused.get(); }
    public void setFocused(boolean focused) { isTerminalFocused.set(focused); }

    public void shutdown() {
        log.info("Shutting down terminal manager");
        polling = false;
        if (inputThread != null) inputThread.interrupt();
        if (isAltScreenActive) exitAltScreen();
        showCursor();
        try {
            if (screen != null) screen.stopScreen();
            if (terminal != null) terminal.close();
        } catch (IOException e) {
            log.error("Error shutting down terminal", e);
        }
    }

    /**
     * Terminal theme - color scheme for the UI.
     */
    public record TerminalTheme(
        String name,
        TextColor primary,
        TextColor secondary,
        TextColor success,
        TextColor warning,
        TextColor error,
        TextColor muted,
        TextColor background,
        TextColor text
    ) {
        public static final TerminalTheme LIGHT = new TerminalTheme("light",
                TextColor.ANSI.BLUE, TextColor.ANSI.CYAN, TextColor.ANSI.GREEN,
                TextColor.ANSI.YELLOW, TextColor.ANSI.RED, TextColor.ANSI.WHITE,
                TextColor.ANSI.DEFAULT, TextColor.ANSI.DEFAULT);
        public static final TerminalTheme DARK = new TerminalTheme("dark",
                TextColor.ANSI.CYAN, TextColor.ANSI.BLUE, TextColor.ANSI.GREEN,
                TextColor.ANSI.YELLOW, TextColor.ANSI.RED, TextColor.ANSI.WHITE,
                TextColor.ANSI.DEFAULT, TextColor.ANSI.DEFAULT);
        public static final TerminalTheme DEFAULT = DARK;
    }
}
