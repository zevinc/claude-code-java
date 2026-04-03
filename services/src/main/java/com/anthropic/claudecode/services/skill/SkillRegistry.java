package com.anthropic.claudecode.services.skill;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;

/**
 * SkillRegistry - manages skill definitions and execution.
 * Loads pre-defined workflows from SKILL.md files.
 */
public final class SkillRegistry {
    private static final Logger log = LoggerFactory.getLogger(SkillRegistry.class);

    private final Map<String, SkillDefinition> skills = new LinkedHashMap<>();

    /** Register a skill */
    public void register(SkillDefinition skill) {
        skills.put(skill.name(), skill);
        for (String alias : skill.aliases()) {
            skills.put(alias, skill);
        }
        log.debug("Registered skill: {}", skill.name());
    }

    /** Look up a skill by name or alias */
    public Optional<SkillDefinition> get(String name) {
        return Optional.ofNullable(skills.get(name));
    }

    /** Check if skill exists */
    public boolean has(String name) {
        return skills.containsKey(name);
    }

    /** Get all unique skills */
    public List<SkillDefinition> getAll() {
        return skills.values().stream()
                .collect(Collectors.toMap(SkillDefinition::name, s -> s, (a, b) -> a, LinkedHashMap::new))
                .values().stream().toList();
    }

    /** Load skills from a directory of SKILL.md files */
    public void loadFromDirectory(String dir) {
        Path directory = Path.of(dir);
        if (!Files.isDirectory(directory)) return;

        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory)) {
            for (Path skillDir : stream) {
                if (!Files.isDirectory(skillDir)) continue;
                Path skillMd = skillDir.resolve("SKILL.md");
                if (Files.exists(skillMd)) {
                    try {
                        String content = Files.readString(skillMd);
                        SkillDefinition definition = parseSkillMd(
                                skillDir.getFileName().toString(), content, skillDir.toAbsolutePath().toString());
                        register(definition);
                    } catch (Exception e) {
                        log.warn("Failed to load skill from {}: {}", skillDir.getFileName(), e.getMessage());
                    }
                }
            }
        } catch (IOException e) {
            log.warn("Failed to scan skill directory {}: {}", dir, e.getMessage());
        }
        log.info("Loaded {} skills from {}", getAll().size(), dir);
    }

    /** Parse a SKILL.md file into a SkillDefinition */
    private SkillDefinition parseSkillMd(String name, String content, String basePath) {
        String[] lines = content.split("\n");
        String description = "";
        List<String> aliases = new ArrayList<>();
        String location = "built-in";

        String section = "";
        List<String> instructionLines = new ArrayList<>();

        for (String line : lines) {
            if (line.startsWith("# ")) {
                // title, skip
            } else if (line.startsWith("## Description") || line.startsWith("## description")) {
                section = "description";
            } else if (line.startsWith("## Instructions") || line.startsWith("## instructions")) {
                section = "instructions";
            } else if (line.startsWith("## Aliases") || line.startsWith("## aliases")) {
                section = "aliases";
            } else if (line.startsWith("## ")) {
                section = "other";
            } else {
                switch (section) {
                    case "description" -> {
                        if (!line.isBlank()) description = line.trim();
                    }
                    case "instructions" -> instructionLines.add(line);
                    case "aliases" -> {
                        String trimmed = line.trim();
                        if (trimmed.startsWith("-")) {
                            aliases.add(trimmed.substring(1).trim());
                        }
                    }
                    default -> { /* skip */ }
                }
            }
        }

        String instructions = String.join("\n", instructionLines).trim();
        return new SkillDefinition(name, description, instructions, List.copyOf(aliases), basePath, location);
    }

    /** Create registry with default skill paths */
    public static SkillRegistry createDefault() {
        SkillRegistry registry = new SkillRegistry();

        // Load from user skill directory
        String userSkillDir = System.getenv("CLAUDE_SKILLS_DIR");
        if (userSkillDir == null || userSkillDir.isBlank()) {
            userSkillDir = System.getProperty("user.home") + "/.qoder/skills";
        }
        registry.loadFromDirectory(userSkillDir);

        // Load from project skill directory
        String projectSkillDir = System.getProperty("user.dir") + "/.claude/skills";
        registry.loadFromDirectory(projectSkillDir);

        return registry;
    }

    /**
     * Skill definition loaded from SKILL.md
     */
    public record SkillDefinition(
            @JsonProperty("name") String name,
            @JsonProperty("description") String description,
            @JsonProperty("instructions") String instructions,
            @JsonProperty("aliases") List<String> aliases,
            @JsonProperty("basePath") String basePath,
            @JsonProperty("location") String location
    ) {
        public SkillDefinition {
            if (aliases == null) aliases = List.of();
        }
    }
}
