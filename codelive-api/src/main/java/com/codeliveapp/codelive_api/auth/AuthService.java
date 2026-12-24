package com.codeliveapp.codelive_api.auth;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.codeliveapp.codelive_api.auth.dto.LoginRequest;
import com.codeliveapp.codelive_api.auth.dto.RegisterRequest;
import com.codeliveapp.codelive_api.user.User;
import com.codeliveapp.codelive_api.user.UserRepository;
import com.codeliveapp.codelive_api.user.UserSettings;
import com.codeliveapp.codelive_api.user.UserSettingsRepository;

@Service
public class AuthService {

    public static class DuplicateEmailException extends RuntimeException {
    }

    public static class InvalidCredentialsException extends RuntimeException {
    }

    public static class UnauthorizedException extends RuntimeException {
    }

    public record AuthSession(String accessToken, String refreshToken, User user) {
    }

    private final UserRepository userRepository;
    private final UserSettingsRepository userSettingsRepository;
    private final RefreshTokenService refreshTokenService;
    private final JwtService jwtService;
    private final PasswordEncoder passwordEncoder;
    private final String dummyHash;

    public AuthService(
            UserRepository userRepository,
            UserSettingsRepository userSettingsRepository,
            RefreshTokenService refreshTokenService,
            JwtService jwtService,
            PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.userSettingsRepository = userSettingsRepository;
        this.refreshTokenService = refreshTokenService;
        this.jwtService = jwtService;
        this.passwordEncoder = passwordEncoder;
        this.dummyHash = passwordEncoder.encode("codelive-timing-equalization-dummy");
    }

    @Transactional
    public AuthSession register(RegisterRequest request) {
        String email = normalizeEmail(request.getEmail());
        if (userRepository.existsByEmail(email)) {
            throw new DuplicateEmailException();
        }
        Instant now = Instant.now();
        User user = new User(
                UUID.randomUUID(),
                email,
                passwordEncoder.encode(request.getPassword()),
                now);
        userRepository.save(user);

        Map<String, Object> preferences = new LinkedHashMap<>();
        preferences.put("theme", "vs-dark");
        preferences.put("fontSize", 14);
        preferences.put("minimap", true);
        preferences.put("tabSize", 2);
        userSettingsRepository.save(new UserSettings(user.getId(), preferences, now));

        return issueSession(user);
    }

    @Transactional
    public AuthSession login(LoginRequest request) {
        String email = normalizeEmail(request.getEmail());
        User user = userRepository.findByEmail(email).orElse(null);
        if (user == null) {
            passwordEncoder.matches(request.getPassword(), dummyHash);
            throw new InvalidCredentialsException();
        }
        if (!passwordEncoder.matches(request.getPassword(), user.getPasswordHash())) {
            throw new InvalidCredentialsException();
        }
        return issueSession(user);
    }

    @Transactional
    public AuthSession refresh(String rawRefreshJwt) {
        RefreshTokenService.Rotation rotation = refreshTokenService.rotate(rawRefreshJwt);
        User user = userRepository.findById(rotation.userId())
                .orElseThrow(InvalidRefreshTokenException::new);
        String accessToken = jwtService.issueAccessToken(user.getId());
        return new AuthSession(accessToken, rotation.refreshJwt(), user);
    }

    @Transactional
    public void logout(UUID userId) {
        refreshTokenService.revokeAllForUser(userId);
    }

    @Transactional(readOnly = true)
    public User getUser(UUID userId) {
        return userRepository.findById(userId).orElseThrow(UnauthorizedException::new);
    }

    private AuthSession issueSession(User user) {
        String accessToken = jwtService.issueAccessToken(user.getId());
        RefreshTokenService.IssuedRefreshToken refresh = refreshTokenService.issueForUser(user.getId());
        return new AuthSession(accessToken, refresh.jwt(), user);
    }

    private static String normalizeEmail(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }
}
