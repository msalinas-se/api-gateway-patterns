package com.demo.gateway.util;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.Optional;

/**
 * JWT utility for the API Gateway.
 *
 * <p>The gateway validates tokens here once — downstream services receive
 * the pre-validated claims as trusted headers (X-User-Id, X-User-Role, X-User-Plan).
 * Downstream services can skip JWT parsing entirely; they trust the gateway.
 *
 * <p>This pattern is called "token relay" or "gateway authentication".
 * In production: use RS256 (asymmetric) so downstream services can verify
 * the gateway's signature using the public key, without needing the secret.
 */
@Component
@Slf4j
public class JwtUtil {

    // Token claims conventions used across all services
    public static final String CLAIM_USER_ID = "userId";
    public static final String CLAIM_ROLE    = "role";
    public static final String CLAIM_PLAN    = "plan";  // MOBILE | WEB | PREMIUM

    // Headers injected by the gateway into downstream requests
    public static final String HEADER_USER_ID   = "X-User-Id";
    public static final String HEADER_USER_ROLE = "X-User-Role";
    public static final String HEADER_USER_PLAN = "X-User-Plan";

    private final SecretKey signingKey;

    public JwtUtil(@Value("${app.jwt.secret:demo-secret-key-at-least-32-characters-long}") String secret) {
        this.signingKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    public Optional<Claims> parse(String token) {
        try {
            Claims claims = Jwts.parser()
                .verifyWith(signingKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();

            if (claims.getExpiration().before(new Date())) {
                log.warn("[JWT] Token expired for subject={}", claims.getSubject());
                return Optional.empty();
            }
            return Optional.of(claims);
        } catch (JwtException e) {
            log.warn("[JWT] Invalid token: {}", e.getMessage());
            return Optional.empty();
        }
    }

    /** Generate a demo token (used by the token generation script). */
    public String generate(String userId, String role, String plan, long expiryMs) {
        return Jwts.builder()
            .subject(userId)
            .claim(CLAIM_USER_ID, userId)
            .claim(CLAIM_ROLE, role)
            .claim(CLAIM_PLAN, plan)
            .issuedAt(new Date())
            .expiration(new Date(System.currentTimeMillis() + expiryMs))
            .signWith(signingKey)
            .compact();
    }
}
