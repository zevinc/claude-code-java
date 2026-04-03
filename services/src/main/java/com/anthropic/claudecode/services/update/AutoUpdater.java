package com.anthropic.claudecode.services.update;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AutoUpdater - checks for new versions.
 * Checks a version endpoint periodically and notifies the user
 * if a newer version is available. Caches check results for 24 hours.
 */
public final class AutoUpdater {
    private static final Logger log = LoggerFactory.getLogger(AutoUpdater.class);
    private static final String CURRENT_VERSION = "0.1.0";
    private static final long CHECK_INTERVAL_HOURS = 24L;
    private static final Pattern TAG_PATTERN = Pattern.compile("\"tag_name\"\\s*:\\s*\"([^\"]+)\"");

    private final String currentVersion;
    private final Path cacheDir;
    private final ObjectMapper mapper = new ObjectMapper();

    public AutoUpdater() {
        this(CURRENT_VERSION, defaultCacheDir());
    }

    public AutoUpdater(String currentVersion, Path cacheDir) {
        this.currentVersion = currentVersion;
        this.cacheDir = cacheDir;
    }

    /** Check for updates if enough time has passed since last check */
    public UpdateCheckResult checkForUpdates() {
        UpdateCache cached = loadCache();
        if (cached != null && !isStale(cached.checkedAt())) {
            if (isNewer(cached.latestVersion(), currentVersion)) {
                return new UpdateCheckResult(true, currentVersion, cached.latestVersion(), true, null);
            }
            return new UpdateCheckResult(false, currentVersion, "", true, null);
        }

        try {
            String latestVersion = fetchLatestVersion();
            saveCache(new UpdateCache(latestVersion, Instant.now().toString()));

            if (isNewer(latestVersion, currentVersion)) {
                return new UpdateCheckResult(true, currentVersion, latestVersion, false, null);
            }
            return new UpdateCheckResult(false, currentVersion, "", false, null);
        } catch (Exception e) {
            log.debug("Update check failed: {}", e.getMessage());
            return new UpdateCheckResult(false, currentVersion, "", false, e.getMessage());
        }
    }

    /** Compare semantic versions */
    public boolean isNewer(String latest, String current) {
        int[] latestParts = parseVersion(latest);
        int[] currentParts = parseVersion(current);
        int len = Math.max(latestParts.length, currentParts.length);
        for (int i = 0; i < len; i++) {
            int l = i < latestParts.length ? latestParts[i] : 0;
            int c = i < currentParts.length ? currentParts[i] : 0;
            if (l > c) return true;
            if (l < c) return false;
        }
        return false;
    }

    private int[] parseVersion(String version) {
        String v = version.startsWith("v") ? version.substring(1) : version;
        String[] parts = v.split("\\.");
        int[] result = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            try {
                result[i] = Integer.parseInt(parts[i]);
            } catch (NumberFormatException e) {
                result[i] = 0;
            }
        }
        return result;
    }

    private String fetchLatestVersion() {
        String endpoint = System.getenv("CLAUDE_VERSION_CHECK_URL");
        if (endpoint == null || endpoint.isBlank()) {
            endpoint = "https://api.github.com/repos/anthropics/claude-code/releases/latest";
        }

        try {
            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .build();
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(10))
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() == 200) {
                Matcher m = TAG_PATTERN.matcher(response.body());
                if (m.find()) {
                    return m.group(1);
                }
            } else {
                log.debug("Version check returned status {}", response.statusCode());
            }
        } catch (Exception e) {
            log.debug("Version check HTTP failed: {}", e.getMessage());
        }
        return currentVersion;
    }

    private UpdateCache loadCache() {
        Path cacheFile = cacheDir.resolve("update_cache.json");
        if (!Files.exists(cacheFile)) return null;
        try {
            return mapper.readValue(cacheFile.toFile(), UpdateCache.class);
        } catch (Exception e) {
            return null;
        }
    }

    private void saveCache(UpdateCache cache) {
        try {
            Files.createDirectories(cacheDir);
            Path cacheFile = cacheDir.resolve("update_cache.json");
            mapper.writeValue(cacheFile.toFile(), cache);
        } catch (Exception e) {
            log.debug("Failed to save update cache: {}", e.getMessage());
        }
    }

    private boolean isStale(String checkedAt) {
        try {
            Instant checked = Instant.parse(checkedAt);
            return checked.plus(CHECK_INTERVAL_HOURS, ChronoUnit.HOURS).isBefore(Instant.now());
        } catch (Exception e) {
            return true;
        }
    }

    public static Path defaultCacheDir() {
        String configDir = System.getenv("CLAUDE_CONFIG_DIR");
        if (configDir == null || configDir.isBlank()) {
            configDir = System.getProperty("user.home") + "/.claude";
        }
        return Path.of(configDir, "cache");
    }

    // --- Data types ---

    public record UpdateCache(
            @JsonProperty("latestVersion") String latestVersion,
            @JsonProperty("checkedAt") String checkedAt
    ) {}

    public record UpdateCheckResult(
            boolean updateAvailable,
            String currentVersion,
            String latestVersion,
            boolean fromCache,
            String error
    ) {}
}
