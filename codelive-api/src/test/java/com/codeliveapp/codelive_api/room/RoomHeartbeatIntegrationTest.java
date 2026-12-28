package com.codeliveapp.codelive_api.room;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

import com.codeliveapp.codelive_api.TestcontainersConfiguration;

import io.jsonwebtoken.Jwts;
import jakarta.servlet.http.Cookie;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
class RoomHeartbeatIntegrationTest {

    static final String ACCESS_SECRET = randomSecret();
    static final String REFRESH_SECRET = randomSecret();

    @LocalServerPort
    int port;

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    StringRedisTemplate stringRedisTemplate;

    @Autowired
    RoomHeartbeatService heartbeatService;

    @Autowired
    RoomStatusReconciler reconciler;

    @DynamicPropertySource
    static void secrets(DynamicPropertyRegistry registry) {
        registry.add("app.security.jwt.access-secret", () -> ACCESS_SECRET);
        registry.add("app.security.jwt.refresh-secret", () -> REFRESH_SECRET);
    }

    private static String randomSecret() {
        return Base64.getEncoder().encodeToString(Jwts.SIG.HS256.key().build().getEncoded());
    }

    private static String uniqueEmail(String prefix) {
        return prefix + "-" + UUID.randomUUID() + "@example.com";
    }

    private static String cookieValue(MvcResult result, String name) {
        return result.getResponse().getHeaders(HttpHeaders.SET_COOKIE).stream()
                .filter(c -> c.startsWith(name + "="))
                .map(c -> c.substring(name.length() + 1, c.indexOf(';')))
                .findFirst()
                .orElseThrow();
    }

    private String register(String email) throws Exception {
        MvcResult result = mockMvc.perform(post("/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"correct horse battery\"}"))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return cookieValue(result, "access_token");
    }

