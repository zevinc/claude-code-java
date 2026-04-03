package com.anthropic.claudecode.cli;

import com.anthropic.claudecode.services.doctor.DoctorService;
import com.anthropic.claudecode.services.init.InitService;
import com.anthropic.claudecode.utils.config.SettingsLoader;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

import java.util.concurrent.Callable;

/**
 * CLI subcommands: doctor, init, config.
 */
public final class SubCommands {
    private SubCommands() {}

    @Command(name = "doctor", description = "Check your environment for potential issues",
             mixinStandardHelpOptions = true)
    public static class DoctorCommand implements Callable<Integer> {
        @Override
        public Integer call() {
            System.out.println("Claude Code Doctor");
            System.out.println("==================");
            System.out.println();

            var doctor = new DoctorService();
            var report = doctor.runAll();

            for (var check : report.checks()) {
                String icon = switch (check.status()) {
                    case PASS -> "[OK]";
                    case WARN -> "[WARN]";
                    case FAIL -> "[FAIL]";
                };
                System.out.println(icon + " " + check.name() + ": " + check.detail());
            }

            System.out.println();
            if (report.healthy()) {
                System.out.println("All checks passed! Your environment is ready.");
            } else {
                System.out.println(report.failed() + " failures, " + report.warnings() + " warnings found.");
            }
            return 0;
        }
    }

    @Command(name = "init", description = "Initialize Claude Code in the current directory",
             mixinStandardHelpOptions = true)
    public static class InitCommand implements Callable<Integer> {
        @Option(names = {"-f", "--force"}, description = "Overwrite existing config")
        private boolean force;

        @Override
        public Integer call() {
            System.out.println("Initializing Claude Code...");

            String projectDir = System.getProperty("user.dir");
            var initService = new InitService();

            try {
                var result = initService.initProject(projectDir);
                for (String action : result.actions()) {
                    System.out.println("  " + action);
                }
                System.out.println();
                System.out.println("Claude Code initialized in: " + projectDir + "/.claude/");
                System.out.println("Edit CLAUDE.md to customize project instructions.");
                return 0;
            } catch (Exception e) {
                System.err.println("Error: " + e.getMessage());
                return 1;
            }
        }
    }

    @Command(name = "config", description = "View current configuration",
             mixinStandardHelpOptions = true)
    public static class ConfigCommand implements Callable<Integer> {
        @Parameters(index = "0", description = "Configuration key to view", arity = "0..1")
        private String key;

        @Override
        public Integer call() {
            String projectDir = System.getProperty("user.dir");
            var settings = SettingsLoader.load(projectDir);

            if (key != null) {
                String value = switch (key) {
                    case "mode" -> settings.mode() != null ? settings.mode() : "default";
                    case "model" -> settings.model() != null ? settings.model() : "claude-sonnet-4-20250514";
                    case "theme" -> settings.theme() != null ? settings.theme() : "default";
                    case "allowRules" -> settings.allowRules().isEmpty() ? "(none)" : String.join(", ", settings.allowRules());
                    case "denyRules" -> settings.denyRules().isEmpty() ? "(none)" : String.join(", ", settings.denyRules());
                    default -> "Unknown key: " + key;
                };
                System.out.println(key + " = " + value);
            } else {
                System.out.println("Claude Code Configuration");
                System.out.println("=========================");
                System.out.println("  mode:      " + (settings.mode() != null ? settings.mode() : "default"));
                System.out.println("  model:     " + (settings.model() != null ? settings.model() : "claude-sonnet-4-20250514"));
                System.out.println("  theme:     " + (settings.theme() != null ? settings.theme() : "default"));
                System.out.println("  allowRules (" + settings.allowRules().size() + "):");
                for (String rule : settings.allowRules()) System.out.println("    - " + rule);
                System.out.println("  denyRules (" + settings.denyRules().size() + "):");
                for (String rule : settings.denyRules()) System.out.println("    - " + rule);
                System.out.println("  hooks (" + settings.hooks().size() + ")");
                System.out.println();
                System.out.println("Sources: ~/.claude/settings.json, .claude/settings.json, .claude/settings.local.json");
            }
            return 0;
        }
    }
}
