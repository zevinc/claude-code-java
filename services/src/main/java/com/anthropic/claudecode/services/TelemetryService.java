package com.anthropic.claudecode.services;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

/**
 * TelemetryService - privacy-respecting usage analytics.
 * Collects anonymous usage events locally. Data is never sent
 * without explicit user consent. Used for /cost and debugging.
 * Tracks: tool uses, API calls, commands, session duration, errors.
 */
public final class TelemetryService {
    private static final Logger log = LoggerFactory.getLogger(TelemetryService.class);
    private static final int MAX_BUFFER_SIZE = 500;

    private final boolean enabled;
    private final Path storageDir;
    private final ObjectMapper mapper = new ObjectMapper();

    private final ConcurrentLinkedQueue<TelemetryEvent> events = new ConcurrentLinkedQueue<>();
    private final Instant sessionStart = Instant.now();
    private final AtomicLong totalInputTokens = new AtomicLong(0);
    private final AtomicLong totalOutputTokens = new AtomicLong(0);
    private final AtomicLong totalCacheReadTokens = new AtomicLong(0);
    private final AtomicLong totalCacheCreateTokens = new AtomicLong(0);
    private final AtomicLong totalCostCents = new AtomicLong(0);

    public TelemetryService() {
        this(true, null);
    }

    public TelemetryService(boolean enabled, Path storageDir) {
        this.enabled = enabled;
        this.storageDir = storageDir;
    }

    /** Record a generic event */
    public void record(TelemetryEvent event) {
        if (!enabled) return;
        events.add(event);
        if (events.size() > MAX_BUFFER_SIZE) flush();
    }

    /** Record a tool use event */
    public void recordToolUse(String toolName, long durationMs, boolean success) {
        record(new TelemetryEvent("tool_use", toolName, durationMs, success, 0, 0, 0, 0, null, Instant.now().toString()));
    }

    /** Record a command use event */
    public void recordCommand(String commandName) {
        record(new TelemetryEvent("command", commandName, 0, true, 0, 0, 0, 0, null, Instant.now().toString()));
    }

    /** Record an API call with full token tracking */
    public void recordApiCall(String model, long inputTokens, long outputTokens,
                              long cacheReadTokens, long cacheCreateTokens,
                              long durationMs, long costCentsE4) {
        totalInputTokens.addAndGet(inputTokens);
        totalOutputTokens.addAndGet(outputTokens);
        totalCacheReadTokens.addAndGet(cacheReadTokens);
        totalCacheCreateTokens.addAndGet(cacheCreateTokens);
        totalCostCents.addAndGet(costCentsE4);

        record(new TelemetryEvent("api_call", model, durationMs, true,
                inputTokens, outputTokens, cacheReadTokens, cacheCreateTokens,
                null, Instant.now().toString()));
    }

    /** Record an error */
    public void recordError(String source, String errorMessage) {
        record(new TelemetryEvent("error", source, 0, false, 0, 0, 0, 0, errorMessage, Instant.now().toString()));
    }

    /** Record a compaction event */
    public void recordCompaction(String strategy, long tokensBefore, long tokensAfter) {
        record(new TelemetryEvent("compaction", strategy, 0, true,
                tokensBefore, tokensAfter, 0, 0, null, Instant.now().toString()));
    }

    /** Get comprehensive session statistics */
    public TelemetryStats getStats() {
        List<TelemetryEvent> snapshot = new ArrayList<>(events);

        List<TelemetryEvent> toolUses = snapshot.stream().filter(e -> "tool_use".equals(e.type())).toList();
        List<TelemetryEvent> apiCalls = snapshot.stream().filter(e -> "api_call".equals(e.type())).toList();
        List<TelemetryEvent> commands = snapshot.stream().filter(e -> "command".equals(e.type())).toList();
        List<TelemetryEvent> errors = snapshot.stream().filter(e -> "error".equals(e.type())).toList();

        Duration sessionDuration = Duration.between(sessionStart, Instant.now());

        long avgToolDuration = toolUses.isEmpty() ? 0 :
                (long) toolUses.stream().mapToLong(TelemetryEvent::durationMs).average().orElse(0);

        Map<String, Integer> topTools = toolUses.stream()
                .collect(Collectors.groupingBy(TelemetryEvent::name, Collectors.summingInt(e -> 1)))
                .entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(10)
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (a, b) -> a, LinkedHashMap::new));

        return new TelemetryStats(
                snapshot.size(),
                toolUses.size(),
                apiCalls.size(),
                commands.size(),
                errors.size(),
                totalInputTokens.get(),
                totalOutputTokens.get(),
                totalCacheReadTokens.get(),
                totalCacheCreateTokens.get(),
                totalCostCents.get() / 1_000_000.0,
                avgToolDuration,
                sessionDuration.getSeconds(),
                topTools
        );
    }

    /** Flush events to persistent storage */
    public void flush() {
        if (storageDir == null || events.isEmpty()) return;
        try {
            Files.createDirectories(storageDir);
            Path file = storageDir.resolve("telemetry.jsonl");
            List<TelemetryEvent> entries = new ArrayList<>();
            TelemetryEvent e;
            while ((e = events.poll()) != null) {
                entries.add(e);
            }
            StringBuilder sb = new StringBuilder();
            for (TelemetryEvent entry : entries) {
                sb.append(mapper.writeValueAsString(entry)).append("\n");
            }
            Files.writeString(file, sb.toString(), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ex) {
            log.debug("Telemetry flush failed: {}", ex.getMessage());
        }
    }

    // --- Data types ---

    public record TelemetryEvent(
            @JsonProperty("type") String type,
            @JsonProperty("name") String name,
            @JsonProperty("durationMs") long durationMs,
            @JsonProperty("success") boolean success,
            @JsonProperty("inputTokens") long inputTokens,
            @JsonProperty("outputTokens") long outputTokens,
            @JsonProperty("cacheReadTokens") long cacheReadTokens,
            @JsonProperty("cacheCreateTokens") long cacheCreateTokens,
            @JsonProperty("errorMessage") String errorMessage,
            @JsonProperty("timestamp") String timestamp
    ) {}

    public record TelemetryStats(
            int totalEvents,
            int toolUseCount,
            int apiCallCount,
            int commandCount,
            int errorCount,
            long totalInputTokens,
            long totalOutputTokens,
            long totalCacheReadTokens,
            long totalCacheCreateTokens,
            double totalCostUsd,
            long avgToolDurationMs,
            long sessionDurationSeconds,
            Map<String, Integer> topTools
    ) {}
}
