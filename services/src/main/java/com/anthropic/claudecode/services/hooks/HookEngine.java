package com.anthropic.claudecode.services.hooks;

import com.anthropic.claudecode.types.Hooks;
import com.anthropic.claudecode.types.Hooks.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.schedulers.Schedulers;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Hook engine - executes pre/post hooks as shell commands
 * 钩子引擎 - 以 shell 命令形式执行前/后钩子
 */
public class HookEngine {
    private static final Logger log = LoggerFactory.getLogger(HookEngine.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final long DEFAULT_TIMEOUT_MS = 30_000;

    private final Map<String, List<HookDefinition>> hooks;
    private final String workingDirectory;

    public record HookDefinition(String command, Long timeoutMs, String matcher) {}

    public HookEngine(Map<String, List<HookDefinition>> hooks, String workingDirectory) {
        this.hooks = hooks;
        this.workingDirectory = workingDirectory;
    }

    /**
     * Execute hooks for a given event
     */
    public Single<AggregatedHookResult> execute(HookEvent event, Map<String, Object> context) {
        return Single.<AggregatedHookResult>fromCallable(() -> {
            List<HookDefinition> eventHooks = hooks.getOrDefault(event.name(), List.of());
            if (eventHooks.isEmpty()) {
                return AggregatedHookResult.empty();
            }

            List<HookResult> results = new ArrayList<>();
            HookOutcome overallOutcome = HookOutcome.SUCCESS;

            for (HookDefinition hook : eventHooks) {
                HookResult result = executeHook(hook, context);
                results.add(result);

                if (result.outcome() == HookOutcome.BLOCKING) {
                    overallOutcome = HookOutcome.BLOCKING;
                    break;
                } else if (result.outcome() == HookOutcome.NON_BLOCKING_ERROR
                           && overallOutcome == HookOutcome.SUCCESS) {
                    overallOutcome = HookOutcome.NON_BLOCKING_ERROR;
                }
            }

            String combinedMessage = results.stream()
                .map(HookResult::message)
                .filter(m -> m != null && !m.isBlank())
                .reduce((a, b) -> a + "\n" + b)
                .orElse(null);

            String combinedSystem = results.stream()
                .map(HookResult::systemMessage)
                .filter(m -> m != null && !m.isBlank())
                .reduce((a, b) -> a + "\n" + b)
                .orElse(null);

            return new AggregatedHookResult(results, overallOutcome, combinedMessage, combinedSystem);
        }).subscribeOn(Schedulers.io());
    }

    private HookResult executeHook(HookDefinition hook, Map<String, Object> context) {
        try {
            long timeout = hook.timeoutMs() != null ? hook.timeoutMs() : DEFAULT_TIMEOUT_MS;
            String contextJson = MAPPER.writeValueAsString(context);

            ProcessBuilder pb = new ProcessBuilder("sh", "-c", hook.command());
            pb.directory(Path.of(workingDirectory).toFile());
            pb.environment().put("CLAUDE_HOOK_CONTEXT", contextJson);
            pb.redirectErrorStream(true);

            Process process = pb.start();
            StringBuilder output = new StringBuilder();
            try (var reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    output.append(line).append("\n");
                }
            }

            boolean finished = process.waitFor(timeout, TimeUnit.MILLISECONDS);
            if (!finished) {
                process.destroyForcibly();
                return new HookResult(
                    "Hook timed out after " + timeout + "ms", null, null,
                    HookOutcome.NON_BLOCKING_ERROR, null, null, null, null);
            }

            int exitCode = process.exitValue();
            String outputStr = output.toString().trim();

            if (exitCode == 0) {
                // Try to parse output as JSON hook result
                try {
                    if (!outputStr.isEmpty() && outputStr.startsWith("{")) {
                        return MAPPER.readValue(outputStr, HookResult.class);
                    }
                } catch (Exception ignored) {}
                return HookResult.success();
            } else if (exitCode == 2) {
                return HookResult.blocking(outputStr.isEmpty() ? "Hook blocked execution" : outputStr);
            } else {
                return new HookResult(
                    outputStr, null, "Exit code: " + exitCode,
                    HookOutcome.NON_BLOCKING_ERROR, null, null, null, null);
            }
        } catch (Exception e) {
            log.error("Hook execution failed: {}", e.getMessage());
            return new HookResult(
                null, null, e.getMessage(),
                HookOutcome.NON_BLOCKING_ERROR, null, null, null, null);
        }
    }
}
