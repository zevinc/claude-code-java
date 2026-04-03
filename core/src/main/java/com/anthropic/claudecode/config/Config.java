package com.anthropic.claudecode.config;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Configuration classes and loader
 * 配置类和加载器
 */
public final class Config {
    private Config() {}

    private static final Logger log = LoggerFactory.getLogger(Config.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    // ─── Configuration records ──────────────────────────────

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record GlobalConfig(
        @JsonProperty("apiKey") String apiKey,
        @JsonProperty("model") String model,
        @JsonProperty("permissions") Map<String, Object> permissions,
        @JsonProperty("theme") String theme,
        @JsonProperty("verbose") boolean verbose,
        @JsonProperty("outputStyle") String outputStyle,
        @JsonProperty("preferredNotifChannel") String preferredNotifChannel,
        @JsonProperty("hasCompletedOnboarding") boolean hasCompletedOnboarding
    ) {
        public GlobalConfig() {
            this(null, null, null, null, false, null, null, false);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ProjectConfig(
        @JsonProperty("model") String model,
        @JsonProperty("permissions") ProjectPermissions permissions,
        @JsonProperty("systemPrompt") String systemPrompt,
        @JsonProperty("maxSessionCostUsd") Double maxSessionCostUsd
    ) {
        public ProjectConfig() {
            this(null, null, null, null);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ProjectPermissions(
        @JsonProperty("allow") List<String> allow,
        @JsonProperty("deny") List<String> deny,
        @JsonProperty("ask") List<String> ask
    ) {
        public ProjectPermissions() {
            this(List.of(), List.of(), List.of());
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ModelUsage(
        @JsonProperty("inputTokens") long inputTokens,
        @JsonProperty("outputTokens") long outputTokens,
        @JsonProperty("cacheReadTokens") long cacheReadTokens,
        @JsonProperty("cacheCreateTokens") long cacheCreateTokens
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SettingsJson(
        @JsonProperty("permissions") Map<String, Object> permissions,
        @JsonProperty("model") String model,
        @JsonProperty("theme") String theme,
        @JsonProperty("verbose") boolean verbose
    ) {
        public SettingsJson() {
            this(null, null, null, false);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ModelSetting(
        @JsonProperty("model") String model,
        @JsonProperty("baseUrl") String baseUrl,
        @JsonProperty("maxOutputTokens") Integer maxOutputTokens
    ) {}

    // ─── ConfigLoader ───────────────────────────────────────

    public static final String CONFIG_DIR_NAME = ".claude";
    public static final String CLAUDE_MD = "CLAUDE.md";
    public static final String CLAUDE_LOCAL_MD = "CLAUDE.local.md";
    public static final String SETTINGS_FILE = "settings.json";
    public static final String DEFAULT_MODEL = "claude-sonnet-4-20250514";

    /**
     * Get the global config directory path (~/.claude)
     */
    public static Path getGlobalConfigDir() {
        return Path.of(System.getProperty("user.home"), CONFIG_DIR_NAME);
    }

    /**
     * Get the global CLAUDE.md path
     */
    public static Path getGlobalClaudeMdPath() {
        return getGlobalConfigDir().resolve(CLAUDE_MD);
    }

    /**
     * Get the global settings.json path
     */
    public static Path getGlobalSettingsPath() {
        return getGlobalConfigDir().resolve(SETTINGS_FILE);
    }

    /**
     * Load global configuration from settings.json
     */
    public static GlobalConfig loadGlobalConfig() {
        Path settingsPath = getGlobalSettingsPath();
        if (!Files.exists(settingsPath)) {
            return new GlobalConfig();
        }
        try {
            return MAPPER.readValue(settingsPath.toFile(), GlobalConfig.class);
        } catch (IOException e) {
            log.warn("Failed to load global config: {}", e.getMessage());
            return new GlobalConfig();
        }
    }

    /**
     * Load project configuration from .claude/settings.json in project root
     */
    public static ProjectConfig loadProjectConfig(String projectRoot) {
        Path settingsPath = Path.of(projectRoot, CONFIG_DIR_NAME, SETTINGS_FILE);
        if (!Files.exists(settingsPath)) {
            return new ProjectConfig();
        }
        try {
            return MAPPER.readValue(settingsPath.toFile(), ProjectConfig.class);
        } catch (IOException e) {
            log.warn("Failed to load project config: {}", e.getMessage());
            return new ProjectConfig();
        }
    }
}
