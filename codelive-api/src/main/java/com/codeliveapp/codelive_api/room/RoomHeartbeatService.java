package com.codeliveapp.codelive_api.room;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RoomHeartbeatService {

    static final Duration HEARTBEAT_TTL = Duration.ofSeconds(30);
    static final String KEY_PREFIX = "room:";

    private final RoomRepository roomRepository;
    private final StringRedisTemplate stringRedisTemplate;

    public RoomHeartbeatService(RoomRepository roomRepository, StringRedisTemplate stringRedisTemplate) {
        this.roomRepository = roomRepository;
        this.stringRedisTemplate = stringRedisTemplate;
    }

    @Transactional
    public void heartbeat(UUID hostId, String rawCode) {
        String code = normalizeCode(rawCode);
        Room room = roomRepository.findByCode(code).orElseThrow(RoomNotFoundException::new);
        if (!room.getHostId().equals(hostId)) {
            throw new RoomNotFoundException();
        }
        stringRedisTemplate.opsForValue().set(key(code), Instant.now().toString(), HEARTBEAT_TTL);
        if (room.getStatus() != RoomStatus.ACTIVE) {
            roomRepository.updateStatusIfChanged(room.getId(), RoomStatus.ACTIVE, Instant.now());
        }
    }

    public boolean isHeartbeatAlive(String normalizedCode) {
        return Boolean.TRUE.equals(stringRedisTemplate.hasKey(key(normalizedCode)));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void syncStatusFromHeartbeat(Room room) {
        if (room.getStatus() == RoomStatus.ACTIVE && !isHeartbeatAlive(room.getCode())) {
            roomRepository.updateStatusIfChanged(room.getId(), RoomStatus.INACTIVE, Instant.now());
            room.setStatus(RoomStatus.INACTIVE);
        }
    }

    static String key(String code) {
        return KEY_PREFIX + code + ":heartbeat";
    }

    private static String normalizeCode(String rawCode) {
        return rawCode == null ? null : rawCode.trim().toUpperCase(Locale.ROOT);
    }
}
