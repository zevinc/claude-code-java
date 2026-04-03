package com.anthropic.claudecode.types;

import java.util.regex.Pattern;

/**
 * Branded type for agent identifiers with validation
 * 带验证的代理标识符品牌类型
 */
public record AgentId(String value) {

    private static final Pattern VALID_PATTERN = Pattern.compile("^[a-zA-Z0-9_-]+$");

    /**
     * Create an AgentId from a string, returning null if invalid
     */
    public static AgentId fromString(String s) {
        if (s == null || !VALID_PATTERN.matcher(s).matches()) {
            return null;
        }
        return new AgentId(s);
    }

    @Override
    public String toString() {
        return value;
    }
}
