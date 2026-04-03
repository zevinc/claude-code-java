package com.anthropic.claudecode.types;

/**
 * Utility class for ID conversions (replaces Kotlin extension functions)
 */
public final class IdUtils {
    private IdUtils() {}

    public static SessionId asSessionId(String s) {
        return new SessionId(s);
    }

    public static AgentId asAgentId(String s) {
        return new AgentId(s);
    }
}
