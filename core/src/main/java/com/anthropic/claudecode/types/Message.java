package com.anthropic.claudecode.types;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

import java.util.List;

/**
 * Message sealed interface hierarchy - represents all message types in the system
 * Message 密封接口层次结构 - 表示系统中的所有消息类型
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
    @JsonSubTypes.Type(value = Message.User.class, name = "user"),
    @JsonSubTypes.Type(value = Message.Assistant.class, name = "assistant"),
    @JsonSubTypes.Type(value = Message.System.class, name = "system"),
    @JsonSubTypes.Type(value = Message.Progress.class, name = "progress"),
    @JsonSubTypes.Type(value = Message.Attachment.class, name = "attachment"),
    @JsonSubTypes.Type(value = Message.Tombstone.class, name = "tombstone")
})
public sealed interface Message permits Message.User, Message.Assistant,
        Message.System, Message.Progress, Message.Attachment, Message.Tombstone {

    String uuid();
    String timestamp();

    /**
     * User message - input from the user
     */
    record User(
        String uuid,
        String timestamp,
        List<ContentBlock> content,
        @JsonProperty("imageIndex") Integer imageIndex,
        @JsonProperty("imagePasteIds") List<String> imagePasteIds,
        @JsonProperty("isCompactSummary") boolean isCompactSummary,
        @JsonProperty("planContent") String planContent
    ) implements Message {
        public User(String uuid, String timestamp, List<ContentBlock> content) {
            this(uuid, timestamp, content, null, null, false, null);
        }
    }

    /**
     * Assistant message - response from Claude
     */
    record Assistant(
        String uuid,
        String timestamp,
        List<ContentBlock> content,
        String model,
        @JsonProperty("stopReason") StopReason stopReason,
        @JsonProperty("costUsd") Double costUsd
    ) implements Message {
        public Assistant(String uuid, String timestamp, List<ContentBlock> content) {
            this(uuid, timestamp, content, null, null, null);
        }
    }

    /**
     * System message - system notifications and errors
     */
    record System(
        String uuid,
        String timestamp,
        String subtype,
        String content,
        @JsonProperty("isMeta") boolean isMeta
    ) implements Message {
        public System(String uuid, String timestamp, String content) {
            this(uuid, timestamp, "", content, false);
        }
    }

    /**
     * Progress message - real-time updates during tool execution
     */
    record Progress(
        String uuid,
        String timestamp,
        @JsonProperty("toolUseId") String toolUseId,
        ProgressData data
    ) implements Message {}

    /**
     * Attachment message - file or image attachments
     */
    record Attachment(
        String uuid,
        String timestamp,
        @JsonProperty("attachment") com.fasterxml.jackson.databind.node.ObjectNode attachment
    ) implements Message {}

    /**
     * Tombstone message - marker for removed content
     */
    record Tombstone(
        String uuid,
        String timestamp,
        String reason
    ) implements Message {}
}
