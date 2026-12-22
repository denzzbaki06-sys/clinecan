package com.clinecan.backend.saas;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.concurrent.TimeUnit;
import org.springframework.web.filter.OncePerRequestFilter;

/** Login is processed before MVC, so the existing MVC request limit cannot cover it. */
final class LoginLimit extends OncePerRequestFilter {
    private final LinkedHashMap<String, Integer> attempts = new LinkedHashMap<>();
    private long started = System.nanoTime();

    synchronized boolean allow(String address, long now) {
        if (now - started >= TimeUnit.MINUTES.toNanos(1)) {
            attempts.clear();
            started = now;
        }
        if (attempts.size() >= 4096 && !attempts.containsKey(address)) attempts.pollFirstEntry();
        int count = attempts.getOrDefault(address, 0);
        if (count >= 15) return false;
        attempts.put(address, count + 1);
        return true;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws IOException, ServletException {
        if ("POST".equals(request.getMethod()) && "/api/saas/login".equals(request.getServletPath())
                && !allow(request.getRemoteAddr(), System.nanoTime())) {
            response.setHeader("Retry-After", "60");
            response.setStatus(429);
            return;
        }
        chain.doFilter(request, response);
    }
}
