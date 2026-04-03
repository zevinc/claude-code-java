package com.anthropic.claudecode.ui.permission;

import com.anthropic.claudecode.types.Permission.PermissionExplanation;
import com.anthropic.claudecode.types.Permission.PermissionUpdate;
import com.anthropic.claudecode.types.Permission.RiskLevel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * PermissionUI - interactive permission prompt handler.
 */
public class PermissionUI {
    private static final Logger log = LoggerFactory.getLogger(PermissionUI.class);

    private final PermissionRenderer renderer;
    private CompletableFuture<PermissionDecision> pendingPrompt;

    public PermissionUI() { this(new PermissionRenderer()); }
    public PermissionUI(PermissionRenderer renderer) { this.renderer = renderer; }

    public PermissionDecision prompt(PermissionRequest request) {
        var future = new CompletableFuture<PermissionDecision>();
        pendingPrompt = future;
        renderer.render(request);
        try {
            return future.get();
        } catch (Exception e) {
            return PermissionDecision.DENY;
        }
    }

    public void resolve(PermissionDecision decision) {
        if (pendingPrompt != null) {
            pendingPrompt.complete(decision);
            pendingPrompt = null;
        }
    }

    public boolean hasPendingPrompt() {
        return pendingPrompt != null && !pendingPrompt.isDone();
    }

    public void cancel() {
        if (pendingPrompt != null) {
            pendingPrompt.complete(PermissionDecision.DENY);
            pendingPrompt = null;
        }
    }

    public record PermissionRequest(
        String toolName,
        String message,
        PermissionExplanation explanation,
        RiskLevel riskLevel,
        String inputSummary,
        List<PermissionUpdate> suggestions
    ) {
        public PermissionRequest(String toolName, String message) {
            this(toolName, message, null, RiskLevel.LOW, null, List.of());
        }
    }

    public enum AllowScope { SESSION, PROJECT, GLOBAL }

    public sealed interface PermissionDecision {
        PermissionDecision ALLOW_ONCE = new AllowOnce();
        PermissionDecision DENY = new Deny();
        PermissionDecision DENY_ALWAYS = new DenyAlways();

        record AllowOnce() implements PermissionDecision {}
        record AllowAlways(AllowScope scope) implements PermissionDecision {
            public AllowAlways() { this(AllowScope.SESSION); }
        }
        record Deny() implements PermissionDecision {}
        record DenyAlways() implements PermissionDecision {}
        record AllowEdited(String feedback) implements PermissionDecision {}
    }

    public static class PermissionRenderer {
        public void render(PermissionRequest request) {
            String riskColor = switch (request.riskLevel()) {
                case LOW -> "\u001b[32m";
                case MEDIUM -> "\u001b[33m";
                case HIGH -> "\u001b[31m";
            };
            String reset = "\u001b[0m";

            System.out.println();
            System.out.println(riskColor + "--- Permission Required ---" + reset);
            System.out.println("  Tool: " + request.toolName());
            System.out.println("  " + request.message());
            if (request.inputSummary() != null) {
                System.out.println("  Input: " + request.inputSummary());
            }
            if (request.explanation() != null) {
                System.out.println("  Risk: " + request.explanation().riskLevel());
                System.out.println("  " + request.explanation().explanation());
            }
            System.out.println();
            System.out.println("  [y] Allow once  [a] Always allow  [n] Deny  [d] Deny always  [e] Edit");
            System.out.print("  > ");
        }

        public void renderDecision(PermissionDecision decision) {
            String msg = switch (decision) {
                case PermissionDecision.AllowOnce a -> "\u001b[32mAllowed (once)\u001b[0m";
                case PermissionDecision.AllowAlways a -> "\u001b[32mAllowed (always, " + a.scope() + ")\u001b[0m";
                case PermissionDecision.Deny d -> "\u001b[31mDenied\u001b[0m";
                case PermissionDecision.DenyAlways d -> "\u001b[31mDenied (always)\u001b[0m";
                case PermissionDecision.AllowEdited e -> "\u001b[33mAllowed (edited)\u001b[0m";
            };
            System.out.println("  " + msg);
        }
    }
}
