package com.clinecan.backend.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.concurrent.TimeUnit;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Component
public final class ApiAccess implements WebMvcConfigurer, HandlerInterceptor {
    private final byte[] authorization;
    private final Window writes = new Window(20);
    private final Window reads = new Window(300);

    public ApiAccess(Environment env) {
        if (publicDemo(env)) {
            authorization = null;
            return;
        }
        String token = env.getProperty("clinecan.access.token", "");
        if (!token.matches("[A-Za-z0-9._~-]{32,256}"))
            throw new IllegalStateException("Private API requires a strong server-side access token");
        authorization = ("Bearer " + token).getBytes(StandardCharsets.UTF_8);
    }

    public static boolean publicDemo(Environment env) {
        return !"private".equals(env.getProperty("clinecan.access.mode"));
    }

    @Override public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this);
    }

    @Override public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if ("OPTIONS".equals(request.getMethod()) || request.getDispatcherType() == jakarta.servlet.DispatcherType.ASYNC)
            return true;
        Window window = "POST".equals(request.getMethod()) ? writes : reads;
        long retry = window.retryAfter(System.nanoTime());
        if (retry > 0) {
            response.setHeader("Retry-After", Long.toString(retry));
            response.setStatus(429);
            return false;
        }
        if (authorization != null) {
            String supplied = request.getHeader("Authorization");
            if (supplied == null || !MessageDigest.isEqual(authorization, supplied.getBytes(StandardCharsets.UTF_8))) {
                response.setHeader("WWW-Authenticate", "Bearer");
                response.setStatus(401);
                return false;
            }
        }
        return true;
    }

    // Shared per instance, including both generation routes. No client-controlled IP keys.
    static final class Window {
        private static final long PERIOD = TimeUnit.MINUTES.toNanos(1);
        private final ArrayDeque<Long> times = new ArrayDeque<>();
        private final int limit;
        Window(int limit) { this.limit = limit; }
        synchronized long retryAfter(long now) {
            while (!times.isEmpty() && now - times.peek() >= PERIOD) times.remove();
            if (times.size() >= limit)
                return 1 + TimeUnit.NANOSECONDS.toSeconds(PERIOD - (now - times.peek()) - 1);
            times.add(now);
            return 0;
        }
    }
}
