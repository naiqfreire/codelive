package com.codeliveapp.codelive_api.spectator;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

@Service
public class SpectatorService {

    static final int MAX_SPECTATORS = 30;
    static final int MAX_NICKNAME_LENGTH = 30;
    static final String SPECTATORS_KEY_PREFIX = "room:";
    static final String SPECTATORS_KEY_SUFFIX = ":spectators";
    static final String SESSION_KEY_PREFIX = "session:";
    static final String SESSION_KEY_SUFFIX = ":active_room";

    private final StringRedisTemplate redis;

    public SpectatorService(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public String normalizeNickname(String rawNickname) {
        if (rawNickname == null) {
            throw new InvalidNicknameException();
        }
        String nickname = rawNickname.trim();
        if (nickname.isEmpty() || nickname.length() > MAX_NICKNAME_LENGTH || nickname.chars().anyMatch(Character::isISOControl)) {
            throw new InvalidNicknameException();
        }
        return nickname;
    }

    public synchronized void join(String code, UUID clientSessionId, String nickname) {
        String field = clientSessionId.toString();
        String spectatorsKey = spectatorsKey(code);
        Map<Object, Object> spectators = redis.opsForHash().entries(spectatorsKey);
        for (Map.Entry<Object, Object> entry : spectators.entrySet()) {
            String existingNickname = Objects.toString(entry.getValue(), "");
            String existingId = Objects.toString(entry.getKey(), "");
            if (existingNickname.equalsIgnoreCase(nickname) && !existingId.equals(field)) {
                throw new NicknameTakenException();
            }
        }
        boolean alreadyInRoom = spectators.containsKey(field);
        if (!alreadyInRoom && spectators.size() >= MAX_SPECTATORS) {
            throw new RoomFullException();
        }
        String previousRoom = redis.opsForValue().get(sessionKey(clientSessionId));
        if (previousRoom != null && !previousRoom.equals(code)) {
            redis.opsForHash().delete(spectatorsKey(previousRoom), field);
        }
        redis.opsForHash().put(spectatorsKey, field, nickname);
        redis.opsForValue().set(sessionKey(clientSessionId), code);
    }

    public long countSpectators(String code) {
        Long size = redis.opsForHash().size(spectatorsKey(code));
        return size == null ? 0L : size;
    }

    public boolean isActiveSpectator(String code, UUID clientSessionId) {
        String activeRoom = redis.opsForValue().get(sessionKey(clientSessionId));
        if (!code.equals(activeRoom)) {
            return false;
        }
        return redis.opsForHash().hasKey(spectatorsKey(code), clientSessionId.toString());
    }

    public void invalidateSession(UUID clientSessionId) {
        String field = clientSessionId.toString();
        String previousRoom = redis.opsForValue().get(sessionKey(clientSessionId));
        if (previousRoom != null) {
            redis.opsForHash().delete(spectatorsKey(previousRoom), field);
        }
        redis.delete(sessionKey(clientSessionId));
    }

    public void clearRoom(String code) {
        redis.delete(spectatorsKey(code));
    }

    static String spectatorsKey(String code) {
        return SPECTATORS_KEY_PREFIX + code + SPECTATORS_KEY_SUFFIX;
    }

    static String sessionKey(UUID clientSessionId) {
        return SESSION_KEY_PREFIX + clientSessionId + SESSION_KEY_SUFFIX;
    }
}
