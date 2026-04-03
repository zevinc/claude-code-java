package com.anthropic.claudecode.tools;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Tool registry - manages discovery and lookup of available tools.
 */
public final class ToolRegistry {
    private static final Logger log = LoggerFactory.getLogger(ToolRegistry.class);

    private final Map<String, Tool<?, ?>> toolsByName = new LinkedHashMap<>();
    private final Map<String, String> aliasMap = new LinkedHashMap<>();

    /** All registered tools as an ordered list */
    public List<Tool<?, ?>> tools() {
        return List.copyOf(toolsByName.values());
    }

    /** Register a tool in the registry */
    public void register(Tool<?, ?> tool) {
        if (toolsByName.containsKey(tool.name())) {
            log.warn("Tool '{}' is already registered, overwriting", tool.name());
        }
        toolsByName.put(tool.name(), tool);
        for (String alias : tool.aliases()) {
            aliasMap.put(alias, tool.name());
        }
        log.debug("Registered tool: {} (aliases: {})", tool.name(), tool.aliases());
    }

    /** Register multiple tools at once */
    public void registerAll(Tool<?, ?>... tools) {
        for (Tool<?, ?> tool : tools) {
            register(tool);
        }
    }

    /** Look up a tool by name or alias */
    public Tool<?, ?> get(String name) {
        Tool<?, ?> tool = toolsByName.get(name);
        if (tool != null) return tool;
        String canonicalName = aliasMap.get(name);
        if (canonicalName != null) return toolsByName.get(canonicalName);
        return null;
    }

    /** Check if a tool is registered */
    public boolean has(String name) {
        return get(name) != null;
    }

    /** Get only enabled tools */
    public List<Tool<?, ?>> getEnabledTools() {
        return toolsByName.values().stream().filter(Tool::isEnabled).toList();
    }

    /** Get tool names (including aliases) */
    public Set<String> getAllNames() {
        Set<String> names = new LinkedHashSet<>(toolsByName.keySet());
        names.addAll(aliasMap.keySet());
        return names;
    }

    /** Remove a tool from the registry */
    public void unregister(String name) {
        Tool<?, ?> tool = toolsByName.remove(name);
        if (tool == null) return;
        for (String alias : tool.aliases()) {
            aliasMap.remove(alias);
        }
        log.debug("Unregistered tool: {}", name);
    }

    /** Clear all registered tools */
    public void clear() {
        toolsByName.clear();
        aliasMap.clear();
    }

    /** Number of registered tools */
    public int size() {
        return toolsByName.size();
    }
}
