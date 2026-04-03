package com.anthropic.claudecode.tools.impl;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.types.Message;
import com.anthropic.claudecode.types.Permission;
import com.anthropic.claudecode.types.Tools.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * WebSearchTool - searches the web and returns results.
 */
public final class WebSearchTool implements Tool<WebSearchTool.Input, WebSearchTool.Output> {
    private static final Logger log = LoggerFactory.getLogger(WebSearchTool.class);
    private static final int MAX_RESULTS = 8;
    private static final Pattern LINK_PATTERN = Pattern.compile("<a[^>]*href=\"([^\"]*)\"[^>]*class=\"result-link\"[^>]*>([^<]*)</a>");
    private static final Pattern SNIPPET_PATTERN = Pattern.compile("<td class=\"result-snippet\">([^<]*)</td>");
    private static final Pattern FALLBACK_PATTERN = Pattern.compile("<a[^>]*href=\"(https?://[^\"]+)\"[^>]*>([^<]+)</a>");

    @Override public String name() { return "WebSearchTool"; }
    @Override public ToolInputJSONSchema inputJSONSchema() {
        return new ToolInputJSONSchema("Search the web for information. Returns relevant snippets and URLs.", null);
    }

    @Override public Input parseInput(ObjectNode raw) {
        return new Input(req(raw, "query"), raw.has("time_range") ? raw.get("time_range").asText() : null);
    }

    @Override
    public ToolResult<Output> call(Input input, ToolUseContext ctx, CanUseToolFn canUse,
                                   Message.Assistant parent, Consumer<ToolProgressData> onProgress) {
        log.info("Web search: {}", input.query);
        try {
            String encoded = URLEncoder.encode(input.query, StandardCharsets.UTF_8);
            String searchUrl = "https://lite.duckduckgo.com/lite/?q=" + encoded;
            Process p = new ProcessBuilder("curl", "-sL", "-m", "15",
                    "-H", "User-Agent: Mozilla/5.0 (compatible; ClaudeCode/1.0)", searchUrl)
                    .redirectErrorStream(true).start();
            String html = new String(p.getInputStream().readAllBytes());
            if (p.waitFor() != 0) return ToolResult.error(new Output(input.query, List.of(), 0, "Search failed"));
            List<SearchResult> results = parseSearchResults(html);
            return ToolResult.success(new Output(input.query, results, results.size(), null));
        } catch (Exception e) {
            log.error("Web search failed for: {}", input.query, e);
            return ToolResult.error(new Output(input.query, List.of(), 0, e.getMessage()));
        }
    }

    private List<SearchResult> parseSearchResults(String html) {
        List<SearchResult> results = new ArrayList<>();
        Matcher links = LINK_PATTERN.matcher(html);
        Matcher snippets = SNIPPET_PATTERN.matcher(html);
        List<String[]> linkList = new ArrayList<>();
        List<String> snippetList = new ArrayList<>();
        while (links.find()) linkList.add(new String[]{links.group(1), links.group(2).trim()});
        while (snippets.find()) snippetList.add(snippets.group(1).trim());
        for (int i = 0; i < Math.min(MAX_RESULTS, linkList.size()); i++) {
            String url = linkList.get(i)[0], title = linkList.get(i)[1];
            String snippet = i < snippetList.size() ? snippetList.get(i) : "";
            if (!url.isBlank() && !title.isBlank()) results.add(new SearchResult(url, title, snippet));
        }
        if (results.isEmpty()) {
            Matcher fb = FALLBACK_PATTERN.matcher(html);
            int count = 0;
            while (fb.find() && count < MAX_RESULTS) {
                String url = fb.group(1), title = fb.group(2).trim();
                if (!url.contains("duckduckgo.com") && title.length() > 3) { results.add(new SearchResult(url, title, "")); count++; }
            }
        }
        return results;
    }

    @Override public String description(Input input, DescriptionOptions opts) { return "Search: " + input.query.substring(0, Math.min(60, input.query.length())); }
    @Override public Permission.PermissionResult checkPermissions(Input input, ToolUseContext ctx) { return new Permission.PermissionResult.Allow(); }
    @Override public ValidationResult validateInput(Input input, ToolUseContext ctx) {
        if (input.query.isBlank()) return new ValidationResult.Failure("Query cannot be empty", "400");
        if (input.query.length() > 200) return new ValidationResult.Failure("Query too long (max 200)", "400");
        return ValidationResult.Success.INSTANCE;
    }
    @Override public boolean isReadOnly(Input input) { return true; }
    @Override public boolean isConcurrencySafe(Input input) { return true; }
    @Override public String getActivityDescription(Input input) { return "Searching: " + input.query.substring(0, Math.min(40, input.query.length())); }
    private static String req(ObjectNode n, String f) { if (!n.has(f)) throw new IllegalArgumentException("Missing: " + f); return n.get(f).asText(); }

    public record Input(String query, String timeRange) {}
    public record Output(String query, List<SearchResult> results, int resultCount, String error) {}
    public record SearchResult(String url, String title, String snippet) {}
}
