package com.anthropic.claudecode.services.cache;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Prompt cache manager - caches system prompts for cost reduction
 * 提示缓存管理器 - 缓存系统提示以降低成本
 */
public class PromptCacheManager {
    private static final Logger log = LoggerFactory.getLogger(PromptCacheManager.class);

    private final Map<String, CacheEntry> cache = new ConcurrentHashMap<>();
    private long cacheHits = 0;
    private long cacheMisses = 0;

    public record CacheEntry(String content, long createdAt, long ttlMs) {
        public boolean isExpired() {
            return System.currentTimeMillis() - createdAt > ttlMs;
        }
    }

    /**
     * Get cached content or null if not found/expired
     */
    public String get(String key) {
        CacheEntry entry = cache.get(key);
        if (entry == null || entry.isExpired()) {
            cacheMisses++;
            if (entry != null && entry.isExpired()) {
                cache.remove(key);
            }
            return null;
        }
        cacheHits++;
        return entry.content();
    }

    /**
     * Put content in cache
     */
    public void put(String key, String content, long ttlMs) {
        cache.put(key, new CacheEntry(content, System.currentTimeMillis(), ttlMs));
    }

    public void put(String key, String content) {
        put(key, content, 300_000); // 5 minute default TTL
    }

    public void invalidate(String key) {
        cache.remove(key);
    }

    public void clear() {
        cache.clear();
        cacheHits = 0;
        cacheMisses = 0;
    }

    public long getCacheHits() { return cacheHits; }
    public long getCacheMisses() { return cacheMisses; }
    public int size() { return cache.size(); }
}
