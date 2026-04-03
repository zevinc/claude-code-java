package com.anthropic.claudecode.services.doctor;

import com.anthropic.claudecode.config.Config;
import com.anthropic.claudecode.services.auth.AuthService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * DoctorService - performs environment health checks.
 * Checks: authentication, git, required tools, config files,
 * Node/Python runtimes, disk space, and network connectivity.
 */
public final class DoctorService {
    private static final Logger log = LoggerFactory.getLogger(DoctorService.class);

    /** Run all health checks */
    public DoctorReport runAll() {
        List<HealthCheck> checks = new ArrayList<>();

        checks.add(checkAuth());
        checks.add(checkGit());
        checks.add(checkConfigDir());
        checks.add(checkRipgrep());
        checks.add(checkNode());
        checks.add(checkPython());
        checks.add(checkDiskSpace());
        checks.add(checkNetwork());

        int passed = (int) checks.stream().filter(c -> c.status() == CheckStatus.PASS).count();
        int warnings = (int) checks.stream().filter(c -> c.status() == CheckStatus.WARN).count();
        int failed = (int) checks.stream().filter(c -> c.status() == CheckStatus.FAIL).count();

        return new DoctorReport(List.copyOf(checks), passed, warnings, failed, failed == 0);
    }

    private HealthCheck checkAuth() {
        if (AuthService.hasApiKey()) {
            return new HealthCheck("Authentication", CheckStatus.PASS, "API key found");
        } else {
            return new HealthCheck("Authentication", CheckStatus.FAIL,
                    "Not authenticated. Set ANTHROPIC_API_KEY or run login.");
        }
    }

    private HealthCheck checkGit() {
        return checkCommand("Git", "git", "--version");
    }

    private HealthCheck checkRipgrep() {
        HealthCheck result = checkCommand("Ripgrep", "rg", "--version");
        if (result.status() == CheckStatus.FAIL) {
            return new HealthCheck("Ripgrep", CheckStatus.WARN,
                    "ripgrep not found. Grep will fall back to system grep.");
        }
        return result;
    }

    private HealthCheck checkNode() {
        return checkCommand("Node.js", "node", "--version");
    }

    private HealthCheck checkPython() {
        HealthCheck py3 = checkCommand("Python", "python3", "--version");
        if (py3.status() == CheckStatus.PASS) return py3;
        return checkCommand("Python", "python", "--version");
    }

    private HealthCheck checkConfigDir() {
        Path configDir = Config.getGlobalConfigDir();
        if (Files.exists(configDir) && Files.isDirectory(configDir)) {
            return new HealthCheck("Config directory", CheckStatus.PASS, configDir.toString());
        } else {
            return new HealthCheck("Config directory", CheckStatus.WARN,
                    configDir + " does not exist. Will be created on first use.");
        }
    }

    private HealthCheck checkDiskSpace() {
        File cwd = new File(System.getProperty("user.dir"));
        double freeGB = cwd.getFreeSpace() / (1024.0 * 1024 * 1024);
        if (freeGB > 1.0) {
            return new HealthCheck("Disk space", CheckStatus.PASS, String.format("%.1f GB free", freeGB));
        } else {
            return new HealthCheck("Disk space", CheckStatus.WARN, String.format("Low disk space: %.2f GB", freeGB));
        }
    }

    private HealthCheck checkNetwork() {
        try {
            ProcessBuilder pb = new ProcessBuilder(
                    "curl", "-s", "-o", "/dev/null", "-w", "%{http_code}",
                    "--connect-timeout", "5", "https://api.anthropic.com");
            pb.redirectErrorStream(true);
            Process process = pb.start();
            String output = new String(process.getInputStream().readAllBytes()).trim();
            boolean completed = process.waitFor(10, TimeUnit.SECONDS);
            if (completed && (output.startsWith("2") || output.startsWith("4"))) {
                return new HealthCheck("Network", CheckStatus.PASS, "API reachable (HTTP " + output + ")");
            } else {
                return new HealthCheck("Network", CheckStatus.WARN, "API may be unreachable");
            }
        } catch (Exception e) {
            return new HealthCheck("Network", CheckStatus.WARN, "Could not check: " + e.getMessage());
        }
    }

    private HealthCheck checkCommand(String name, String cmd, String... args) {
        try {
            List<String> command = new ArrayList<>();
            command.add(cmd);
            command.addAll(List.of(args));
            ProcessBuilder pb = new ProcessBuilder(command);
            pb.redirectErrorStream(true);
            Process process = pb.start();
            String output = new String(process.getInputStream().readAllBytes()).trim();
            boolean completed = process.waitFor(5, TimeUnit.SECONDS);
            if (completed && process.exitValue() == 0) {
                String firstLine = output.lines().findFirst().orElse("OK");
                return new HealthCheck(name, CheckStatus.PASS, firstLine);
            } else {
                return new HealthCheck(name, CheckStatus.FAIL, cmd + " returned exit code " + process.exitValue());
            }
        } catch (Exception e) {
            return new HealthCheck(name, CheckStatus.FAIL, cmd + " not found");
        }
    }

    // --- Data types ---

    public enum CheckStatus { PASS, WARN, FAIL }

    public record HealthCheck(String name, CheckStatus status, String detail) {}

    public record DoctorReport(
            List<HealthCheck> checks,
            int passed,
            int warnings,
            int failed,
            boolean healthy
    ) {
        public String toDisplayString() {
            var sb = new StringBuilder();
            sb.append("Doctor Report\n");
            sb.append("=".repeat(40)).append("\n");
            for (HealthCheck check : checks) {
                String icon = switch (check.status()) {
                    case PASS -> "\u001b[32m[PASS]\u001b[0m";
                    case WARN -> "\u001b[33m[WARN]\u001b[0m";
                    case FAIL -> "\u001b[31m[FAIL]\u001b[0m";
                };
                sb.append(icon).append(" ").append(check.name()).append(": ").append(check.detail()).append("\n");
            }
            sb.append("\n");
            sb.append(passed).append(" passed, ").append(warnings).append(" warnings, ").append(failed).append(" failed\n");
            return sb.toString();
        }
    }
}
