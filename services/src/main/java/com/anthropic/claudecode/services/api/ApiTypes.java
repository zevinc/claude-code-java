package com.anthropic.claudecode.services.api;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.List;

/**
 * API data types for Anthropic API communication
 * Anthropic API 通信数据类型
 */
public final class ApiTypes {
    private ApiTypes() {}

    public record ApiConfig(
        String apiKey,
        String baseUrl,
        String apiVersion,
        String defaultModel,
        int maxRetries,
        long timeoutMs
    ) {
        public ApiConfig() {
            this(
                System.getenv("ANTHROPIC_API_KEY") != null ? System.getenv("ANTHROPIC_API_KEY") : "",
                "https://api.anthropic.com",
                "2023-06-01",
                "claude-sonnet-4-20250514",
                3,
                120_000
            );
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MessageRequest(
        String model,
        List<ApiMessage> messages,
        String system,
        @JsonProperty("max_tokens") int maxTokens,
        List<ApiTool> tools,
        boolean stream
    ) {
        public MessageRequest(String model, List<ApiMessage> messages, String system, int maxTokens, List<ApiTool> tools) {
            this(model, messages, system, maxTokens, tools, true);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ApiMessage(String role, String content) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ApiTool(
        String name,
        String description,
        @JsonProperty("input_schema") ObjectNode inputSchema
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MessageResponse(
        String id,
        String model,
        List<ObjectNode> content,
        @JsonProperty("stop_reason") String stopReason
    ) {}

    public record CostSummary(
        double totalCostUsd,
        long totalInputTokens,
        long totalOutputTokens
    ) {
        public CostSummary() { this(0.0, 0, 0); }
    }

    public enum ErrorCategory {
        RATE_LIMIT, AUTH, PROMPT_TOO_LONG, OVERLOADED, SERVER, OTHER
    }
}
