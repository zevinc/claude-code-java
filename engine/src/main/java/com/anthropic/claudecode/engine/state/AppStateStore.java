package com.anthropic.claudecode.engine.state;

import com.anthropic.claudecode.types.*;
import io.reactivex.rxjava3.subjects.BehaviorSubject;

import java.util.List;
import java.util.Map;

/**
 * Full application state and reactive state store.
 * Uses RxJava BehaviorSubject for reactive updates (replacing Kotlin StateFlow).
 */
public class AppStateStore {

    // Application state record
    public record AppState(
            boolean verbose, boolean debug, String mainLoopModel, String mainLoopModelForSession,
            boolean isBriefOnly, Permission.ToolPermissionContext toolPermissionContext,
            SessionId sessionId, List<Message> messages, boolean isQueryInProgress,
            String statusLineText, String inputBuffer, Map<String, TaskState> tasks,
            String foregroundedTaskId, Map<String, ReadFileState> readFileState,
            ExpandedView expandedView, Notification currentNotification, List<Notification> notificationQueue
    ) {
        public AppState() {
            this(false, false, "claude-sonnet-4-20250514", null, false,
                    Permission.emptyToolPermissionContext(), null, List.of(), false,
                    null, "", Map.of(), null, Map.of(), ExpandedView.NONE, null, List.of());
        }
    }

    public record TaskState(String id, String description, TaskStatus status,
                             List<String> output, String error, long createdAt, Long completedAt) {}
    public enum TaskStatus { RUNNING, COMPLETED, FAILED, CANCELLED }
    public record ReadFileState(String content, long mtime, Integer offset, Integer limit, boolean isPartialView) {}
    public enum ExpandedView { NONE, TASKS, TEAMMATES }
    public record Notification(String message, NotificationLevel level, Long autoDismissMs) {
        public Notification(String message) { this(message, NotificationLevel.INFO, 3000L); }
    }
    public enum NotificationLevel { INFO, WARNING, ERROR, SUCCESS }

    // Reactive state store
    private final BehaviorSubject<AppState> stateSubject;

    public AppStateStore(AppState initialState) {
        this.stateSubject = BehaviorSubject.createDefault(initialState);
    }

    public AppStateStore() { this(new AppState()); }

    public AppState getState() { return stateSubject.getValue(); }

    public void setState(java.util.function.UnaryOperator<AppState> updater) {
        AppState current = stateSubject.getValue();
        if (current != null) stateSubject.onNext(updater.apply(current));
    }

    public io.reactivex.rxjava3.core.Observable<AppState> observeState() { return stateSubject.hide(); }

    public void addMessage(Message message) {
        setState(s -> {
            var msgs = new java.util.ArrayList<>(s.messages());
            msgs.add(message);
            return new AppState(s.verbose(), s.debug(), s.mainLoopModel(), s.mainLoopModelForSession(),
                    s.isBriefOnly(), s.toolPermissionContext(), s.sessionId(), List.copyOf(msgs),
                    s.isQueryInProgress(), s.statusLineText(), s.inputBuffer(), s.tasks(),
                    s.foregroundedTaskId(), s.readFileState(), s.expandedView(),
                    s.currentNotification(), s.notificationQueue());
        });
    }

    public void showNotification(Notification notification) {
        setState(s -> {
            if (s.currentNotification() != null) {
                var queue = new java.util.ArrayList<>(s.notificationQueue());
                queue.add(notification);
                return new AppState(s.verbose(), s.debug(), s.mainLoopModel(), s.mainLoopModelForSession(),
                        s.isBriefOnly(), s.toolPermissionContext(), s.sessionId(), s.messages(),
                        s.isQueryInProgress(), s.statusLineText(), s.inputBuffer(), s.tasks(),
                        s.foregroundedTaskId(), s.readFileState(), s.expandedView(),
                        s.currentNotification(), List.copyOf(queue));
            }
            return new AppState(s.verbose(), s.debug(), s.mainLoopModel(), s.mainLoopModelForSession(),
                    s.isBriefOnly(), s.toolPermissionContext(), s.sessionId(), s.messages(),
                    s.isQueryInProgress(), s.statusLineText(), s.inputBuffer(), s.tasks(),
                    s.foregroundedTaskId(), s.readFileState(), s.expandedView(),
                    notification, s.notificationQueue());
        });
    }

    public void reset() { stateSubject.onNext(new AppState()); }
}
