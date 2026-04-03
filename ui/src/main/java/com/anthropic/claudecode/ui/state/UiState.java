package com.anthropic.claudecode.ui.state;

import com.googlecode.lanterna.TerminalSize;
import io.reactivex.rxjava3.subjects.BehaviorSubject;

import java.util.function.UnaryOperator;

/**
 * UI state and reactive store.
 */
public final class UiState {
    public record State(
        TerminalSize terminalSize,
        boolean isTerminalFocused,
        Throwable error,
        boolean isQueryInProgress,
        String inputBuffer,
        String statusLineText,
        boolean isFullscreen,
        String spinnerText,
        boolean verbose
    ) {
        public State() {
            this(new TerminalSize(80, 24), true, null, false, "", "", false, null, false);
        }

        public State withTerminalSize(TerminalSize size) {
            return new State(size, isTerminalFocused, error, isQueryInProgress, inputBuffer, statusLineText, isFullscreen, spinnerText, verbose);
        }

        public State withError(Throwable err) {
            return new State(terminalSize, isTerminalFocused, err, isQueryInProgress, inputBuffer, statusLineText, isFullscreen, spinnerText, verbose);
        }

        public State withQueryInProgress(boolean inProgress) {
            return new State(terminalSize, isTerminalFocused, error, inProgress, inputBuffer, statusLineText, isFullscreen, spinnerText, verbose);
        }
    }

    public static class Store {
        private final BehaviorSubject<State> subject = BehaviorSubject.createDefault(new State());

        public State currentState() { return subject.getValue(); }

        public io.reactivex.rxjava3.core.Observable<State> observe() { return subject.hide(); }

        public void update(UnaryOperator<State> updater) {
            subject.onNext(updater.apply(subject.getValue()));
        }

        public void reset() { subject.onNext(new State()); }
    }
}
