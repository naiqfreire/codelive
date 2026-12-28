package com.codeliveapp.codelive_api.room;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.codeliveapp.codelive_api.room.dto.CreateRoomRequest;
import com.codeliveapp.codelive_api.room.dto.CreateRoomRequest.AccessMode;
import com.codeliveapp.codelive_api.room.dto.RoomLookupResponse;

@Service
public class RoomService {

    private static final int MAX_CODE_ATTEMPTS = 20;

    public static class InvalidRoomRequestException extends RuntimeException {
    }

    private final RoomRepository roomRepository;
    private final RoomCodeGenerator roomCodeGenerator;
    private final PasswordEncoder passwordEncoder;
    private final RoomHeartbeatService heartbeatService;
    private final TransactionTemplate transactionTemplate;

    public RoomService(
            RoomRepository roomRepository,
            RoomCodeGenerator roomCodeGenerator,
            PasswordEncoder passwordEncoder,
            RoomHeartbeatService heartbeatService,
            PlatformTransactionManager transactionManager) {
        this.roomRepository = roomRepository;
        this.roomCodeGenerator = roomCodeGenerator;
        this.passwordEncoder = passwordEncoder;
        this.heartbeatService = heartbeatService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public Room createRoom(UUID hostId, CreateRoomRequest request) {
        String name = request.getName();
        if (name == null || name.isBlank() || name.length() > 100) {
            throw new InvalidRoomRequestException();
        }
        AccessMode mode = request.getAccessMode();
        if (mode == null) {
            throw new InvalidRoomRequestException();
        }
        String passwordHash = resolvePasswordHash(mode, request.getPassword());

        for (int attempt = 0; attempt < MAX_CODE_ATTEMPTS; attempt++) {
            String code = roomCodeGenerator.nextCode();
            if (roomRepository.existsByCode(code)) {
                continue;
            }
            Instant now = Instant.now();
            Room room = new Room(
                    UUID.randomUUID(),
                    hostId,
                    code,
                    name,
                    mode == AccessMode.PRIVATE,
                    passwordHash,
                    RoomStatus.INACTIVE,
                    now,
                    now);
            try {
                return transactionTemplate.execute(status -> roomRepository.saveAndFlush(room));
            } catch (DataIntegrityViolationException ex) {
                if (attempt == MAX_CODE_ATTEMPTS - 1) {
                    throw ex;
                }
            }
        }
        throw new IllegalStateException("Unable to generate a unique room code");
    }

    @Transactional(readOnly = true)
    public List<Room> listOwnRooms(UUID hostId) {
        return roomRepository.findByHostIdOrderByCreatedAtDesc(hostId);
    }

    @Transactional
    public RoomLookupResponse lookupRoom(String rawCode) {
        Room room = roomRepository.findByCode(normalizeCode(rawCode))
                .orElseThrow(RoomNotFoundException::new);
        heartbeatService.syncStatusFromHeartbeat(room);
        if (room.getStatus() != RoomStatus.ACTIVE) {
            throw new RoomInactiveException();
        }
        return RoomLookupResponse.from(room);
    }

    @Transactional
    public void deleteRoom(UUID hostId, String rawCode) {
        Room room = roomRepository.findByCode(normalizeCode(rawCode))
                .orElseThrow(RoomNotFoundException::new);
        if (!room.getHostId().equals(hostId)) {
            throw new RoomNotFoundException();
        }
        heartbeatService.syncStatusFromHeartbeat(room);
        if (room.getStatus() == RoomStatus.ACTIVE) {
            throw new RoomActiveException();
        }
        roomRepository.deleteById(room.getId());
    }

    private String resolvePasswordHash(AccessMode mode, String password) {
        if (mode == AccessMode.PUBLIC) {
            if (password != null) {
                throw new InvalidRoomRequestException();
            }
            return null;
        }
        if (password == null || password.length() < 8 || password.length() > 128) {
            throw new InvalidRoomRequestException();
        }
        return passwordEncoder.encode(password);
    }

    private static String normalizeCode(String rawCode) {
        return rawCode == null ? null : rawCode.trim().toUpperCase(Locale.ROOT);
    }
}
