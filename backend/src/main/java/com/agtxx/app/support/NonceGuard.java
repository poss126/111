package com.agtxx.app.support;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * nonce 去重（10 分钟窗口）。
 * 单实例内存版；多实例部署时应换成 Redis SETNX，语义相同。
 */
@Component
public class NonceGuard {

    private static final long WINDOW_MILLIS = 10 * 60 * 1000L;

    private final Map<String, Long> seen = new ConcurrentHashMap<>();

    /**
     * 占位一个 nonce。
     *
     * @return true 表示首次出现；false 表示窗口内重复（重放）
     */
    public boolean tryUse(String scope, String nonce) {
        if (nonce == null || nonce.isBlank()) {
            return false;
        }
        long now = System.currentTimeMillis();
        if (seen.size() > 20_000) {
            seen.entrySet().removeIf(e -> now - e.getValue() > WINDOW_MILLIS);
        }
        String key = scope + "|" + nonce;
        Long prev = seen.putIfAbsent(key, now);
        if (prev == null) {
            return true;
        }
        if (now - prev > WINDOW_MILLIS) {
            // 过期后允许复用，刷新时间戳
            seen.put(key, now);
            return true;
        }
        return false;
    }
}