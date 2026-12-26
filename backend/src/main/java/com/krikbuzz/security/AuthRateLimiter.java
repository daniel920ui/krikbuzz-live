package com.krikbuzz.security;

import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.krikbuzz.exception.ApiException;

/**
 * In-memory per-IP sliding-window rate limiter for authentication endpoints.
 *
 * <p>Note: State is local to a single JVM instance and resets on restart.
 * For multi-instance deployments, replace the backing map with a shared Redis
 * sorted-set / Lua sliding-window limiter keyed by client IP and endpoint.</p>
 */
@Component
public class AuthRateLimiter {
    private static final long WINDOW_MS = 60_000L;
    private final int maxRequests;
    private final Map<String, ArrayList<Long>> windows = new ConcurrentHashMap<>();

    public AuthRateLimiter(@Value("${app.auth.rate-limit-per-minute:20}") int maxRequests) {
        this.maxRequests = maxRequests;
    }

    public void checkAllowed(String key) {
        long now = System.currentTimeMillis();
        boolean[] limited = {false};
        windows.compute(key, (k, existing) -> {
            var timestamps = existing == null ? new ArrayList<Long>() : existing;
            timestamps.removeIf(t -> now - t > WINDOW_MS);
            if (timestamps.size() >= maxRequests) {
                limited[0] = true;
                return timestamps;
            }
            timestamps.add(now);
            return timestamps;
        });
        if (windows.size() > 2000) {
            windows.keySet().forEach(k -> windows.computeIfPresent(k, (ignored, list) -> {
                list.removeIf(t -> now - t > WINDOW_MS);
                return list.isEmpty() ? null : list;
            }));
        }
        if (limited[0]) {
            throw new ApiException(429, "Too many authentication attempts. Please try again later.");
        }
    }
}
