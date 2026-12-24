package com.codeliveapp.codelive_api.auth;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.codeliveapp.codelive_api.auth.dto.LoginRequest;
import com.codeliveapp.codelive_api.auth.dto.RegisterRequest;
import com.codeliveapp.codelive_api.auth.dto.UserResponse;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/auth")
public class AuthController {

    private final AuthService authService;
    private final AuthCookies authCookies;

    public AuthController(AuthService authService, AuthCookies authCookies) {
        this.authService = authService;
        this.authCookies = authCookies;
    }

    @PostMapping("/register")
    public ResponseEntity<UserResponse> register(
            @Valid @RequestBody RegisterRequest request,
            HttpServletResponse response) {
        AuthService.AuthSession session = authService.register(request);
        authCookies.write(response, session.accessToken(), session.refreshToken());
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(session));
    }

    @PostMapping("/login")
    public ResponseEntity<UserResponse> login(
            @Valid @RequestBody LoginRequest request,
            HttpServletResponse response) {
        AuthService.AuthSession session = authService.login(request);
        authCookies.write(response, session.accessToken(), session.refreshToken());
        return ResponseEntity.ok(toResponse(session));
    }

    @PostMapping("/refresh")
    public ResponseEntity<UserResponse> refresh(
            @CookieValue(name = "refresh_token", required = false) String refreshToken,
            HttpServletResponse response) {
        if (refreshToken == null || refreshToken.isBlank()) {
            throw new InvalidRefreshTokenException();
        }
        AuthService.AuthSession session = authService.refresh(refreshToken);
        authCookies.write(response, session.accessToken(), session.refreshToken());
        return ResponseEntity.ok(toResponse(session));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(Authentication authentication, HttpServletResponse response) {
        authService.logout(requireUserId(authentication));
        authCookies.clear(response);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    public ResponseEntity<UserResponse> me(Authentication authentication) {
        UUID userId = requireUserId(authentication);
        var user = authService.getUser(userId);
        return ResponseEntity.ok(new UserResponse(user.getId(), user.getEmail()));
    }

    private static UserResponse toResponse(AuthService.AuthSession session) {
        return new UserResponse(session.user().getId(), session.user().getEmail());
    }

    private static UUID requireUserId(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof UUID userId)) {
            throw new AuthService.UnauthorizedException();
        }
        return userId;
    }
}
