package com.anthropic.claudecode.nativeimg;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.util.List;

/**
 * NativeSupport - GraalVM native image support utilities.
 */
public final class NativeSupport {
    private static final Logger log = LoggerFactory.getLogger(NativeSupport.class);
    private NativeSupport() {}

    private static volatile Boolean cachedIsNative;

    public static boolean isNativeImage() {
        if (cachedIsNative == null) {
            cachedIsNative = System.getProperty("org.graalvm.nativeimage.imagecode") != null;
        }
        return cachedIsNative;
    }

    public static BuildInfo getBuildInfo() {
        return new BuildInfo(
                System.getProperty("claude.code.version", "0.1.0"),
                System.getProperty("claude.code.buildTime", "unknown"),
                System.getProperty("claude.code.gitCommit", "unknown"),
                isNativeImage(),
                isNativeImage() ? "native" : System.getProperty("java.version", "unknown"),
                System.getProperty("os.name") + " " + System.getProperty("os.arch")
        );
    }

    public static String getTempDir() {
        if (isNativeImage()) {
            File dir = new File(System.getProperty("java.io.tmpdir"), "claude-code-native");
            dir.mkdirs();
            return dir.getAbsolutePath();
        }
        return System.getProperty("java.io.tmpdir");
    }

    public static void configure() {
        if (!isNativeImage()) return;
        log.info("Running as native image, applying optimizations");
        System.setProperty("io.reactivex.rxjava3.scheduler.computation-threads", "2");
    }

    public static List<String> getReflectionClasses() {
        return List.of(
                "com.anthropic.claudecode.types.Message",
                "com.anthropic.claudecode.types.Message$User",
                "com.anthropic.claudecode.types.Message$Assistant",
                "com.anthropic.claudecode.types.Message$System",
                "com.anthropic.claudecode.types.ContentBlock",
                "com.anthropic.claudecode.types.ContentBlock$Text",
                "com.anthropic.claudecode.types.ContentBlock$Image",
                "com.anthropic.claudecode.types.ContentBlock$ToolUse",
                "com.anthropic.claudecode.types.ContentBlock$ToolResult",
                "com.anthropic.claudecode.services.api.ApiTypes$ApiMessage",
                "com.anthropic.claudecode.services.api.ApiTypes$MessageRequest",
                "com.anthropic.claudecode.services.api.ApiTypes$ApiTool",
                "com.anthropic.claudecode.utils.config.SettingsLoader$AppSettings",
                "com.anthropic.claudecode.utils.config.ClaudeMdParser$ClaudeMdConfig"
        );
    }

    public static List<String> getResourcePatterns() {
        return List.of("logback.xml", "version.properties", "META-INF/native-image/**");
    }

    public record BuildInfo(
        String version,
        String buildTime,
        String gitCommit,
        boolean isNative,
        String jvmVersion,
        String platform
    ) {
        public String toDisplayString() {
            return """
                    Claude Code Java v%s
                      Build: %s
                      Commit: %s
                      Runtime: %s
                      Platform: %s
                    """.formatted(version, buildTime, gitCommit,
                    isNative ? "Native" : "JVM " + jvmVersion, platform);
        }
    }
}
