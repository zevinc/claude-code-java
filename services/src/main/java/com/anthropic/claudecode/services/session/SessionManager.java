package com.anthropic.claudecode.services.session;

import com.anthropic.claudecode.types.Message;
import com.anthropic.claudecode.types.SessionId;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;

/**
 * Session manager - manages session lifecycle
 * 会话管理器 - 管理会话生命周期
 */
public class SessionManager {
    private static final Logger log = LoggerFactory.getLogger(SessionManager.class);

    private final Path sessionsDir;
    private SessionId currentSessionId;
    private final List<Message> messages = Collections.synchronizedList(new ArrayList<>());

    public SessionManager(Path sessionsDir) {
        this.sessionsDir = sessionsDir;
        try {
            Files.createDirectories(sessionsDir);
        } catch (IOException e) {
            log.warn("Failed to create sessions directory: {}", e.getMessage());
        }
    }

    public SessionId createSession() {
        SessionId id = new SessionId(UUID.randomUUID().toString());
        currentSessionId = id;
        messages.clear();
        log.info("Created new session: {}", id);
        return id;
    }

    public SessionId getCurrentSessionId() {
        return currentSessionId;
    }

    public List<Message> getMessages() {
        return Collections.unmodifiableList(messages);
    }

    public void appendMessage(Message message) {
        messages.add(message);
        // Persist to JSONL file
        if (currentSessionId != null) {
            SessionPersistence.appendMessage(sessionsDir, currentSessionId, message);
        }
    }

    public boolean resumeSession(SessionId sessionId) {
        List<Message> loaded = SessionPersistence.loadMessages(sessionsDir, sessionId);
        if (loaded.isEmpty()) {
            log.warn("No messages found for session: {}", sessionId);
            return false;
        }
        currentSessionId = sessionId;
        messages.clear();
        messages.addAll(loaded);
        log.info("Resumed session {} with {} messages", sessionId, loaded.size());
        return true;
    }

    public SessionId getMostRecentSessionId() {
        return SessionPersistence.getMostRecentSessionId(sessionsDir);
    }

    public List<SessionInfo> listSessions() {
        return SessionPersistence.listSessions(sessionsDir);
    }

    public record SessionInfo(SessionId id, Instant createdAt, int messageCount) {}
}
