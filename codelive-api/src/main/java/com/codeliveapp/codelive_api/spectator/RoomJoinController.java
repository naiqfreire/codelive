package com.codeliveapp.codelive_api.spectator;

import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.codeliveapp.codelive_api.auth.AuthCookies;
import com.codeliveapp.codelive_api.spectator.dto.JoinRequest;
import com.codeliveapp.codelive_api.spectator.dto.JoinResponse;

import jakarta.servlet.http.HttpServletResponse;

@RestController
@RequestMapping("/rooms")
public class RoomJoinController {

    private final RoomJoinService roomJoinService;
    private final AuthCookies authCookies;

    public RoomJoinController(RoomJoinService roomJoinService, AuthCookies authCookies) {
        this.roomJoinService = roomJoinService;
        this.authCookies = authCookies;
    }

    @PostMapping("/{code}/join")
    public ResponseEntity<JoinResponse> join(
            @PathVariable String code,
            @RequestBody(required = false) JoinRequest request,
            @CookieValue(name = AuthCookies.CLIENT_SESSION_COOKIE, required = false) String existingClientSession,
            HttpServletResponse response) {
        UUID clientSessionId = parseUuid(existingClientSession);
        if (clientSessionId == null) {
            clientSessionId = UUID.randomUUID();
        }
        RoomJoinService.JoinResult result = roomJoinService.join(
                code,
                request == null ? new JoinRequest() : request,
                clientSessionId);
        authCookies.writeSpectator(response, result.token(), clientSessionId.toString());
        return ResponseEntity.ok(new JoinResponse(result.code(), result.nickname()));
    }

    private static UUID parseUuid(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
