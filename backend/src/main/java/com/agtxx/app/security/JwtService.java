package com.agtxx.app.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.Set;

@Service
public class JwtService {

    private static final String ISSUER = "agtxx";
    private static final String AUDIENCE = "agtxx-app";

    private final SecretKey key;
    private final long ttlMillis;

    public JwtService(@Value("${security.jwt.secret}") String secret,
                      @Value("${security.jwt.ttl-hours:8}") long ttlHours) {
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            throw new IllegalStateException("security.jwt.secret must be at least 32 bytes");
        }
        this.key = Keys.hmacShaKeyFor(bytes);
        this.ttlMillis = ttlHours * 3600_000L;
    }

    public String issue(Long userId, String username, Set<String> roles, Long tenantId) {
        Date now = new Date();
        var builder = Jwts.builder()
                .subject(String.valueOf(userId))
                .claim("username", username)
                .claim("roles", roles)
                .issuer(ISSUER)
                .audience().add(AUDIENCE).and()
                .issuedAt(now)
                .expiration(new Date(now.getTime() + ttlMillis));
        if (tenantId != null) {
            builder.claim("tenantId", tenantId);
        }
        return builder.signWith(key).compact();
    }

    public AuthContext.CurrentUser parse(String token) {
        if (token == null || token.isEmpty()) {
            throw new IllegalArgumentException("empty token");
        }
        String[] parts = token.split("\\.", -1);
        if (parts.length != 3) {
            throw new IllegalArgumentException("malformed token");
        }
        for (String part : parts) {
            if (part.isEmpty() || !part.matches("[A-Za-z0-9_-]+")) {
                throw new IllegalArgumentException("malformed token");
            }
        }
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(key)
                    .requireIssuer(ISSUER)
                    .requireAudience(AUDIENCE)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            Long userId = Long.valueOf(claims.getSubject());
            String username = claims.get("username", String.class);
            if (userId == null || username == null) {
                throw new IllegalArgumentException("token missing claims");
            }
            Set<String> roles = new LinkedHashSet<>();
            Object rolesObj = claims.get("roles");
            if (rolesObj instanceof Collection<?> collection) {
                for (Object item : collection) {
                    roles.add(String.valueOf(item));
                }
            }
            Object tenantObj = claims.get("tenantId");
            Long tenantId = tenantObj instanceof Number n ? n.longValue() : null;
            return new AuthContext.CurrentUser(userId, username, roles, tenantId);
        } catch (JwtException | IllegalArgumentException e) {
            throw new IllegalArgumentException("invalid token", e);
        }
    }
}
