package com.anthropic.claudecode.services.auth;

import com.anthropic.claudecode.config.Config;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Auth service - manages API key retrieval from multiple sources
 * 认证服务 - 从多个来源管理 API 密钥获取
 */
public class AuthService {
    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    /**
     * Get API key from environment, config, or prompt user
     */
    public static String getApiKey() {
        // 1. Environment variable
        String envKey = System.getenv("ANTHROPIC_API_KEY");
        if (envKey != null && !envKey.isBlank()) {
            log.debug("Using API key from ANTHROPIC_API_KEY environment variable");
            return envKey;
        }

        // 2. Config file (~/.claude/.credentials.json)
        Path credentialsPath = Config.getGlobalConfigDir().resolve(".credentials.json");
        if (Files.exists(credentialsPath)) {
            try {
                com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
                var node = mapper.readTree(credentialsPath.toFile());
                if (node.has("apiKey") && !node.get("apiKey").asText().isBlank()) {
                    log.debug("Using API key from credentials file");
                    return node.get("apiKey").asText();
                }
            } catch (Exception e) {
                log.warn("Failed to read credentials file: {}", e.getMessage());
            }
        }

        // 3. Global config
        var globalConfig = Config.loadGlobalConfig();
        if (globalConfig.apiKey() != null && !globalConfig.apiKey().isBlank()) {
            log.debug("Using API key from global config");
            return globalConfig.apiKey();
        }

        log.warn("No API key found. Set ANTHROPIC_API_KEY environment variable.");
        return "";
    }

    /**
     * Check if an API key is available
     */
    public static boolean hasApiKey() {
        return !getApiKey().isBlank();
    }

    /**
     * Save API key to credentials file
     */
    public static void saveApiKey(String apiKey) {
        try {
            Path credDir = Config.getGlobalConfigDir();
            Files.createDirectories(credDir);
            Path credPath = credDir.resolve(".credentials.json");
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            var node = mapper.createObjectNode();
            node.put("apiKey", apiKey);
            mapper.writerWithDefaultPrettyPrinter().writeValue(credPath.toFile(), node);
            log.info("API key saved to {}", credPath);
        } catch (Exception e) {
            log.error("Failed to save API key: {}", e.getMessage());
        }
    }
}
