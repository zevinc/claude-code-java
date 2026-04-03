package com.anthropic.claudecode.ui.components;

import com.anthropic.claudecode.ui.core.TerminalManager;
import com.anthropic.claudecode.ui.core.TerminalManager.TerminalTheme;
import com.anthropic.claudecode.ui.state.UiState;
import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.TextColor;
import com.googlecode.lanterna.graphics.TextGraphics;
import com.googlecode.lanterna.input.KeyStroke;
import com.googlecode.lanterna.input.KeyType;
import com.googlecode.lanterna.input.MouseAction;
import io.reactivex.rxjava3.subjects.BehaviorSubject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * App component - root UI container for the Claude Code application.
 */
public class App {
    private static final Logger log = LoggerFactory.getLogger(App.class);

    private final TerminalManager terminalManager;
    private final TerminalTheme theme;
    private final BehaviorSubject<UiState.State> uiState = BehaviorSubject.createDefault(new UiState.State());
    private volatile boolean isRunning = false;
    private ScheduledFuture<?> renderFuture;
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "app-render-loop");
        t.setDaemon(true);
        return t;
    });
    private Screen activeScreen;
    private Throwable currentError;

    private Runnable onExitCallback;
    private boolean exitOnCtrlC = true;

    public App(TerminalManager terminalManager) { this(terminalManager, TerminalTheme.DEFAULT); }
    public App(TerminalManager terminalManager, TerminalTheme theme) {
        this.terminalManager = terminalManager;
        this.theme = theme;
    }

    public void setOnExit(Runnable callback) { this.onExitCallback = callback; }
    public void setExitOnCtrlC(boolean exitOnCtrlC) { this.exitOnCtrlC = exitOnCtrlC; }

    public void start() {
        log.info("Starting Claude Code application");
        isRunning = true;
        terminalManager.hideCursor();
        startInputHandling();
        startRenderLoop();
    }

    public void stop() { stop(null); }

    public void stop(Throwable error) {
        log.info("Stopping Claude Code application{}", error != null ? ": " + error.getMessage() : "");
        isRunning = false;
        if (renderFuture != null) renderFuture.cancel(false);
        terminalManager.showCursor();
        if (onExitCallback != null) onExitCallback.run();
    }

    private void startInputHandling() {
        terminalManager.keyEvents().subscribe(keyStroke -> {
            try { handleKeyStroke(keyStroke); }
            catch (Exception e) { log.error("Error handling key input", e); handleError(e); }
        });
        terminalManager.mouseEvents().subscribe(mouseAction -> {
            try { handleMouseAction(mouseAction); }
            catch (Exception e) { log.error("Error handling mouse input", e); }
        });
        terminalManager.resizeEvents().subscribe(newSize -> {
            uiState.onNext(uiState.getValue().withTerminalSize(newSize));
        });
    }

    private void handleKeyStroke(KeyStroke keyStroke) {
        if (exitOnCtrlC && keyStroke.getKeyType() == KeyType.Character
                && keyStroke.getCharacter() == 'c' && keyStroke.isCtrlDown()) {
            stop();
            return;
        }
        if (activeScreen != null) activeScreen.onKeyStroke(keyStroke);
    }

    private void handleMouseAction(MouseAction mouseAction) {
        if (activeScreen != null) activeScreen.onMouseAction(mouseAction);
    }

    private void handleError(Throwable error) {
        currentError = error;
        uiState.onNext(uiState.getValue().withError(error));
    }

    private void startRenderLoop() {
        renderFuture = scheduler.scheduleAtFixedRate(() -> {
            if (isRunning) render();
        }, 0, 16, TimeUnit.MILLISECONDS);
    }

    private void render() {
        var graphics = terminalManager.getTextGraphics();
        if (graphics == null) return;
        var size = terminalManager.getTerminalSize();
        terminalManager.clear();

        if (currentError != null) {
            renderError(graphics, size, currentError);
        } else if (activeScreen != null) {
            activeScreen.render(graphics, size);
        }

        terminalManager.refresh();
    }

    private void renderError(TextGraphics graphics, TerminalSize size, Throwable error) {
        graphics.setForegroundColor(TextColor.ANSI.RED);
        graphics.putString(0, 0, "Error: " + error.getMessage());
        graphics.setForegroundColor(TextColor.ANSI.DEFAULT);
        String[] stackLines = getStackTraceString(error).split("\n");
        for (int i = 0; i < Math.min(stackLines.length, size.getRows() - 2); i++) {
            String line = stackLines[i];
            graphics.putString(0, i + 2, line.length() > size.getColumns() ? line.substring(0, size.getColumns()) : line);
        }
    }

    private String getStackTraceString(Throwable t) {
        var sw = new java.io.StringWriter();
        t.printStackTrace(new java.io.PrintWriter(sw));
        return sw.toString();
    }

    public void setActiveScreen(Screen screen) { this.activeScreen = screen; }

    public void updateState(java.util.function.UnaryOperator<UiState.State> updater) {
        uiState.onNext(updater.apply(uiState.getValue()));
    }

    public io.reactivex.rxjava3.core.Observable<UiState.State> observeState() { return uiState.hide(); }
}
