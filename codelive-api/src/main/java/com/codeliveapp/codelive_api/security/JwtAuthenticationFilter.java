package com.codeliveapp.codelive_api.security;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.codeliveapp.codelive_api.auth.AuthCookies;
import com.codeliveapp.codelive_api.auth.JwtService;
import com.codeliveapp.codelive_api.spectator.SpectatorPrincipal;
import com.codeliveapp.codelive_api.spectator.SpectatorService;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtService jwtService;
    private final SpectatorService spectatorService;

    public JwtAuthenticationFilter(JwtService jwtService, SpectatorService spectatorService) {
        this.jwtService = jwtService;
        this.spectatorService = spectatorService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String token = readCookie(request, "access_token");
        if (token != null && SecurityContextHolder.getContext().getAuthentication() == null) {
            try {
                Claims claims = jwtService.parseAccessToken(token);
                UUID userId = UUID.fromString(claims.getSubject());
                var auth = UsernamePasswordAuthenticationToken.authenticated(userId, null, List.of());
                SecurityContext ctx = SecurityContextHolder.createEmptyContext();
                ctx.setAuthentication(auth);
                SecurityContextHolder.setContext(ctx);
            } catch (JwtException | IllegalArgumentException ignored) {
                // absent/invalid token: stay anonymous; protected routes get 401 from entry point
            }
        }
        if (SecurityContextHolder.getContext().getAuthentication() == null) {
            String spectatorToken = readCookie(request, AuthCookies.SPECTATOR_COOKIE);
            if (spectatorToken != null) {
                try {
                    Claims claims = jwtService.parseSpectatorToken(spectatorToken);
                    UUID clientSessionId = UUID.fromString(claims.getSubject());
                    String roomCode = claims.get("room_code", String.class);
                    String nickname = claims.get("nickname", String.class);
                    if (roomCode != null && spectatorService.isActiveSpectator(roomCode, clientSessionId)) {
                        var principal = new SpectatorPrincipal(clientSessionId, roomCode, nickname);
                        var auth = UsernamePasswordAuthenticationToken.authenticated(
                                principal,
                                null,
                                List.of(new SimpleGrantedAuthority("ROLE_SPECTATOR")));
                        SecurityContext ctx = SecurityContextHolder.createEmptyContext();
                        ctx.setAuthentication(auth);
                        SecurityContextHolder.setContext(ctx);
                    }
                } catch (JwtException | IllegalArgumentException ignored) {
                    // invalid or revoked spectator session: stay anonymous
                }
            }
        }
        chain.doFilter(request, response);
    }

    private String readCookie(HttpServletRequest request, String name) {
        if (request.getCookies() == null) {
            return null;
        }
        for (var cookie : request.getCookies()) {
            if (name.equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }
}
