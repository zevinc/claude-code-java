package com.anthropic.claudecode.engine.message;

import com.anthropic.claudecode.types.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Message normalizer - transforms internal messages to API format.
 * Handles: role alternation, tool_use/tool_result pairing, content block serialization.
 */
public final class MessageNormalizer {
    private static final Logger log = LoggerFactory.getLogger(MessageNormalizer.class);
    private static final ObjectMapper mapper = new ObjectMapper();

    private MessageNormalizer() {}

    public static List<ApiMessageBlock> normalizeForApi(List<Message> messages) {
        List<ApiMessageBlock> apiMessages = new ArrayList<>();

        for (Message message : messages) {
            switch (message) {
                case Message.User u -> {
                    var content = normalizeUserContent(u.content());
                    if (!content.isEmpty()) apiMessages.add(new ApiMessageBlock("user", content));
                }
                case Message.Assistant a -> {
                    var content = normalizeAssistantContent(a.content());
                    if (!content.isEmpty()) apiMessages.add(new ApiMessageBlock("assistant", content));
                }
                case Message.System s -> apiMessages.add(new ApiMessageBlock("user",
                        List.of(new ContentBlockJson.Text("[system] " + s.content()))));
                default -> { /* Skip Progress, Attachment, Tombstone */ }
            }
        }
        return ensureRoleAlternation(apiMessages);
    }

    public static List<ApiMessageBlock> ensureToolResultPairing(List<ApiMessageBlock> messages) {
        List<ApiMessageBlock> result = new ArrayList<>();
        Set<String> unresolvedToolUses = new LinkedHashSet<>();

        for (var msg : messages) {
            if ("assistant".equals(msg.role())) {
                for (var block : msg.content()) {
                    if (block instanceof ContentBlockJson.ToolUse tu) unresolvedToolUses.add(tu.id());
                }
            }
            if ("user".equals(msg.role())) {
                for (var block : msg.content()) {
                    if (block instanceof ContentBlockJson.ToolResult tr) unresolvedToolUses.remove(tr.toolUseId());
                }
            }
            result.add(msg);
        }

        if (!unresolvedToolUses.isEmpty()) {
            log.warn("Adding synthetic error results for {} orphaned tool uses", unresolvedToolUses.size());
            List<ContentBlockJson> syntheticResults = unresolvedToolUses.stream()
                    .map(id -> (ContentBlockJson) new ContentBlockJson.ToolResult(id, "[Tool execution was interrupted]", true))
                    .toList();
            result.add(new ApiMessageBlock("user", syntheticResults));
        }
        return result;
    }

    private static List<ApiMessageBlock> ensureRoleAlternation(List<ApiMessageBlock> messages) {
        if (messages.isEmpty()) return messages;
        List<ApiMessageBlock> result = new ArrayList<>();
        String lastRole = null;

        for (var msg : messages) {
            if (msg.role().equals(lastRole)) {
                var last = result.get(result.size() - 1);
                List<ContentBlockJson> merged = new ArrayList<>(last.content());
                merged.addAll(msg.content());
                result.set(result.size() - 1, new ApiMessageBlock(last.role(), merged));
            } else {
                result.add(msg);
                lastRole = msg.role();
            }
        }

        if (!result.isEmpty() && !"user".equals(result.get(0).role())) {
            result.add(0, new ApiMessageBlock("user",
                    List.of(new ContentBlockJson.Text("[conversation context]"))));
        }
        return result;
    }

    private static List<ContentBlockJson> normalizeUserContent(List<ContentBlock> blocks) {
        List<ContentBlockJson> result = new ArrayList<>();
        for (var block : blocks) {
            switch (block) {
                case ContentBlock.Text t -> result.add(new ContentBlockJson.Text(t.text()));
                case ContentBlock.Image img -> result.add(new ContentBlockJson.Image(img.source(), img.mediaType()));
                case ContentBlock.ToolResult tr -> {
                    String content = tr.content().stream()
                            .map(rc -> switch (rc) {
                                case ToolResultContent.Text txt -> txt.text();
                                case ToolResultContent.Image i -> "[Image]";
                            }).reduce((a, b) -> a + "\n" + b).orElse("");
                    result.add(new ContentBlockJson.ToolResult(tr.toolUseId(), content, tr.isError()));
                }
                default -> {}
            }
        }
        return result;
    }

    private static List<ContentBlockJson> normalizeAssistantContent(List<ContentBlock> blocks) {
        List<ContentBlockJson> result = new ArrayList<>();
        for (var block : blocks) {
            switch (block) {
                case ContentBlock.Text t -> result.add(new ContentBlockJson.Text(t.text()));
                case ContentBlock.ToolUse tu -> result.add(new ContentBlockJson.ToolUse(tu.id(), tu.name(), tu.input()));
                case ContentBlock.Thinking th -> result.add(new ContentBlockJson.Thinking(th.thinking(), th.signature()));
                default -> {}
            }
        }
        return result;
    }

    // API message with structured content blocks
    public record ApiMessageBlock(String role, List<ContentBlockJson> content) {}

    // Serializable content block for API messages
    public sealed interface ContentBlockJson permits ContentBlockJson.Text, ContentBlockJson.Image,
            ContentBlockJson.ToolUse, ContentBlockJson.ToolResult, ContentBlockJson.Thinking {

        record Text(String text) implements ContentBlockJson {
            public ObjectNode toJsonObject() {
                ObjectNode n = mapper.createObjectNode();
                n.put("type", "text"); n.put("text", text); return n;
            }
        }
        record Image(ImageSource source, String mediaType) implements ContentBlockJson {}
        record ToolUse(String id, String name, ObjectNode input) implements ContentBlockJson {
            public ObjectNode toJsonObject() {
                ObjectNode n = mapper.createObjectNode();
                n.put("type", "tool_use"); n.put("id", id); n.put("name", name); n.set("input", input); return n;
            }
        }
        record ToolResult(String toolUseId, String content, boolean isError) implements ContentBlockJson {
            public ObjectNode toJsonObject() {
                ObjectNode n = mapper.createObjectNode();
                n.put("type", "tool_result"); n.put("tool_use_id", toolUseId);
                n.put("content", content); if (isError) n.put("is_error", true); return n;
            }
        }
        record Thinking(String thinking, String signature) implements ContentBlockJson {}
    }
}
