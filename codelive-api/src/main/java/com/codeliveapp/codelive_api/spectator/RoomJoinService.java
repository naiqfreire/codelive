package com.codeliveapp.codelive_api.spectator;

import java.util.Locale;
import java.util.UUID;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import com.codeliveapp.codelive_api.auth.JwtService;
import com.codeliveapp.codelive_api.room.Room;
import com.codeliveapp.codelive_api.room.RoomHeartbeatService;
import com.codeliveapp.codelive_api.room.RoomInactiveException;
import com.codeliveapp.codelive_api.room.RoomNotFoundException;
import com.codeliveapp.codelive_api.room.RoomRepository;
import com.codeliveapp.codelive_api.room.RoomStatus;
import com.codeliveapp.codelive_api.spectator.dto.JoinRequest;

@Service
public class RoomJoinService {

    public record JoinResult(String code, String nickname, String token) {
    }

    private final RoomRepository roomRepository;
    private final RoomHeartbeatService heartbeatService;
    private final SpectatorService spectatorService;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public RoomJoinService(
            RoomRepository roomRepository,
            RoomHeartbeatService heartbeatService,
            SpectatorService spectatorService,
            PasswordEncoder passwordEncoder,
            JwtService jwtService) {
        this.roomRepository = roomRepository;
        this.heartbeatService = heartbeatService;
        this.spectatorService = spectatorService;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    public JoinResult join(String rawCode, JoinRequest request, UUID clientSessionId) {
        String code = normalizeCode(rawCode);
        Room room = roomRepository.findByCode(code).orElseThrow(RoomNotFoundException::new);
        heartbeatService.syncStatusFromHeartbeat(room);
        if (room.getStatus() != RoomStatus.ACTIVE) {
            throw new RoomInactiveException();
        }
        String nickname = spectatorService.normalizeNickname(request.getNickname());
        if (room.isPrivate()) {
            String supplied = request.getPassword();
            if (supplied == null || supplied.isEmpty()
                    || room.getPasswordHash() == null
                    || !passwordEncoder.matches(supplied, room.getPasswordHash())) {
                throw new WrongRoomPasswordException();
            }
        }
        spectatorService.join(code, clientSessionId, nickname);
        String token = jwtService.issueSpectatorToken(clientSessionId, code, nickname);
        return new JoinResult(code, nickname, token);
    }

    private static String normalizeCode(String rawCode) {
        return rawCode == null ? null : rawCode.trim().toUpperCase(Locale.ROOT);
    }
}