    private MvcResult createRoom(String access, String name) throws Exception {
        return mockMvc.perform(post("/rooms")
                .cookie(new Cookie("access_token", access))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + name + "\",\"accessMode\":\"PUBLIC\"}"))
                .andReturn();
    }

    private UUID userId(String email) {
        return jdbcTemplate.queryForObject("SELECT id FROM users WHERE email = ?", UUID.class, email);
    }

    private String roomStatus(String code) {
        return jdbcTemplate.queryForObject("SELECT status FROM rooms WHERE code = ?", String.class, code);
    }

    private StompSession connectStomp(String accessToken) throws Exception {
        WebSocketStompClient client = new WebSocketStompClient(new StandardWebSocketClient());
        WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
        if (accessToken != null) {
            headers.add(HttpHeaders.COOKIE, "access_token=" + accessToken);
        }
        return client.connectAsync(
                "ws://localhost:" + port + "/ws-codelive",
                headers,
                new StompSessionHandlerAdapter() {})
                .get(5, TimeUnit.SECONDS);
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(20);
        }
        assertThat(condition.getAsBoolean()).as("condition within 5s").isTrue();
    }

    private String key(String code) {
        return RoomHeartbeatService.KEY_PREFIX + code + ":heartbeat";
    }

    @Test
    void stompHeartbeatSetsTtlActivatesRoomAndRefreshesOnRepeat() throws Exception {
        String email = uniqueEmail("host");
        String access = register(email);
        UUID hostId = userId(email);
        MvcResult created = createRoom(access, "Heartbeat Room");
        assertThat(created.getResponse().getStatus()).isEqualTo(201);
        String body = created.getResponse().getContentAsString();
        String code = extractJsonString(body, "code");
        assertThat(roomStatus(code)).isEqualTo("INACTIVE");

        StompSession session = connectStomp(access);
        session.send("/app/room/" + code + "/heartbeat", new byte[0]);
        await(() -> Boolean.TRUE.equals(stringRedisTemplate.hasKey(key(code))));

        assertThat(roomStatus(code)).isEqualTo("ACTIVE");
        Long ttl = stringRedisTemplate.getExpire(key(code), TimeUnit.SECONDS);
        assertThat(ttl).isNotNull().isGreaterThan(25L).isLessThanOrEqualTo(30L);
        assertThat(stringRedisTemplate.opsForValue().get(key(code))).isNotBlank();

        session.disconnect();
        Thread.sleep(250);
        assertThat(roomStatus(code)).isEqualTo("ACTIVE");
        assertThat(stringRedisTemplate.hasKey(key(code))).isTrue();

        stringRedisTemplate.expire(key(code), java.time.Duration.ofSeconds(2));
        StompSession secondSession = connectStomp(access);
        secondSession.send("/app/room/" + code + "/heartbeat", new byte[0]);
        await(() -> {
            Long refreshed = stringRedisTemplate.getExpire(key(code), TimeUnit.SECONDS);
            return refreshed != null && refreshed > 25;
        });
        secondSession.disconnect();

        stringRedisTemplate.delete(key(code));
        reconciler.reconcile();
        assertThat(roomStatus(code)).isEqualTo("INACTIVE");

        heartbeatService.heartbeat(hostId, "  " + code.toLowerCase() + "  ");
        assertThat(roomStatus(code)).isEqualTo("ACTIVE");
        assertThat(stringRedisTemplate.hasKey(key(code))).isTrue();
    }

    @Test
    void lookupAndDeleteLazilySyncExpiredHeartbeatToInactive() throws Exception {
        String email = uniqueEmail("host");
        String access = register(email);
        UUID hostId = userId(email);
        MvcResult created = createRoom(access, "Stale Room");
        String body = created.getResponse().getContentAsString();
        String code = extractJsonString(body, "code");

        heartbeatService.heartbeat(hostId, code);
        assertThat(roomStatus(code)).isEqualTo("ACTIVE");
        stringRedisTemplate.delete(key(code));

        mockMvc.perform(get("/rooms/{code}/lookup", code))
                .andExpect(status().isGone());
        assertThat(roomStatus(code)).isEqualTo("INACTIVE");

        heartbeatService.heartbeat(hostId, code);
        stringRedisTemplate.delete(key(code));

        mockMvc.perform(delete("/rooms/{code}", code)
                .cookie(new Cookie("access_token", access)))
                .andExpect(status().isNoContent());
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM rooms WHERE code = ?", Integer.class, code)).isZero();
    }

    @Test
    void heartbeatRejectsNonOwnerAndUnknownRoom() throws Exception {
        String ownerEmail = uniqueEmail("owner");
        String otherEmail = uniqueEmail("other");
        String ownerAccess = register(ownerEmail);
        register(otherEmail);
        MvcResult created = createRoom(ownerAccess, "Owned Room");
        String code = extractJsonString(created.getResponse().getContentAsString(), "code");

        UUID otherId = userId(otherEmail);
        assertThatThrownBy(() -> heartbeatService.heartbeat(otherId, code))
                .isInstanceOf(RoomNotFoundException.class);
        assertThat(stringRedisTemplate.hasKey(key(code))).isFalse();
        assertThat(roomStatus(code)).isEqualTo("INACTIVE");

        UUID ownerId = userId(ownerEmail);
        assertThatThrownBy(() -> heartbeatService.heartbeat(ownerId, "ZZZZZZ"))
                .isInstanceOf(RoomNotFoundException.class);
    }

    @Test
    void unauthenticatedStompConnectIsRejectedAndNoRestStopEndpointExists() throws Exception {
        assertThatThrownBy(() -> connectStomp(null)).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> connectStomp("invalid-token")).isInstanceOf(Exception.class);

        String access = register(uniqueEmail("host"));
        MvcResult created = createRoom(access, "No Stop Room");
        String code = extractJsonString(created.getResponse().getContentAsString(), "code");
        mockMvc.perform(post("/rooms/{code}/stop", code)
                .cookie(new Cookie("access_token", access)))
                .andExpect(status().isNotFound());
    }

    private static String extractJsonString(String json, String field) {
        String marker = "\"" + field + "\":\"";
        int start = json.indexOf(marker);
        assertThat(start).as("field %s in %s", field, json).isGreaterThanOrEqualTo(0);
        int valueStart = start + marker.length();
        int end = json.indexOf('"', valueStart);
        return json.substring(valueStart, end);
    }
}
