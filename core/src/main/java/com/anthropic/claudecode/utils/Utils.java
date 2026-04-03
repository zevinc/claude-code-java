package com.anthropic.claudecode.utils;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * General utility classes (replaces Kotlin Utils.kt)
 * 通用工具类
 */
public final class Utils {
    private Utils() {}

    // ═══════════════════════════════════════════════════════
    // EnvUtils - Environment variable utilities
    // ═══════════════════════════════════════════════════════

    public static final class EnvUtils {
        private EnvUtils() {}

        private static final java.util.Set<String> TRUTHY = java.util.Set.of("1", "true", "yes", "on");
        private static final java.util.Set<String> FALSY = java.util.Set.of("0", "false", "no", "off");

        public static boolean isEnvTruthy(String name) {
            String val = System.getenv(name);
            return val != null && TRUTHY.contains(val.toLowerCase(Locale.ROOT));
        }

        public static boolean isEnvFalsy(String name) {
            String val = System.getenv(name);
            return val != null && FALSY.contains(val.toLowerCase(Locale.ROOT));
        }

        public static String getCwd() {
            return System.getProperty("user.dir");
        }

        public static String getHome() {
            return System.getProperty("user.home");
        }

        public static String getPlatform() {
            String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
            if (os.contains("win")) return "win32";
            if (os.contains("mac") || os.contains("darwin")) return "darwin";
            return "linux";
        }

        public static String getArch() {
            String arch = System.getProperty("os.arch", "");
            return arch.contains("aarch64") || arch.contains("arm64") ? "arm64" : "x64";
        }

        public static boolean isCI() {
            return isEnvTruthy("CI") || isEnvTruthy("CONTINUOUS_INTEGRATION");
        }

        public static boolean supportsColor() {
            return !isEnvTruthy("NO_COLOR") && !isCI();
        }

        public static boolean supportsSuspend() {
            return !"win32".equals(getPlatform());
        }
    }

    // ═══════════════════════════════════════════════════════
    // DebugUtils - Debug logging utilities
    // ═══════════════════════════════════════════════════════

    public static final class DebugUtils {
        private DebugUtils() {}
        private static final Logger log = LoggerFactory.getLogger(DebugUtils.class);

        public static void logForDebugging(String message) {
            log.debug(message);
        }

        public static void logForDebugging(String message, Object... args) {
            log.debug(message, args);
        }
    }

    // ═══════════════════════════════════════════════════════
    // ErrorUtils - Error conversion utilities
    // ═══════════════════════════════════════════════════════

    public static final class ErrorUtils {
        private ErrorUtils() {}
        private static final Logger log = LoggerFactory.getLogger(ErrorUtils.class);

        public static Exception toError(Object value) {
            if (value instanceof Exception e) return e;
            return new RuntimeException(String.valueOf(value));
        }

        public static void logError(String context, Throwable e) {
            log.error("{}: {}", context, e.getMessage(), e);
        }
    }

    // ═══════════════════════════════════════════════════════
    // StringUtils - String manipulation utilities
    // ═══════════════════════════════════════════════════════

    public static final class StringUtils {
        private StringUtils() {}

        private static final Pattern ANSI_PATTERN = Pattern.compile("\\u001B\\[[;\\d]*m");

        public static String truncate(String s, int maxLength) {
            if (s == null || s.length() <= maxLength) return s;
            return s.substring(0, maxLength) + "...(truncated)";
        }

        public static String stripAnsi(String s) {
            if (s == null) return null;
            return ANSI_PATTERN.matcher(s).replaceAll("");
        }
    }

    // ═══════════════════════════════════════════════════════
    // PathUtils - Path resolution utilities
    // ═══════════════════════════════════════════════════════

    public static final class PathUtils {
        private PathUtils() {}

        public static Path resolveFromProjectRoot(String projectRoot, String relativePath) {
            return Path.of(projectRoot).resolve(relativePath).normalize();
        }

        public static boolean isWithinRoot(String root, String path) {
            Path rootPath = Path.of(root).toAbsolutePath().normalize();
            Path targetPath = Path.of(path).toAbsolutePath().normalize();
            return targetPath.startsWith(rootPath);
        }
    }
}
