package com.anthropic.claudecode.services.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.reactivex.rxjava3.core.Flowable;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.schedulers.Schedulers;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.netty.http.client.HttpClient;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Anthropic API client - handles communication with Claude API
 * Anthropic API 客户端 - 处理与 Claude API 的通信
 */
public class AnthropicClient {
    private static final Logger log = LoggerFactory.getLogger(AnthropicClient.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final ApiTypes.ApiConfig config;
    private final java.net.http.HttpClient httpClient;

    private volatile double totalCostUsd = 0.0;
    private volatile long totalInputTokens = 0;
    private volatile long totalOutputTokens = 0;

    public AnthropicClient(ApiTypes.ApiConfig config) {
        this.config = config;
        this.httpClient = java.net.http.HttpClient.newBuilder()
            .connectTimeout(Duration.ofMillis(config.timeoutMs()))
            .build();
    }

    /**
     * Send a message to Claude and receive a streaming response
     * 向 Claude 发送消息并接收流式响应
     */
    public Flowable<StreamEvent> streamMessage(ApiTypes.MessageRequest request) {
        if (config.apiKey().isBlank()) {
            log.warn("API key not configured, using placeholder response");
            return Flowable.fromArray(
                new StreamEvent.MessageStart("placeholder"),
                new StreamEvent.ContentBlockStart(0, "text"),
                new StreamEvent.ContentBlockDelta(0, "API key not configured. Set ANTHROPIC_API_KEY environment variable."),
                new StreamEvent.ContentBlockStop(0),
                new StreamEvent.MessageStop()
            );
        }

        return Flowable.<StreamEvent>create(emitter -> {
            int retryCount = 0;
            while (retryCount <= config.maxRetries() && !emitter.isCancelled()) {
                try {
                    String body = buildRequestBody(request);
                    HttpRequest httpRequest = HttpRequest.newBuilder()
                        .uri(URI.create(config.baseUrl() + "/v1/messages"))
                        .header("Content-Type", "application/json")
                        .header("x-api-key", config.apiKey())
                        .header("anthropic-version", config.apiVersion())
                        .header("anthropic-beta", "prompt-caching-2024-07-31")
                        .header("Accept", "text/event-stream")
                        .timeout(Duration.ofMillis(config.timeoutMs()))
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build();

                    HttpResponse<java.io.InputStream> response = httpClient.send(
                        httpRequest, HttpResponse.BodyHandlers.ofInputStream());

                    if (response.statusCode() != 200) {
                        String errorBody = new String(response.body().readAllBytes());
                        var errorType = categorizeError(response.statusCode(), errorBody);
                        if (errorType == ApiTypes.ErrorCategory.RATE_LIMIT && retryCount < config.maxRetries()) {
                            long delayMs = calculateBackoff(retryCount);
                            log.warn("Rate limited, retrying in {}ms (attempt {})", delayMs, retryCount + 1);
                            Thread.sleep(delayMs);
                            retryCount++;
                            continue;
                        }
                        emitter.onNext(new StreamEvent.Error(
                            "API error " + response.statusCode() + ": " + errorBody,
                            errorType.name()));
                        emitter.onComplete();
                        return;
                    }

                    // Parse SSE stream
                    try (var reader = new BufferedReader(new InputStreamReader(response.body()))) {
                        String line;
                        while ((line = reader.readLine()) != null && !emitter.isCancelled()) {
                            if (line.startsWith("data: ")) {
                                String data = line.substring(6).trim();
                                if ("[DONE]".equals(data)) break;

                                try {
                                    JsonNode event = MAPPER.readTree(data);
                                    StreamEvent parsed = parseStreamEvent(event);
                                    if (parsed != null) {
                                        emitter.onNext(parsed);
                                        if (parsed instanceof StreamEvent.Usage u) {
                                            trackUsage(u, request.model());
                                        }
                                    }
                                } catch (Exception e) {
                                    log.debug("Failed to parse SSE event: {}", data);
                                }
                            }
                        }
                    }

                    emitter.onNext(new StreamEvent.MessageStop());
                    emitter.onComplete();
                    return;

                } catch (Exception e) {
                    if (retryCount < config.maxRetries()) {
                        long delayMs = calculateBackoff(retryCount);
                        log.warn("Stream error, retrying in {}ms: {}", delayMs, e.getMessage());
                        Thread.sleep(delayMs);
                        retryCount++;
                    } else {
                        emitter.onNext(new StreamEvent.Error(
                            "Connection error after " + config.maxRetries() + " retries: " + e.getMessage(),
                            "CONNECTION_ERROR"));
                        emitter.onComplete();
                        return;
                    }
                }
            }
        }, io.reactivex.rxjava3.core.BackpressureStrategy.BUFFER)
        .subscribeOn(Schedulers.io());
    }

    /**
     * Send a non-streaming message
     */
    public Single<ApiTypes.MessageResponse> sendMessage(ApiTypes.MessageRequest request) {
        return Single.<ApiTypes.MessageResponse>fromCallable(() -> {
            if (config.apiKey().isBlank()) {
                return new ApiTypes.MessageResponse("placeholder", request.model(), java.util.List.of(), "end_turn");
            }
            var nonStreamReq = new ApiTypes.MessageRequest(
                request.model(), request.messages(), request.system(),
                request.maxTokens(), request.tools(), false);
            String body = buildRequestBody(nonStreamReq);

            HttpRequest httpRequest = HttpRequest.newBuilder()
                .uri(URI.create(config.baseUrl() + "/v1/messages"))
                .header("Content-Type", "application/json")
                .header("x-api-key", config.apiKey())
                .header("anthropic-version", config.apiVersion())
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();

            HttpResponse<String> response = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofString());
            return MAPPER.readValue(response.body(), ApiTypes.MessageResponse.class);
        }).subscribeOn(Schedulers.io());
    }

