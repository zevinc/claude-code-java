package com.anthropic.claudecode.utils.permissions;

import com.anthropic.claudecode.types.Permission;
import com.anthropic.claudecode.types.Permission.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Permission manager - checks tool permissions against configured rules
 * 权限管理器 - 根据配置的规则检查工具权限
 */
public class PermissionManager {
    private static final Logger log = LoggerFactory.getLogger(PermissionManager.class);

    private ToolPermissionContext context;

    public PermissionManager(ToolPermissionContext context) {
        this.context = context;
    }

    public ToolPermissionContext getContext() {
        return context;
    }

    public void setContext(ToolPermissionContext context) {
        this.context = context;
    }

    /**
     * Check permissions using 4-phase rule engine:
     * 1. Check explicit deny rules
     * 2. Check explicit allow rules
     * 3. Check mode-based defaults
     * 4. Fall through to ASK
     */
    public PermissionResult checkPermission(String toolName, String input) {
        // Phase 1: Check deny rules
        for (var entry : context.getAlwaysDenyRules().entrySet()) {
            if (matchRulesFromList(entry.getValue(), toolName)) {
                return new PermissionResult.Deny(
                    "Denied by rule from " + entry.getKey(),
                    new PermissionDecisionReason.Rule(
                        new PermissionRule(entry.getKey(), PermissionBehavior.DENY, new PermissionRuleValue(toolName, null))
                    )
                );
            }
        }

        // Phase 2: Check allow rules
        for (var entry : context.getAlwaysAllowRules().entrySet()) {
            if (matchRulesFromList(entry.getValue(), toolName)) {
                return new PermissionResult.Allow(
                    new PermissionDecisionReason.Rule(
                        new PermissionRule(entry.getKey(), PermissionBehavior.ALLOW, new PermissionRuleValue(toolName, null))
                    )
                );
            }
        }

        // Phase 3: Check mode-based defaults
        return switch (context.getMode()) {
            case BYPASS_PERMISSIONS -> new PermissionResult.Allow(
                new PermissionDecisionReason.Mode(PermissionMode.BYPASS_PERMISSIONS));
            case ACCEPT_EDITS -> new PermissionResult.Allow(
                new PermissionDecisionReason.Mode(PermissionMode.ACCEPT_EDITS));
            case DONT_ASK -> new PermissionResult.Allow(
                new PermissionDecisionReason.Mode(PermissionMode.DONT_ASK));
            case PLAN -> new PermissionResult.Deny(
                "Plan mode - no tool execution allowed",
                new PermissionDecisionReason.Mode(PermissionMode.PLAN));
            default ->
                // Phase 4: Ask user
                new PermissionResult.Ask("Tool '" + toolName + "' requires permission", null, null);
        };
    }

    private boolean matchRulesFromList(List<String> rules, String toolName) {
        for (String rule : rules) {
            if (matchWildcardPattern(rule, toolName)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Match a wildcard pattern against a tool name.
     * Supports * as wildcard matching any characters.
     */
    public static boolean matchWildcardPattern(String pattern, String toolName) {
        if (pattern.equals("*")) return true;
        if (!pattern.contains("*")) return pattern.equals(toolName);

        String regex = "^" + Pattern.quote(pattern).replace("\\*", "\\E.*\\Q") + "$";
        return Pattern.matches(regex, toolName);
    }
}
