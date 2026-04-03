package com.anthropic.claudecode.services.session;

import com.anthropic.claudecode.types.Message;
import com.anthropic.claudecode.types.SessionId;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;

/**
 * Session persistence - JSONL-based session storage
 * 会话持久化 - 基于 JSONL 的会话存储
 */
public final class SessionPersistence {
    private SessionPersistence() {}

    private static final Logger log = LoggerFactory.getLogger(SessionPersistence.class);
    private static final ObjectMapper MAPPER = new ObjectMapper()
        .configure(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS, false);

    /**
     * Append a message to a session's JSONL file
     */
    public static void appendMessage(Path sessionsDir, SessionId sessionId, Message message) {
        try {
            Path sessionFile = sessionsDir.resolve(sessionId.value() + ".jsonl");
            String json = MAPPER.writeValueAsString(message);
            Files.writeString(sessionFile, json + "\n",
                java.nio.file.StandardOpenOption.CREATE,
                java.nio.file.StandardOpenOption.APPEND);
        } catch (IOException e) {
            log.error("Failed to persist message for session {}: {}", sessionId, e.getMessage());
        }
    }

    /**
     * Load all messages from a session file
     */
    public static List<Message> loadMessages(Path sessionsDir, SessionId sessionId) {
        Path sessionFile = sessionsDir.resolve(sessionId.value() + ".jsonl");
        if (!Files.exists(sessionFile)) return List.of();

        List<Message> messages = new ArrayList<>();
        try {
            List<String> lines = Files.readAllLines(sessionFile);
            for (String line : lines) {
                if (line.isBlank()) continue;
                try {
                    messages.add(MAPPER.readValue(line, Message.class));
                } catch (Exception e) {
                    log.warn("Failed to parse message line: {}", e.getMessage());
                }
            }
        } catch (IOException e) {
            log.error("Failed to load session {}: {}", sessionId, e.getMessage());
        }
        return messages;
    }

    /**
     * Get the most recent session ID
     */
    public static SessionId getMostRecentSessionId(Path sessionsDir) {
        try {
            return Files.list(sessionsDir)
                .filter(f -> f.toString().endsWith(".jsonl"))
                .max(Comparator.comparingLong(f -> {
                    try { return Files.getLastModifiedTime(f).toMillis(); }
                    catch (IOException e) { return 0L; }
                }))
                .map(f -> {
                    String name = f.getFileName().toString();
                    return new SessionId(name.replace(".jsonl", ""));
                })
                .orElse(null);
        } catch (IOException e) {
            log.warn("Failed to list sessions: {}", e.getMessage());
            return null;
        }
    }

    /**
     * List all sessions with metadata
     */
    public static List<SessionManager.SessionInfo> listSessions(Path sessionsDir) {
        List<SessionManager.SessionInfo> sessions = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(sessionsDir, "*.jsonl")) {
            for (Path file : stream) {
                String name = file.getFileName().toString().replace(".jsonl", "");
                SessionId id = new SessionId(name);
                Instant created = Files.getLastModifiedTime(file).toInstant();
                int count = (int) Files.lines(file).filter(l -> !l.isBlank()).count();
                sessions.add(new SessionManager.SessionInfo(id, created, count));
            }
        } catch (IOException e) {
            log.warn("Failed to list sessions: {}", e.getMessage());
        }
        sessions.sort(Comparator.comparing(SessionManager.SessionInfo::createdAt).reversed());
        return sessions;
    }
}
