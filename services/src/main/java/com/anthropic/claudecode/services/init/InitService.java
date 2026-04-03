package com.anthropic.claudecode.services.init;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * InitService - initializes project configuration.
 * Creates .claude/ directory with default settings, CLAUDE.md template, and .gitignore entries.
 */
public final class InitService {
    private static final Logger log = LoggerFactory.getLogger(InitService.class);

    public static final String DEFAULT_SETTINGS = """
            {
              "permissions": {
                "allow": [],
                "deny": []
              },
              "hooks": {}
            }
            """;

    public static final String DEFAULT_LOCAL_SETTINGS = """
            {
              "permissions": {
                "allow": []
              }
            }
            """;

    public static final String DEFAULT_CLAUDE_MD = """
            # Project Instructions
            
            <!-- Add project-specific instructions for Claude here -->
            
            ## Build & Test
            - Build: `./gradlew build`
            - Test: `./gradlew test`
            - Lint: `./gradlew check`
            
            ## Code Style
            - Follow existing patterns in the codebase
            - Add tests for new features
            """;

    private static final List<String> GITIGNORE_ENTRIES = List.of(
            ".claude/settings.local.json",
            ".claude/todos.json"
    );

    /**
     * Initialize project configuration in the given directory
     */
    public InitResult initProject(String projectDir) {
        List<String> actions = new ArrayList<>();
        Path claudeDir = Path.of(projectDir, ".claude");

        // Create .claude directory
        if (!Files.exists(claudeDir)) {
            try {
                Files.createDirectories(claudeDir);
                actions.add("Created .claude/ directory");
            } catch (IOException e) {
                log.error("Failed to create .claude/ directory: {}", e.getMessage());
            }
        } else {
            actions.add(".claude/ directory already exists");
        }

        // Create default settings.json
        Path settingsFile = claudeDir.resolve("settings.json");
        if (!Files.exists(settingsFile)) {
            writeFile(settingsFile, DEFAULT_SETTINGS);
            actions.add("Created .claude/settings.json");
        }

        // Create settings.local.json (gitignored)
        Path localSettingsFile = claudeDir.resolve("settings.local.json");
        if (!Files.exists(localSettingsFile)) {
            writeFile(localSettingsFile, DEFAULT_LOCAL_SETTINGS);
            actions.add("Created .claude/settings.local.json");
        }

        // Create CLAUDE.md template
        Path claudeMdFile = Path.of(projectDir, "CLAUDE.md");
        if (!Files.exists(claudeMdFile)) {
            writeFile(claudeMdFile, DEFAULT_CLAUDE_MD);
            actions.add("Created CLAUDE.md");
        }

        // Update .gitignore
        Path gitignoreFile = Path.of(projectDir, ".gitignore");
        if (updateGitignore(gitignoreFile)) {
            actions.add("Updated .gitignore with Claude-specific entries");
        }

        log.info("Project initialized: {} actions", actions.size());
        return new InitResult(List.copyOf(actions), projectDir);
    }

    /** Initialize in current working directory */
    public InitResult initProject() {
        return initProject(System.getProperty("user.dir"));
    }

    private boolean updateGitignore(Path gitignoreFile) {
        try {
            Set<String> existing = Files.exists(gitignoreFile)
                    ? Files.readAllLines(gitignoreFile).stream().map(String::trim).collect(Collectors.toSet())
                    : Set.of();

            List<String> newEntries = GITIGNORE_ENTRIES.stream()
                    .filter(e -> !existing.contains(e))
                    .toList();

            if (newEntries.isEmpty()) return false;

            StringBuilder content = new StringBuilder();
            if (Files.exists(gitignoreFile)) {
                String existingContent = Files.readString(gitignoreFile);
                content.append(existingContent);
                if (!existingContent.endsWith("\n")) content.append("\n");
            }
            content.append("\n# Claude Code\n");
            for (String entry : newEntries) {
                content.append(entry).append("\n");
            }
            Files.writeString(gitignoreFile, content.toString());
            return true;
        } catch (IOException e) {
            log.warn("Failed to update .gitignore: {}", e.getMessage());
            return false;
        }
    }

    private void writeFile(Path path, String content) {
        try {
            Files.writeString(path, content);
        } catch (IOException e) {
            log.error("Failed to write {}: {}", path, e.getMessage());
        }
    }

    /**
     * Result of project initialization
     */
    public record InitResult(List<String> actions, String projectDir) {
        public String toDisplayString() {
            var sb = new StringBuilder();
            sb.append("Project initialized\n");
            for (String action : actions) {
                sb.append("  + ").append(action).append("\n");
            }
            return sb.toString();
        }
    }
}
