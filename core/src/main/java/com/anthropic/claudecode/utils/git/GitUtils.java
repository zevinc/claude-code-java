package com.anthropic.claudecode.utils.git;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Git utilities - wrapper around git CLI commands
 * Git 工具 - git CLI 命令的包装器
 */
public final class GitUtils {
    private GitUtils() {}

    private static final Logger log = LoggerFactory.getLogger(GitUtils.class);

    public record GitStatusSummary(
        String branch,
        String aheadBehind,
        List<String> staged,
        List<String> modified,
        List<String> untracked,
        List<String> deleted,
        List<String> conflicted
    ) {
        public boolean isClean() {
            return staged.isEmpty() && modified.isEmpty() && untracked.isEmpty()
                   && deleted.isEmpty() && conflicted.isEmpty();
        }

        public String toSummary() {
            var parts = new ArrayList<String>();
            if (!staged.isEmpty()) parts.add(staged.size() + " staged");
            if (!modified.isEmpty()) parts.add(modified.size() + " modified");
            if (!untracked.isEmpty()) parts.add(untracked.size() + " untracked");
            if (!deleted.isEmpty()) parts.add(deleted.size() + " deleted");
            if (!conflicted.isEmpty()) parts.add(conflicted.size() + " conflicted");
            String status = parts.isEmpty() ? "clean" : String.join(", ", parts);
            return String.format("On branch %s: %s", branch, status);
        }
    }

    public static boolean isGitRepo(String dir) {
        return runGitCommand(dir, "rev-parse", "--is-inside-work-tree")
            .map("true"::equals).orElse(false);
    }

    public static String getCurrentBranch(String dir) {
        return runGitCommand(dir, "rev-parse", "--abbrev-ref", "HEAD").orElse("unknown");
    }

    public static String getRepoRoot(String dir) {
        return runGitCommand(dir, "rev-parse", "--show-toplevel").orElse(dir);
    }

    public static GitStatusSummary getStatusSummary(String dir) {
        String branch = getCurrentBranch(dir);
        String aheadBehind = runGitCommand(dir, "rev-list", "--left-right", "--count", "HEAD...@{upstream}")
            .orElse("0\t0");

        var staged = new ArrayList<String>();
        var modified = new ArrayList<String>();
        var untracked = new ArrayList<String>();
        var deleted = new ArrayList<String>();
        var conflicted = new ArrayList<String>();

        runGitCommandLines(dir, "status", "--porcelain=v1").forEach(line -> {
            if (line.length() < 3) return;
            char x = line.charAt(0);
            char y = line.charAt(1);
            String file = line.substring(3);

            if (x == 'U' || y == 'U' || (x == 'A' && y == 'A') || (x == 'D' && y == 'D')) {
                conflicted.add(file);
            } else {
                if (x != ' ' && x != '?') staged.add(file);
                if (y == 'M') modified.add(file);
                if (y == 'D') deleted.add(file);
                if (x == '?' && y == '?') untracked.add(file);
            }
        });

        return new GitStatusSummary(branch, aheadBehind, staged, modified, untracked, deleted, conflicted);
    }

    public static String getStagedDiff(String dir) {
        return runGitCommand(dir, "diff", "--cached").orElse("");
    }

    public static String getUnstagedDiff(String dir) {
        return runGitCommand(dir, "diff").orElse("");
    }

    public static String getRecentLog(String dir, int count) {
        return runGitCommand(dir, "log", "--oneline", "-" + count).orElse("");
    }

    public static String getHeadCommit(String dir) {
        return runGitCommand(dir, "rev-parse", "HEAD").orElse("");
    }

    public static List<String> getChangedFiles(String dir, String baseBranch) {
        return runGitCommandLines(dir, "diff", "--name-only", baseBranch + "...HEAD");
    }

    public static List<String> readGitignore(String dir) {
        try {
            Path gitignorePath = Path.of(dir, ".gitignore");
            if (java.nio.file.Files.exists(gitignorePath)) {
                return java.nio.file.Files.readAllLines(gitignorePath).stream()
                    .filter(line -> !line.isBlank() && !line.startsWith("#"))
                    .toList();
            }
        } catch (Exception e) {
            log.warn("Failed to read .gitignore: {}", e.getMessage());
        }
        return List.of();
    }

    public static String getDefaultBranch(String dir) {
        // Try to find main or master
        String result = runGitCommand(dir, "branch", "--list", "main").orElse("");
        if (!result.isBlank()) return "main";
        result = runGitCommand(dir, "branch", "--list", "master").orElse("");
        if (!result.isBlank()) return "master";
        return "main";
    }

    // ─── Private helpers ────────────────────────────────────

    private static java.util.Optional<String> runGitCommand(String dir, String... args) {
        try {
            var cmd = new ArrayList<String>();
            cmd.add("git");
            cmd.addAll(List.of(args));

            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.directory(Path.of(dir).toFile());
            pb.redirectErrorStream(true);
            Process process = pb.start();

            String output;
            try (var reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                output = reader.lines().collect(Collectors.joining("\n")).trim();
            }

            int exitCode = process.waitFor();
            if (exitCode == 0) {
                return java.util.Optional.of(output);
            }
            return java.util.Optional.empty();
        } catch (Exception e) {
            log.debug("Git command failed: {}", e.getMessage());
            return java.util.Optional.empty();
        }
    }

    private static List<String> runGitCommandLines(String dir, String... args) {
        return runGitCommand(dir, args)
            .map(output -> List.of(output.split("\n")))
            .orElse(List.of());
    }
}
