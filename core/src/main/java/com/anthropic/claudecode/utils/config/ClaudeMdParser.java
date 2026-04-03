package com.anthropic.claudecode.utils.config;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * CLAUDE.md parser - loads and merges CLAUDE.md files from multiple locations
 * CLAUDE.md 解析器 - 从多个位置加载和合并 CLAUDE.md 文件
 */
public final class ClaudeMdParser {
    private ClaudeMdParser() {}

    private static final Logger log = LoggerFactory.getLogger(ClaudeMdParser.class);
    private static final Pattern FRONTMATTER_PATTERN = Pattern.compile("^---\\s*\\n(.*?)\\n---\\s*\\n", Pattern.DOTALL);
    private static final Pattern INCLUDE_PATTERN = Pattern.compile("@include\\s+(.+)");

    public enum ConfigLevel {
        GLOBAL, USER, PROJECT, LOCAL
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ClaudeMdFrontmatter(
        @JsonProperty("disabled") boolean disabled,
        @JsonProperty("globs") List<String> globs
    ) {
        public ClaudeMdFrontmatter() { this(false, null); }
    }

    public record ClaudeMdSection(
        String sourcePath,
        String content,
        ConfigLevel level,
        ClaudeMdFrontmatter frontmatter
    ) {}

    public record ClaudeMdConfig(
        String mergedContent,
        List<ClaudeMdSection> sections,
        List<String> resolvedIncludes
    ) {}

    /**
     * Load all CLAUDE.md files from multiple locations
     */
    public static ClaudeMdConfig loadAll(String projectDir) {
        List<ClaudeMdSection> sections = new ArrayList<>();
        List<String> resolvedIncludes = new ArrayList<>();

        // 1. Global: ~/.claude/CLAUDE.md
        String home = System.getProperty("user.home");
        loadSection(Path.of(home, ".claude", "CLAUDE.md").toString(), ConfigLevel.GLOBAL)
            .ifPresent(sections::add);

        // 2. Project: ./CLAUDE.md
        loadSection(Path.of(projectDir, "CLAUDE.md").toString(), ConfigLevel.PROJECT)
            .ifPresent(sections::add);

        // 3. Project .claude dir: ./.claude/CLAUDE.md
        loadSection(Path.of(projectDir, ".claude", "CLAUDE.md").toString(), ConfigLevel.PROJECT)
            .ifPresent(sections::add);

        // 4. Rules dir: ./.claude/rules/*.md
        Path rulesDir = Path.of(projectDir, ".claude", "rules");
        if (Files.isDirectory(rulesDir)) {
            try (var stream = Files.list(rulesDir)) {
                stream.filter(f -> f.toString().endsWith(".md"))
                      .sorted(Comparator.comparing(Path::getFileName))
                      .forEach(f -> loadSection(f.toString(), ConfigLevel.PROJECT)
                          .ifPresent(sections::add));
            } catch (IOException e) {
                log.warn("Failed to list rules directory: {}", e.getMessage());
            }
        }

        // 5. Local: ./CLAUDE.local.md
        loadSection(Path.of(projectDir, "CLAUDE.local.md").toString(), ConfigLevel.LOCAL)
            .ifPresent(sections::add);

        // Merge all sections
        StringBuilder merged = new StringBuilder();
        for (ClaudeMdSection section : sections) {
            if (section.frontmatter() != null && section.frontmatter().disabled()) {
                continue;
            }
            if (!merged.isEmpty()) {
                merged.append("\n\n");
            }
            merged.append(section.content());
        }

        // Resolve includes
        String content = resolveIncludes(merged.toString(), projectDir, resolvedIncludes, new HashSet<>());

        return new ClaudeMdConfig(content, sections, resolvedIncludes);
    }

    /**
     * Load a single CLAUDE.md section from a file path
     */
    public static Optional<ClaudeMdSection> loadSection(String path, ConfigLevel level) {
        Path filePath = Path.of(path);
        if (!Files.exists(filePath) || !Files.isRegularFile(filePath)) {
            return Optional.empty();
        }
        try {
            String raw = Files.readString(filePath);
            ClaudeMdFrontmatter frontmatter = parseFrontmatter(raw);
            String content = removeFrontmatter(raw);
            return Optional.of(new ClaudeMdSection(path, content.trim(), level, frontmatter));
        } catch (IOException e) {
            log.warn("Failed to read CLAUDE.md at {}: {}", path, e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Parse YAML frontmatter from markdown content
     */
    static ClaudeMdFrontmatter parseFrontmatter(String content) {
        Matcher matcher = FRONTMATTER_PATTERN.matcher(content);
        if (!matcher.find()) {
            return new ClaudeMdFrontmatter();
        }
        String yaml = matcher.group(1);
        // Simple YAML parsing for known fields
        boolean disabled = yaml.contains("disabled: true") || yaml.contains("disabled:true");
        List<String> globs = null;
        if (yaml.contains("globs:")) {
            globs = new ArrayList<>();
            for (String line : yaml.split("\n")) {
                line = line.trim();
                if (line.startsWith("- ")) {
                    globs.add(line.substring(2).trim());
                }
            }
        }
        return new ClaudeMdFrontmatter(disabled, globs);
    }

    private static String removeFrontmatter(String content) {
        Matcher matcher = FRONTMATTER_PATTERN.matcher(content);
        if (matcher.find()) {
            return content.substring(matcher.end());
        }
        return content;
    }

    /**
     * Resolve @include directives with circular reference detection
     */
    static String resolveIncludes(String content, String baseDir, List<String> resolved, Set<String> visited) {
        StringBuilder result = new StringBuilder();
        for (String line : content.split("\n")) {
            Matcher matcher = INCLUDE_PATTERN.matcher(line.trim());
            if (matcher.matches()) {
                String includePath = matcher.group(1).trim();
                Path fullPath = Path.of(baseDir).resolve(includePath).normalize();
                String absPath = fullPath.toAbsolutePath().toString();
                if (visited.contains(absPath)) {
                    log.warn("Circular include detected: {}", absPath);
                    continue;
                }
                if (Files.exists(fullPath)) {
                    try {
                        visited.add(absPath);
                        resolved.add(absPath);
                        String included = Files.readString(fullPath);
                        String resolvedContent = resolveIncludes(included, fullPath.getParent().toString(), resolved, visited);
                        result.append(resolvedContent);
                    } catch (IOException e) {
                        log.warn("Failed to include {}: {}", absPath, e.getMessage());
                    }
                } else {
                    log.warn("Include file not found: {}", absPath);
                }
            } else {
                result.append(line);
            }
            result.append("\n");
        }
        return result.toString();
    }
}
