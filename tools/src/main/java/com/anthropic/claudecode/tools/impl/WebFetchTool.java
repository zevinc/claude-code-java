package com.anthropic.claudecode.tools.impl;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.types.Message;
import com.anthropic.claudecode.types.Permission;
import com.anthropic.claudecode.types.Tools.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.util.List;
import java.util.function.Consumer;

/**
 * WebFetchTool - fetches content from URLs and converts to markdown.
 */
public final class WebFetchTool implements Tool<WebFetchTool.Input, WebFetchTool.Output> {
    private static final Logger log = LoggerFactory.getLogger(WebFetchTool.class);
    private static final int MAX_CONTENT_LENGTH = 16_000;
    private static final List<String> PREAPPROVED_HOSTS = List.of(
            "github.com", "docs.github.com", "raw.githubusercontent.com",
            "npmjs.com", "docs.npmjs.com", "developer.mozilla.org", "stackoverflow.com",
            "kotlinlang.org", "docs.oracle.com", "gradle.org", "docs.gradle.org");

    @Override public String name() { return "WebFetchTool"; }
    @Override public ToolInputJSONSchema inputJSONSchema() {
        return new ToolInputJSONSchema("Fetch content from a URL and extract it as markdown.", null);
    }

    @Override public Input parseInput(ObjectNode raw) {
        return new Input(req(raw, "url"), raw.has("prompt") ? raw.get("prompt").asText() : null);
    }

    @Override
    public ToolResult<Output> call(Input input, ToolUseContext ctx, CanUseToolFn canUse,
                                   Message.Assistant parent, Consumer<ToolProgressData> onProgress) {
        log.info("Fetching URL: {}", input.url);
        try {
            Process p = new ProcessBuilder("curl", "-sL", "-m", "30",
                    "-H", "User-Agent: Mozilla/5.0 (compatible; ClaudeCode/1.0)",
                    "-H", "Accept: text/html,application/xhtml+xml,text/plain", input.url)
                    .redirectErrorStream(true).start();
            String content = new String(p.getInputStream().readAllBytes());
            if (p.waitFor() != 0) return ToolResult.error(new Output(null, input.url, 0, "Failed to fetch URL"));
            String md = htmlToBasicMarkdown(content);
            String truncated = md.length() > MAX_CONTENT_LENGTH
                    ? md.substring(0, MAX_CONTENT_LENGTH) + "\n\n[Content truncated at " + MAX_CONTENT_LENGTH + " characters]" : md;
            return ToolResult.success(new Output(truncated, input.url, md.length(), null));
        } catch (Exception e) {
            log.error("WebFetch failed for {}", input.url, e);
            return ToolResult.error(new Output(null, input.url, 0, e.getMessage()));
        }
    }

    private String htmlToBasicMarkdown(String html) {
        return html.replaceAll("(?is)<script[^>]*>[\\s\\S]*?</script>", "")
                .replaceAll("(?is)<style[^>]*>[\\s\\S]*?</style>", "")
                .replaceAll("(?is)<nav[^>]*>[\\s\\S]*?</nav>", "")
                .replaceAll("(?is)<footer[^>]*>[\\s\\S]*?</footer>", "")
                .replaceAll("(?i)<h1[^>]*>", "\n# ").replaceAll("(?i)<h2[^>]*>", "\n## ").replaceAll("(?i)<h3[^>]*>", "\n### ")
                .replaceAll("</h[1-6]>", "\n").replaceAll("<p[^>]*>", "\n").replace("</p>", "\n")
                .replaceAll("<br\\s*/?>", "\n").replaceAll("<li[^>]*>", "\n- ")
                .replaceAll("<pre[^>]*>", "\n```\n").replace("</pre>", "\n```\n")
                .replaceAll("<[^>]+>", "")
                .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'").replace("&nbsp;", " ")
                .replaceAll("\n{3,}", "\n\n").trim();
    }

    @Override public String description(Input input, DescriptionOptions opts) { return "Fetch " + input.url; }
    @Override public Permission.PermissionResult checkPermissions(Input input, ToolUseContext ctx) {
        return new Permission.PermissionResult.Allow();
    }
    @Override public ValidationResult validateInput(Input input, ToolUseContext ctx) {
        if (input.url.isBlank()) return new ValidationResult.Failure("URL cannot be empty", "400");
        if (!input.url.startsWith("http://") && !input.url.startsWith("https://"))
            return new ValidationResult.Failure("URL must start with http:// or https://", "400");
        return ValidationResult.Success.INSTANCE;
    }
    @Override public boolean isReadOnly(Input input) { return true; }
    @Override public boolean isConcurrencySafe(Input input) { return true; }
    @Override public String getActivityDescription(Input input) { return "Fetching " + input.url.substring(0, Math.min(60, input.url.length())); }
    private static String req(ObjectNode n, String f) { if (!n.has(f)) throw new IllegalArgumentException("Missing: " + f); return n.get(f).asText(); }

    public record Input(String url, String prompt) {}
    public record Output(String content, String url, int contentLength, String error) {}
}
