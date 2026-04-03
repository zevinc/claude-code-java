package com.anthropic.claudecode.types;

/**
 * Branded type for session identifiers
 * 会话标识符的品牌类型
 */
public record SessionId(String value) {
    @Override
    public String toString() {
        return value;
    }
}
