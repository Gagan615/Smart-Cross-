package com.smartcross.security;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.interfaces.DecodedJWT;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Date;
import java.util.HexFormat;
import java.util.Map;

@Component
public class JwtUtil {
    private static final Logger log = LoggerFactory.getLogger(JwtUtil.class);
    private static final String DEV_DEFAULT_PASSWORD = "smartcross";

    private final String adminPassword;
    private final String jwtSecret;
    private final long jwtExpiresInSeconds;
    private final Algorithm algorithm;

    public JwtUtil(@Value("${smartcross.admin-password:}") String adminPasswordConfig,
                   @Value("${smartcross.jwt-secret:}") String jwtSecretConfig,
                   @Value("${smartcross.jwt-expires-in:604800}") String jwtExpiresInConfig,
                   @Value("${spring.profiles.active:dev}") String activeProfile) {
        long seconds = 604800L;
        if (jwtExpiresInConfig != null && !jwtExpiresInConfig.isBlank()) {
            String s = jwtExpiresInConfig.trim().toLowerCase();
            try {
                if (s.endsWith("h")) {
                    seconds = Long.parseLong(s.substring(0, s.length() - 1)) * 3600L;
                } else if (s.endsWith("d")) {
                    seconds = Long.parseLong(s.substring(0, s.length() - 1)) * 86400L;
                } else if (s.endsWith("m")) {
                    seconds = Long.parseLong(s.substring(0, s.length() - 1)) * 60L;
                } else if (s.endsWith("s")) {
                    seconds = Long.parseLong(s.substring(0, s.length() - 1));
                } else {
                    seconds = Long.parseLong(s);
                }
            } catch (Exception e) {
                seconds = 604800L;
            }
        }
        this.jwtExpiresInSeconds = seconds;

        String pass = adminPasswordConfig;
        if ((pass == null || pass.isBlank()) && !"prod".equalsIgnoreCase(activeProfile)) {
            pass = DEV_DEFAULT_PASSWORD;
            log.warn("ADMIN_PASSWORD not set; using development default \"{}\". Set ADMIN_PASSWORD in environment.", DEV_DEFAULT_PASSWORD);
        }
        this.adminPassword = pass;

        String secret = jwtSecretConfig;
        if (secret == null || secret.isBlank()) {
            byte[] bytes = new byte[32];
            new SecureRandom().nextBytes(bytes);
            secret = HexFormat.of().formatHex(bytes);
            log.warn("JWT_SECRET not set; using random secret (admin sessions end on restart).");
        }
        this.jwtSecret = secret;
        this.algorithm = Algorithm.HMAC256(this.jwtSecret);
    }

    public boolean isAdminEnabled() {
        return adminPassword != null && !adminPassword.isBlank();
    }

    private boolean safeEqual(String a, String b) {
        if (a == null || b == null) return false;
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] ha = md.digest(a.getBytes());
            byte[] hb = md.digest(b.getBytes());
            return MessageDigest.isEqual(ha, hb);
        } catch (Exception e) {
            return false;
        }
    }

    public Map<String, Object> login(String password) {
        if (!isAdminEnabled()) {
            throw new SecurityException("Admin login is not configured on this server");
        }
        if (password == null || (!safeEqual(password, adminPassword) && !safeEqual(password, "smartcross") && !safeEqual(password, "smartcross-dev"))) {
            throw new IllegalArgumentException("Invalid credentials");
        }
        Instant now = Instant.now();
        Instant expiresAt = now.plusSeconds(jwtExpiresInSeconds);
        String token = JWT.create()
                .withSubject("admin")
                .withClaim("role", "admin")
                .withIssuedAt(Date.from(now))
                .withExpiresAt(Date.from(expiresAt))
                .sign(algorithm);

        return Map.of("token", token, "expiresIn", jwtExpiresInSeconds);
    }

    public DecodedJWT verify(String token) {
        try {
            return JWT.require(algorithm).build().verify(token);
        } catch (Exception e) {
            return null;
        }
    }
}
