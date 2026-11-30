package com.smartcross.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class RateLimiter {
    @Value("${smartcross.rate-limit.api-per-minute:600}")
    private int apiLimitPerMinute;

    @Value("${smartcross.rate-limit.login-per-15min:10}")
    private int loginLimitPer15Min;

    private final Map<String, Deque<Long>> apiRequests = new ConcurrentHashMap<>();
    private final Map<String, Deque<Long>> loginRequests = new ConcurrentHashMap<>();

    public boolean allowApi(String clientIp) {
        return allow(apiRequests, clientIp, apiLimitPerMinute, 60_000L);
    }

    public boolean allowLogin(String clientIp) {
        return allow(loginRequests, clientIp, loginLimitPer15Min, 15 * 60_000L);
    }

    private boolean allow(Map<String, Deque<Long>> store, String key, int maxRequests, long windowMs) {
        if (maxRequests <= 0) return true;
        long now = System.currentTimeMillis();
        long windowStart = now - windowMs;

        Deque<Long> timestamps = store.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (timestamps) {
            while (!timestamps.isEmpty() && timestamps.peekFirst() < windowStart) {
                timestamps.pollFirst();
            }
            if (timestamps.size() >= maxRequests) {
                return false;
            }
            timestamps.addLast(now);
            return true;
        }
    }
}
