package com.anthropic.claudecode.utils.config;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Settings loader - loads and merges settings from multiple sources
 * 设置加载器 - 从多个来源加载和合并设置
 */
public final class SettingsLoader {
    private SettingsLoader() {}

    private static final Logger log = LoggerFactory.getLogger(SettingsLoader.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    // ─── Types ──────────────────────────────────────────────

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AppSettings(
        @JsonProperty("mode") String mode,
        @JsonProperty("apiKey") String apiKey,
        @JsonProperty("model") String model,
        @JsonProperty("maxBudgetUsd") Double maxBudgetUsd,
        @JsonProperty("allowRules") List<String> allowRules,
        @JsonProperty("denyRules") List<String> denyRules,
        @JsonProperty("askRules") List<String> askRules,
        @JsonProperty("systemPrompt") String systemPrompt,
        @JsonProperty("theme") String theme,
        @JsonProperty("hooks") List<HookConfig> hooks,
        @JsonProperty("extra") Map<String, JsonNode> extra
    ) {
        public AppSettings() {
            this(null, null, null, null, List.of(), List.of(), List.of(), null, null, List.of(), Map.of());
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record HookConfig(
        @JsonProperty("type") String type,
        @JsonProperty("command") String command,
        @JsonProperty("timeout") Integer timeout
    ) {}

    // ─── Loading ────────────────────────────────────────────

    /**
     * Load settings from user/project/local sources
     */
    public static AppSettings load(String projectDir) {
        // Load user settings
        AppSettings userSettings = loadJsonSettings(
            Path.of(System.getProperty("user.home"), ".claude", "settings.json")
        );

        // Load project settings
        AppSettings projectSettings = loadJsonSettings(
            Path.of(projectDir, ".claude", "settings.json")
        );

        // Load local settings
        AppSettings localSettings = loadJsonSettings(
            Path.of(projectDir, ".claude", "settings.local.json")
        );

        return mergeSettings(userSettings, projectSettings, localSettings);
    }

    /**
     * Load settings JSON from file
     */
    static AppSettings loadJsonSettings(Path path) {
        if (!Files.exists(path)) {
            return new AppSettings();
        }
        try {
            return MAPPER.readValue(path.toFile(), AppSettings.class);
        } catch (IOException e) {
            log.warn("Failed to load settings from {}: {}", path, e.getMessage());
            return new AppSettings();
        }
    }

    /**
     * Merge multiple settings sources (later sources override earlier ones)
     */
    static AppSettings mergeSettings(AppSettings... sources) {
        String mode = null;
        String apiKey = null;
        String model = null;
        Double maxBudgetUsd = null;
        var allowRules = new java.util.ArrayList<String>();
        var denyRules = new java.util.ArrayList<String>();
        var askRules = new java.util.ArrayList<String>();
        String systemPrompt = null;
        String theme = null;
        var hooks = new java.util.ArrayList<HookConfig>();
        var extra = new java.util.HashMap<String, JsonNode>();

        for (AppSettings source : sources) {
            if (source.mode() != null) mode = source.mode();
            if (source.apiKey() != null) apiKey = source.apiKey();
            if (source.model() != null) model = source.model();
            if (source.maxBudgetUsd() != null) maxBudgetUsd = source.maxBudgetUsd();
            allowRules.addAll(source.allowRules());
            denyRules.addAll(source.denyRules());
            askRules.addAll(source.askRules());
            if (source.systemPrompt() != null) systemPrompt = source.systemPrompt();
            if (source.theme() != null) theme = source.theme();
            hooks.addAll(source.hooks());
            extra.putAll(source.extra());
        }

        return new AppSettings(mode, apiKey, model, maxBudgetUsd,
            List.copyOf(allowRules), List.copyOf(denyRules), List.copyOf(askRules),
            systemPrompt, theme, List.copyOf(hooks), Map.copyOf(extra));
    }
}
