package com.anthropic.claudecode.engine.prompt;

import com.anthropic.claudecode.utils.config.ClaudeMdParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * SystemPromptBuilder - constructs system prompts from configuration.
 * Merges base system prompt with CLAUDE.md project instructions,
 * tool descriptions, and permission rules.
 */
public class SystemPromptBuilder {
    private static final Logger log = LoggerFactory.getLogger(SystemPromptBuilder.class);

    public static final String BASE_PROMPT = """
            You are Claude, an AI assistant by Anthropic, operating as a coding agent in the user's terminal.
            You help with software engineering tasks: writing code, debugging, refactoring, explaining code, running tests, and more.

            Key behaviors:
            - Always read files before modifying them
            - Use tools to gather information before making changes
            - Be concise in responses
            - Follow existing code patterns and style
            - Run tests after making changes when possible
            - Never commit changes unless explicitly asked""";

    private final String model;
    private final ClaudeMdParser.ClaudeMdConfig claudeMdConfig;
    private final String customInstructions;

    public SystemPromptBuilder(String model, ClaudeMdParser.ClaudeMdConfig claudeMdConfig, String customInstructions) {
        this.model = model != null ? model : "claude-sonnet-4-20250514";
        this.claudeMdConfig = claudeMdConfig;
        this.customInstructions = customInstructions;
    }

    public SystemPromptBuilder() { this(null, null, null); }

    public String build() {
        List<String> parts = new ArrayList<>();
        parts.add(BASE_PROMPT);

        if (claudeMdConfig != null && !claudeMdConfig.sections().isEmpty()) {
            parts.add("\n# Project Instructions");
            for (var section : claudeMdConfig.sections()) {
                parts.add("## From " + section.sourcePath());
                parts.add(section.content());
            }
        }

        if (customInstructions != null) {
            parts.add("\n# Custom Instructions");
            parts.add(customInstructions);
        }

        parts.add(buildEnvironmentSection());

        String prompt = String.join("\n\n", parts);
        log.debug("System prompt built: {} chars", prompt.length());
        return prompt;
    }

    private String buildEnvironmentSection() {
        return """

                # Environment
                - Platform: %s %s
                - Working directory: %s
                - Home: %s
                - Model: %s
                - Today: %s
                """.formatted(
                System.getProperty("os.name"), System.getProperty("os.arch"),
                System.getProperty("user.dir"), System.getProperty("user.home"),
                model, LocalDate.now());
    }
}
