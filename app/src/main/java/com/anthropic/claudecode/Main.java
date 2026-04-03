package com.anthropic.claudecode;

import com.anthropic.claudecode.cli.SubCommands;
import com.anthropic.claudecode.commands.CommandRegistry;
import com.anthropic.claudecode.engine.conversation.ConversationManager;
import com.anthropic.claudecode.engine.execution.ToolExecutor;
import com.anthropic.claudecode.services.TelemetryService;
import com.anthropic.claudecode.services.api.AnthropicClient;
import com.anthropic.claudecode.services.api.ApiTypes;
import com.anthropic.claudecode.services.auth.AuthService;
import com.anthropic.claudecode.services.hooks.HookEngine;
import com.anthropic.claudecode.services.session.SessionManager;
import com.anthropic.claudecode.services.update.AutoUpdater;
import com.anthropic.claudecode.tools.ToolRegistry;
import com.anthropic.claudecode.tools.impl.*;
import com.anthropic.claudecode.types.SessionId;
import com.anthropic.claudecode.ui.components.App;
import com.anthropic.claudecode.ui.console.ConsoleRepl;
import com.anthropic.claudecode.ui.controller.ReplController;
import com.anthropic.claudecode.ui.core.TerminalManager;
import com.anthropic.claudecode.utils.config.ClaudeMdParser;
import com.anthropic.claudecode.utils.config.SettingsLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * Claude Code CLI - main entry point.
 * Uses Picocli for CLI argument parsing.
 */
@Command(
    name = "claude-code",
    description = "Claude Code - AI-powered coding assistant in your terminal",
    mixinStandardHelpOptions = true,
    version = "0.1.0",
    subcommands = {
        SubCommands.DoctorCommand.class,
        SubCommands.InitCommand.class,
        SubCommands.ConfigCommand.class
    }
)
public class Main implements Callable<Integer> {
    private static final Logger log = LoggerFactory.getLogger(Main.class);

    @Parameters(index = "0", description = "Initial prompt to send to Claude", arity = "0..1")
    private String prompt;

    @Option(names = {"-m", "--model"}, description = "Model to use", defaultValue = "claude-sonnet-4-20250514")
    private String model;

    @Option(names = {"-v", "--verbose"}, description = "Enable verbose output")
    private boolean verbose;

    @Option(names = {"--debug"}, description = "Enable debug mode")
    private boolean debug;

    @Option(names = {"-p", "--print"}, description = "Print mode: non-interactive")
    private boolean print;

    @Option(names = {"-r", "--resume"}, description = "Resume the most recent session")
    private boolean resume;

    @Option(names = {"--session-id"}, description = "Specific session ID to resume")
    private String sessionId;

    @Option(names = {"--no-color"}, description = "Disable colored output")
    private boolean noColor;

    @Option(names = {"--tui"}, description = "Use full-screen TUI mode")
    private boolean tui;

    @Option(names = {"--max-turns"}, description = "Maximum conversation turns")
    private Integer maxTurns;

    @Override
    public Integer call() {
        log.info("Claude Code Java v0.1.0 starting...");
        log.info("Model: {}, Verbose: {}, Debug: {}", model, verbose, debug);

        try {
            startApplication();
            return 0;
        } catch (Exception e) {
            log.error("Fatal error in Claude Code", e);
            System.err.println("Error: " + e.getMessage());
            return 1;
        }
    }