    public ApiTypes.CostSummary getCumulativeCost() {
        return new ApiTypes.CostSummary(totalCostUsd, totalInputTokens, totalOutputTokens);
    }

    public void resetCost() {
        totalCostUsd = 0.0;
        totalInputTokens = 0;
        totalOutputTokens = 0;
    }

    public void close() {
        // JDK HttpClient doesn't need explicit close
    }

    // ─── Internal helpers ───────────────────────────────────

    private String buildRequestBody(ApiTypes.MessageRequest request) throws Exception {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("model", request.model());
        root.put("max_tokens", request.maxTokens());
        if (request.stream()) root.put("stream", true);
        if (request.system() != null) root.put("system", request.system());

        ArrayNode messages = root.putArray("messages");
        for (var msg : request.messages()) {
            ObjectNode msgNode = messages.addObject();
            msgNode.put("role", msg.role());
            msgNode.put("content", msg.content());
        }

        if (request.tools() != null && !request.tools().isEmpty()) {
            ArrayNode tools = root.putArray("tools");
            for (var tool : request.tools()) {
                ObjectNode toolNode = tools.addObject();
                toolNode.put("name", tool.name());
                toolNode.put("description", tool.description());
                toolNode.set("input_schema", tool.inputSchema());
            }
        }

        return MAPPER.writeValueAsString(root);
    }

    private StreamEvent parseStreamEvent(JsonNode event) {
        String type = event.has("type") ? event.get("type").asText() : null;
        if (type == null) return null;

        return switch (type) {
            case "message_start" -> {
                String messageId = event.path("message").path("id").asText("");
                yield new StreamEvent.MessageStart(messageId);
            }
            case "content_block_start" -> {
                int index = event.path("index").asInt(0);
                JsonNode block = event.path("content_block");
                String blockType = block.path("type").asText("text");
                if ("tool_use".equals(blockType)) {
                    yield new StreamEvent.ToolUse(
                        block.path("id").asText(""),
                        block.path("name").asText(""),
                        MAPPER.createObjectNode());
                }
                yield new StreamEvent.ContentBlockStart(index, blockType);
            }
            case "content_block_delta" -> {
                int index = event.path("index").asInt(0);
                String deltaType = event.path("delta").path("type").asText();
                if ("text_delta".equals(deltaType)) {
                    yield new StreamEvent.ContentBlockDelta(index, event.path("delta").path("text").asText(""));
                } else if ("input_json_delta".equals(deltaType)) {
                    yield new StreamEvent.InputJsonDelta(index, event.path("delta").path("partial_json").asText(""));
                }
                yield null;
            }
            case "content_block_stop" -> new StreamEvent.ContentBlockStop(event.path("index").asInt(0));
            case "message_delta" -> {
                long outputTokens = event.path("usage").path("output_tokens").asLong(0);
                yield new StreamEvent.Usage(outputTokens);
            }
            case "message_stop" -> new StreamEvent.MessageStop();
            case "error" -> {
                String msg = event.path("error").path("message").asText("Unknown error");
                String errType = event.path("error").path("type").asText("unknown");
                yield new StreamEvent.Error(msg, errType);
            }
            default -> null;
        };
    }

    private ApiTypes.ErrorCategory categorizeError(int statusCode, String body) {
        return switch (statusCode) {
            case 429 -> ApiTypes.ErrorCategory.RATE_LIMIT;
            case 401 -> ApiTypes.ErrorCategory.AUTH;
            case 413 -> ApiTypes.ErrorCategory.PROMPT_TOO_LONG;
            case 529 -> ApiTypes.ErrorCategory.OVERLOADED;
            default -> statusCode >= 500 ? ApiTypes.ErrorCategory.SERVER : ApiTypes.ErrorCategory.OTHER;
        };
    }

    private long calculateBackoff(int retryCount) {
        long baseDelay = 1000L;
        long maxDelay = 30000L;
        long delay = Math.min(baseDelay * (1L << retryCount), maxDelay);
        long jitter = (long) (Math.random() * delay * 0.1);
        return delay + jitter;
    }

    private void trackUsage(StreamEvent.Usage usage, String model) {
        totalOutputTokens += usage.outputTokens();
        totalCostUsd += calculateCost(model, 0, usage.outputTokens());
    }

    private double calculateCost(String model, long inputTokens, long outputTokens) {
        double inputPrice, outputPrice;
        if (model.contains("opus")) { inputPrice = 15.0; outputPrice = 75.0; }
        else if (model.contains("sonnet")) { inputPrice = 3.0; outputPrice = 15.0; }
        else if (model.contains("haiku")) { inputPrice = 0.25; outputPrice = 1.25; }
        else { inputPrice = 3.0; outputPrice = 15.0; }
        return (inputTokens * inputPrice + outputTokens * outputPrice) / 1_000_000.0;
    }
}
