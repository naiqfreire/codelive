package com.codeliveapp.codelive_api.auth;

import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;

import javax.crypto.SecretKey;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

@Service
public class JwtService {

    public static final Duration ACCESS_TTL = Duration.ofMinutes(15);
    public static final Duration REFRESH_TTL = Duration.ofDays(7);
    public static final Duration SPECTATOR_TTL = Duration.ofHours(12);

    private final SecretKey accessKey;
    private final SecretKey refreshKey;
    private final String issuer;

    public JwtService(
            @Value("${app.security.jwt.access-secret}") String accessSecret,
            @Value("${app.security.jwt.refresh-secret}") String refreshSecret,
            @Value("${app.security.jwt.issuer}") String issuer) {
        this.accessKey = Keys.hmacShaKeyFor(Base64.getDecoder().decode(accessSecret));
        this.refreshKey = Keys.hmacShaKeyFor(Base64.getDecoder().decode(refreshSecret));
        this.issuer = issuer;
    }

    public String issueAccessToken(UUID userId) {
        Instant now = Instant.now();
        return Jwts.builder()
                .issuer(issuer)
                .subject(userId.toString())
                .id(UUID.randomUUID().toString())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(ACCESS_TTL)))
                .claim("token_type", "access")
                .signWith(accessKey, Jwts.SIG.HS256)
                .compact();
    }

    public String issueRefreshToken(UUID userId, UUID refreshTokenRowId) {
        Instant now = Instant.now();
        return Jwts.builder()
                .issuer(issuer)
                .subject(userId.toString())
                .id(refreshTokenRowId.toString())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(REFRESH_TTL)))
                .claim("token_type", "refresh")
                .signWith(refreshKey, Jwts.SIG.HS256)
                .compact();
    }

    public String issueSpectatorToken(UUID clientSessionId, String roomCode, String nickname) {
        Instant now = Instant.now();
        return Jwts.builder()
                .issuer(issuer)
                .subject(clientSessionId.toString())
                .id(UUID.randomUUID().toString())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(SPECTATOR_TTL)))
                .claim("token_type", "spectator")
                .claim("room_code", roomCode)
                .claim("nickname", nickname)
                .signWith(accessKey, Jwts.SIG.HS256)
                .compact();
    }

    public Claims parseAccessToken(String token) {
        return parse(token, accessKey, "access");
    }

    public Claims parseSpectatorToken(String token) {
        return parse(token, accessKey, "spectator");
    }

    public Claims parseRefreshToken(String token) {
        return parse(token, refreshKey, "refresh");
    }

    private Claims parse(String token, SecretKey key, String expectedType) {
        Claims claims = Jwts.parser()
                .verifyWith(key)
                .requireIssuer(issuer)
                .build()
                .parseSignedClaims(token)
                .getPayload();
        String type = claims.get("token_type", String.class);
        if (!expectedType.equals(type)) {
            throw new JwtException("Unexpected token type");
        }
        return claims;
    }
}