    private void startApplication() {
        // Phase 1: Authentication & configuration
        String apiKey = AuthService.getApiKey();
        if (apiKey == null || apiKey.isBlank()) {
            log.warn("No API key found. Set ANTHROPIC_API_KEY or run setup.");
            apiKey = "";
        }

        String projectDir = System.getProperty("user.dir");
        var settings = SettingsLoader.load(projectDir);

        // Phase 1.5: Load CLAUDE.md configuration
        var claudeMdConfig = ClaudeMdParser.loadAll(projectDir);
        if (!claudeMdConfig.sections().isEmpty()) {
            log.info("Loaded {} CLAUDE.md section(s)", claudeMdConfig.sections().size());
        }

        // Phase 2: Initialize services
        var apiConfig = new ApiTypes.ApiConfig(apiKey, "https://api.anthropic.com",
                "2023-06-01", model, 3, 120_000);
        var apiClient = new AnthropicClient(apiConfig);
        var toolRegistry = new ToolRegistry();
        var commandRegistry = new CommandRegistry();

        // Build hook definitions from settings
        var hookEngine = new HookEngine(Map.of(), projectDir);
        var sessionsDir = Path.of(System.getProperty("user.home"), ".claude", "sessions");
        var sessionManager = new SessionManager(sessionsDir);
        var telemetry = new TelemetryService();

        // Phase 3: Register built-in tools
        registerAllTools(toolRegistry);
        log.info("Registered {} tools", toolRegistry.size());

        // Phase 4: Session & version check
        SessionId activeSessionId = null;
        if (resume || sessionId != null) {
            if (sessionId != null) {
                var sid = new SessionId(sessionId);
                if (sessionManager.resumeSession(sid)) activeSessionId = sid;
            }
        } else {
            activeSessionId = sessionManager.createSession();
        }
        log.info("Session: {}", activeSessionId != null ? activeSessionId.value() : "none");

        var updateCheck = new AutoUpdater().checkForUpdates();
        if (updateCheck.updateAvailable()) {
            System.out.println("Update available: " + updateCheck.latestVersion() +
                    " (current: " + updateCheck.currentVersion() + ")");
        }

        // Phase 4.5: Initialize conversation manager with CLAUDE.md context
        String systemPrompt = claudeMdConfig.mergedContent();
        var toolExecutor = new ToolExecutor(toolRegistry, hookEngine);
        var conversationManager = new ConversationManager(
                apiClient, toolRegistry, toolExecutor, hookEngine, model, systemPrompt,
                maxTurns != null ? maxTurns : ConversationManager.MAX_ITERATIONS);

        // Phase 5: Launch REPL or Print mode
        if (print && prompt != null) {
            runPrintMode(prompt, apiClient);
        } else if (tui) {
            runTuiMode(toolRegistry, commandRegistry, conversationManager, sessionManager,
                    activeSessionId != null ? activeSessionId.value() : null);
        } else {
            runReplMode(conversationManager, commandRegistry, sessionManager, toolRegistry,
                    activeSessionId != null ? activeSessionId.value() : null);
        }
    }

    private void runPrintMode(String initialPrompt, AnthropicClient apiClient) {
        log.info("Running in print mode with prompt: {}...", initialPrompt.substring(0, Math.min(50, initialPrompt.length())));

        try {
            var request = new ApiTypes.MessageRequest(model,
                    List.of(new ApiTypes.ApiMessage("user", initialPrompt)),
                    "You are Claude, an AI assistant. Respond concisely.",
                    16000, List.of(), true);
            var response = apiClient.sendMessage(request).blockingGet();
            if (response.content() != null) {
                for (var block : response.content()) {
                    if (block.has("text")) {
                        System.out.print(block.get("text").asText());
                    }
                }
            }
            System.out.println();
        } catch (Exception e) {
            log.error("Print mode error", e);
            System.err.println("Error: " + e.getMessage());
        }
    }

    private void runReplMode(ConversationManager conversationManager, CommandRegistry commandRegistry,
                             SessionManager sessionManager, ToolRegistry toolRegistry, String activeSessionId) {
        var repl = new ConsoleRepl(conversationManager, commandRegistry, sessionManager,
                toolRegistry, model, activeSessionId);
        repl.run(prompt);
    }

    private void runTuiMode(ToolRegistry toolRegistry, CommandRegistry commandRegistry,
                            ConversationManager conversationManager, SessionManager sessionManager,
                            String activeSessionId) {
        log.info("Starting TUI mode with Lanterna");

        var terminalManager = new TerminalManager();
        terminalManager.initialize();

        var app = new App(terminalManager);

        var replController = new ReplController(conversationManager, commandRegistry,
                sessionManager, toolRegistry, model, activeSessionId);

        app.setActiveScreen(replController);
        app.setOnExit(() -> terminalManager.shutdown());

        if (prompt != null) {
            replController.processInitialPrompt(prompt);
        }

        app.start();

        // Block until interrupted
        try {
            Thread.currentThread().join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            terminalManager.shutdown();
        }
    }

    private static void registerAllTools(ToolRegistry registry) {
        registry.registerAll(
            new FileReadTool(), new FileEditTool(), new FileWriteTool(), new DeleteFileTool(),
            new GlobTool(), new GrepTool(), new UtilityTools.ListFilesTool(),
            new BashTool(), new REPLTool(),
            new WebFetchTool(), new WebSearchTool(),
            new NotebookEditTool(),
            new AgentTool(), new TaskTools.TaskCreateTool(), new TodoWriteTool(),
            new AskUserQuestionTool(),
            new PlanModeTools.EnterPlanModeTool(), new PlanModeTools.ExitPlanModeTool(),
            new SkillTool(), new LoadMcpTool(), new ConnectSupabaseTool(),
            new UtilityTools.SleepTool(), new UtilityTools.ToolSearchTool(), new CheckRuntimeTool(), new ImageGenTool()
        );
    }

    public static void main(String[] args) {
        int exitCode = new CommandLine(new Main()).execute(args);
        System.exit(exitCode);
    }
}
