package com.codeliveapp.codelive_api.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;

@Service
public class RefreshTokenService {

    public record IssuedRefreshToken(UUID rowId, String jwt, Instant expiresAt) {
    }

    public record Rotation(UUID userId, String refreshJwt, Instant refreshExpiresAt) {
    }

    private final RefreshTokenRepository refreshTokenRepository;
    private final JwtService jwtService;

    public RefreshTokenService(RefreshTokenRepository refreshTokenRepository, JwtService jwtService) {
        this.refreshTokenRepository = refreshTokenRepository;
        this.jwtService = jwtService;
    }

    @Transactional
    public IssuedRefreshToken issueForUser(UUID userId) {
        UUID rowId = UUID.randomUUID();
        Instant now = Instant.now();
        Instant expiresAt = now.plus(JwtService.REFRESH_TTL);
        String jwt = jwtService.issueRefreshToken(userId, rowId);
        refreshTokenRepository.save(new RefreshToken(rowId, userId, hash(jwt), expiresAt, false));
        return new IssuedRefreshToken(rowId, jwt, expiresAt);
    }

    @Transactional
    public Rotation rotate(String rawRefreshJwt) {
        if (rawRefreshJwt == null || rawRefreshJwt.isBlank()) {
            throw new InvalidRefreshTokenException();
        }
        UUID userId;
        UUID rowId;
        try {
            Claims claims = jwtService.parseRefreshToken(rawRefreshJwt);
            userId = UUID.fromString(claims.getSubject());
            rowId = UUID.fromString(claims.getId());
        } catch (JwtException | IllegalArgumentException | NullPointerException ex) {
            throw new InvalidRefreshTokenException();
        }

        RefreshToken row = refreshTokenRepository.findByTokenHash(hash(rawRefreshJwt))
                .orElseThrow(InvalidRefreshTokenException::new);
        Instant now = Instant.now();
        if (!row.getId().equals(rowId)
                || !row.getUserId().equals(userId)
                || row.isRevoked()
                || !row.getExpiresAt().isAfter(now)) {
            throw new InvalidRefreshTokenException();
        }

        if (refreshTokenRepository.revokeIfActive(row.getId()) != 1) {
            throw new InvalidRefreshTokenException();
        }

        IssuedRefreshToken replacement = issueForUser(userId);
        return new Rotation(userId, replacement.jwt(), replacement.expiresAt());
    }

    @Transactional
    public int revokeAllForUser(UUID userId) {
        return refreshTokenRepository.revokeAllByUserId(userId);
    }

    public static String hash(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 not available", ex);
        }
    }
}
