package com.smartcross.security;

import com.auth0.jwt.interfaces.DecodedJWT;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.util.Map;

@Component
public class AuthInterceptor implements HandlerInterceptor {
    private final JwtUtil jwtUtil;
    private final RateLimiter rateLimiter;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public AuthInterceptor(JwtUtil jwtUtil, RateLimiter rateLimiter) {
        this.jwtUtil = jwtUtil;
        this.rateLimiter = rateLimiter;
    }

    private String getClientIp(HttpServletRequest request) {
        String xf = request.getHeader("X-Forwarded-For");
        if (xf != null && !xf.isBlank()) {
            return xf.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

    private void writeError(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        objectMapper.writeValue(response.getWriter(), Map.of("success", false, "message", message));
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        String path = request.getRequestURI();
        String method = request.getMethod();
        String ip = getClientIp(request);

        // General API rate limiter
        if (!rateLimiter.allowApi(ip)) {
            writeError(response, 429, "Too many requests, please try again in a minute.");
            return false;
        }

        // Login rate limiter
        if ("/api/auth/login".equals(path) && "POST".equalsIgnoreCase(method)) {
            if (!rateLimiter.allowLogin(ip)) {
                writeError(response, 429, "Too many login attempts, try again later.");
                return false;
            }
        }

        // Check if @RequireAdmin is present
        boolean requireAdmin = false;
        if (handler instanceof HandlerMethod hm) {
            if (hm.hasMethodAnnotation(RequireAdmin.class) || hm.getBeanType().isAnnotationPresent(RequireAdmin.class)) {
                requireAdmin = true;
            }
        }

        // Explicit URL checks if not annotated
        if (!requireAdmin) {
            if (path.startsWith("/api/admin/") || "/api/auth/me".equals(path) ||
                "/api/predictions/recalculate".equals(path) || path.startsWith("/api/debug/") ||
                (path.startsWith("/api/settings") && ("PUT".equalsIgnoreCase(method) || "DELETE".equalsIgnoreCase(method))) ||
                (path.startsWith("/api/trains/") && path.endsWith("/refresh")) ||
                (path.startsWith("/api/simulation/") && !"GET".equalsIgnoreCase(method))) {
                requireAdmin = true;
            }
        }

        if (requireAdmin) {
            String authHeader = request.getHeader("Authorization");
            String token = (authHeader != null && authHeader.startsWith("Bearer ")) ? authHeader.substring(7) : null;
            DecodedJWT claims = token != null ? jwtUtil.verify(token) : null;
            if (claims == null || !"admin".equals(claims.getClaim("role").asString())) {
                writeError(response, 401, "Admin authentication required");
                return false;
            }
            request.setAttribute("admin", claims);
        }

        return true;
    }
}
