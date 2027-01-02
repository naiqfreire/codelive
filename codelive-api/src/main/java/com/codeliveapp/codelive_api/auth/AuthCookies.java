package com.codeliveapp.codelive_api.auth;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import jakarta.servlet.http.HttpServletResponse;

@Component
public class AuthCookies {

    public static final String SPECTATOR_COOKIE = "spectator_token";
    public static final String CLIENT_SESSION_COOKIE = "client_session_id";

    private final boolean secure;
    private final String sameSite;

    public AuthCookies(
            @Value("${app.security.cookie.secure:true}") boolean secure,
            @Value("${app.security.cookie.same-site:Strict}") String sameSite) {
        this.secure = secure;
        this.sameSite = sameSite;
    }

    public void write(HttpServletResponse response, String accessJwt, String refreshJwt) {
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from("access_token", accessJwt)
                .httpOnly(true).secure(secure).sameSite(sameSite)
                .path("/").maxAge(JwtService.ACCESS_TTL).build().toString());
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from("refresh_token", refreshJwt)
                .httpOnly(true).secure(secure).sameSite(sameSite)
                .path("/auth/refresh").maxAge(JwtService.REFRESH_TTL).build().toString());
    }

    public void clear(HttpServletResponse response) {
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from("access_token", "")
                .httpOnly(true).secure(secure).sameSite(sameSite)
                .path("/").maxAge(Duration.ZERO).build().toString());
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from("refresh_token", "")
                .httpOnly(true).secure(secure).sameSite(sameSite)
                .path("/auth/refresh").maxAge(Duration.ZERO).build().toString());
    }

    public void writeSpectator(HttpServletResponse response, String spectatorJwt, String clientSessionId) {
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(SPECTATOR_COOKIE, spectatorJwt)
                .httpOnly(true).secure(secure).sameSite(sameSite)
                .path("/").build().toString());
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(CLIENT_SESSION_COOKIE, clientSessionId)
                .httpOnly(true).secure(secure).sameSite(sameSite)
                .path("/").maxAge(Duration.ofDays(7)).build().toString());
    }
}
