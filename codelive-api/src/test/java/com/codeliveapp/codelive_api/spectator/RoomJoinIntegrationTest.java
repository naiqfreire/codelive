package com.codeliveapp.codelive_api.spectator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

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
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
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
import com.codeliveapp.codelive_api.room.RoomHeartbeatService;

import io.jsonwebtoken.Jwts;
import jakarta.servlet.http.Cookie;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
class RoomJoinIntegrationTest {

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

    private static String setCookieHeader(MvcResult result, String name) {
        return result.getResponse().getHeaders(HttpHeaders.SET_COOKIE).stream()
                .filter(c -> c.startsWith(name + "="))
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

    private String createRoom(String access, String name, String mode, String password) throws Exception {
        String json = password == null
                ? "{\"name\":\"" + name + "\",\"accessMode\":\"" + mode + "\"}"
                : "{\"name\":\"" + name + "\",\"accessMode\":\"" + mode + "\",\"password\":\"" + password + "\"}";
        MvcResult result = mockMvc.perform(post("/rooms")
                .cookie(new Cookie("access_token", access))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json))
                .andReturn();
        assertThat(result.getResponse().getStatus())
                .as("create room body: %s", result.getResponse().getContentAsString())
                .isEqualTo(201);
        return extractJsonString(result.getResponse().getContentAsString(), "code");
    }

    private void activate(String access, String email, String code) {
        UUID hostId = jdbcTemplate.queryForObject(
                "SELECT id FROM users WHERE email = ?", UUID.class, email);
        heartbeatService.heartbeat(hostId, code);
    }

    private MvcResult join(String code, String nickname, String password, String clientSessionId) throws Exception {
        String json = password == null
                ? "{\"nickname\":\"" + nickname + "\"}"
                : "{\"nickname\":\"" + nickname + "\",\"password\":\"" + password + "\"}";
        var request = post("/rooms/{code}/join", code)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json);
        if (clientSessionId != null) {
            request = request.cookie(new Cookie("client_session_id", clientSessionId));
        }
        return mockMvc.perform(request).andReturn();
    }

    private static String joinOk(MvcResult result) throws Exception {
        assertThat(result.getResponse().getStatus())
                .as("join body: %s", result.getResponse().getContentAsString())
                .isEqualTo(200);
        return cookieValue(result, "spectator_token");
    }

    @Test
    void joinActivePublicRoomSetsSessionCookiesAndRedisPresence() throws Exception {
        String email = uniqueEmail("host");
        String access = register(email);
        String code = createRoom(access, "Public Room", "PUBLIC", null);
        activate(access, email, code);

        MvcResult result = join(code, "  Alice  ", null, null);
        String spectatorToken = joinOk(result);
        assertThat(result.getResponse().getContentAsString()).contains("\"nickname\":\"Alice\"");
        assertThat(result.getResponse().getContentAsString()).contains("\"code\":\"" + code + "\"");

        String spectatorCookie = setCookieHeader(result, "spectator_token");
        assertThat(spectatorCookie).contains("HttpOnly").contains("Secure").contains("SameSite=Strict");
        assertThat(spectatorCookie).doesNotContain("Max-Age");
        String clientSessionHeader = setCookieHeader(result, "client_session_id");
        assertThat(clientSessionHeader).contains("HttpOnly").contains("Secure").contains("SameSite=Strict");
        String clientSessionId = cookieValue(result, "client_session_id");

        assertThat(stringRedisTemplate.opsForHash()
                .get("room:" + code + ":spectators", clientSessionId)).isEqualTo("Alice");
        assertThat(stringRedisTemplate.opsForValue()
                .get("session:" + clientSessionId + ":active_room")).isEqualTo(code);
        assertThat(spectatorToken).isNotBlank();
    }

    @Test
    void joinUnknownRoomReturns404AndInactiveRoomReturns410() throws Exception {
        assertError(join("ZZZZ22", "Alice", null, null), 404, "ROOM_NOT_FOUND");
        MvcResult malformed = mockMvc.perform(post("/rooms/ZZZZ22/join")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{not-json"))
                .andReturn();
        assertError(malformed, 400, "INVALID_REQUEST");

        String email = uniqueEmail("host");
        String access = register(email);
        String code = createRoom(access, "Inactive Room", "PUBLIC", null);
        assertError(join(code, "Alice", null, null), 410, "ROOM_INACTIVE");
    }

    @Test
    void joinEnforcesNicknameUniquenessCaseInsensitively() throws Exception {
        String email = uniqueEmail("host");
        String access = register(email);
        String code = createRoom(access, "Unique Names", "PUBLIC", null);
        activate(access, email, code);

        MvcResult first = join(code, "Alice", null, "11111111-1111-1111-1111-111111111111");
        joinOk(first);
        assertError(join(code, "alice", null, "22222222-2222-2222-2222-222222222222"), 409, "NICKNAME_TAKEN");
        assertError(join(code, "   ", null, "33333333-3333-3333-3333-333333333333"), 400, "INVALID_NICKNAME");
    }

    @Test
    void joinPrivateRoomRequiresMatchingPassword() throws Exception {
        String email = uniqueEmail("host");
        String access = register(email);
        String code = createRoom(access, "Private Room", "PRIVATE", "supersecret");
        activate(access, email, code);

        assertError(join(code, "Alice", "wrongpassword", null), 401, "WRONG_PASSWORD");
        assertError(join(code, "Alice", null, null), 401, "WRONG_PASSWORD");
        joinOk(join(code, "Alice", "supersecret", null));
    }

    @Test
    void joinRejects31stSpectatorWithRoomFull() throws Exception {
        String email = uniqueEmail("host");
        String access = register(email);
        String code = createRoom(access, "Capacity Room", "PUBLIC", null);
        activate(access, email, code);

        for (int i = 0; i < 30; i++) {
            String sessionId = UUID.randomUUID().toString();
            joinOk(join(code, "Spectator" + i, null, sessionId));
        }
        assertError(join(code, "Spectator30", null, UUID.randomUUID().toString()), 409, "ROOM_FULL");
    }

    @Test
    void joiningNewRoomInvalidatesPriorRoomSession() throws Exception {
        String email = uniqueEmail("host");
        String access = register(email);
        String roomX = createRoom(access, "Room X", "PUBLIC", null);
        String roomY = createRoom(access, "Room Y", "PUBLIC", null);
        activate(access, email, roomX);
        activate(access, email, roomY);

        String clientSessionId = UUID.randomUUID().toString();
        MvcResult joinX = join(roomX, "Alice", null, clientSessionId);
        String tokenX = joinOk(joinX);
        joinOk(join(roomY, "Alice", null, clientSessionId));

        assertThat(stringRedisTemplate.opsForHash()
                .hasKey("room:" + roomX + ":spectators", clientSessionId)).isFalse();
        assertThat(stringRedisTemplate.opsForHash()
                .get("room:" + roomY + ":spectators", clientSessionId)).isEqualTo("Alice");
        assertThat(stringRedisTemplate.opsForValue()
                .get("session:" + clientSessionId + ":active_room")).isEqualTo(roomY);

        mockMvc.perform(get("/rooms/{code}/watch/items", roomX)
                .cookie(new Cookie("spectator_token", tokenX)))
                .andExpect(result -> assertThat(result.getResponse().getStatus()).isEqualTo(401));
    }

    @Test
    void watchEndpointsAreReadOnlyScopedToRoomAndViewerSettingsAreNotShared() throws Exception {
        String email = uniqueEmail("host");
        String access = register(email);
        String code = createRoom(access, "Watch Room", "PUBLIC", null);
        activate(access, email, code);

        MvcResult createItem = mockMvc.perform(post("/rooms/{code}/items", code)
                .cookie(new Cookie("access_token", access))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"main\",\"type\":\"FILE\",\"extension\":\"ts\"}"))
                .andReturn();
        assertThat(createItem.getResponse().getStatus()).isEqualTo(201);
        String fileId = extractJsonString(createItem.getResponse().getContentAsString(), "id");
        mockMvc.perform(put("/rooms/{code}/items/{id}/content", code, fileId)
                .cookie(new Cookie("access_token", access))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"const a = 1\"}"))
                .andExpect(result -> assertThat(result.getResponse().getStatus()).isEqualTo(200));

        MvcResult joined = join(code, "Alice", null, null);
        String spectatorToken = joinOk(joined);

        mockMvc.perform(get("/rooms/{code}/watch/items", code)
                .cookie(new Cookie("spectator_token", spectatorToken)))
                .andExpect(result -> {
                    assertThat(result.getResponse().getStatus()).isEqualTo(200);
                    assertThat(result.getResponse().getContentAsString()).contains("\"name\":\"main\"");
                });
        mockMvc.perform(get("/rooms/{code}/watch/items/{id}/content", code, fileId)
                .cookie(new Cookie("spectator_token", spectatorToken)))
                .andExpect(result -> {
                    assertThat(result.getResponse().getStatus()).isEqualTo(200);
                    assertThat(result.getResponse().getContentAsString()).contains("const a = 1");
                });

        // Spectator cannot mutate workspace or room configuration.
        mockMvc.perform(post("/rooms/{code}/items", code)
                .cookie(new Cookie("spectator_token", spectatorToken))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"hack\",\"type\":\"FILE\"}"))
                .andExpect(result -> assertThat(result.getResponse().getStatus()).isEqualTo(401));
        mockMvc.perform(put("/rooms/{code}/items/{id}/content", code, fileId)
                .cookie(new Cookie("spectator_token", spectatorToken))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"hacked\"}"))
                .andExpect(result -> assertThat(result.getResponse().getStatus()).isEqualTo(401));

        // Token is scoped to its room.
        mockMvc.perform(get("/rooms/ZZZZ22/watch/items"))
                .andExpect(result -> assertThat(result.getResponse().getStatus()).isEqualTo(401));
        mockMvc.perform(get("/rooms/ZZZZ22/watch/items")
                .cookie(new Cookie("spectator_token", spectatorToken)))
                .andExpect(result -> assertThat(result.getResponse().getStatus()).isEqualTo(403));
    }

    @Test
    void stompEditorBroadcastDeliversFileUpdateToSpectatorSubscription() throws Exception {
        String email = uniqueEmail("host");
        String access = register(email);
        String code = createRoom(access, "Broadcast Room", "PUBLIC", null);
        activate(access, email, code);

        MvcResult createItem = mockMvc.perform(post("/rooms/{code}/items", code)
                .cookie(new Cookie("access_token", access))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"main\",\"type\":\"FILE\",\"extension\":\"ts\"}"))
                .andReturn();
        String fileId = extractJsonString(createItem.getResponse().getContentAsString(), "id");
        String spectatorToken = joinOk(join(code, "Alice", null, null));

        StompSession hostSession = connectStomp("access_token=" + access);
        StompSession spectatorSession = connectStomp("spectator_token=" + spectatorToken);

        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Map<String, Object>> received = new AtomicReference<>();
        spectatorSession.subscribe("/topic/room/" + code + "/updates", new StompFrameHandler() {
            @Override
            public java.lang.reflect.Type getPayloadType(StompHeaders headers) {
                return Map.class;
            }

            @Override
            @SuppressWarnings("unchecked")
            public void handleFrame(StompHeaders headers, Object payload) {
                received.set((Map<String, Object>) payload);
                latch.countDown();
            }
        });
        Thread.sleep(100);

        hostSession.send("/app/room/" + code + "/editor", Map.of("fileId", fileId, "content", "const b = 2"));
        assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
        Map<String, Object> update = received.get();
        assertThat(update).containsEntry("fileId", fileId).containsEntry("content", "const b = 2");
        assertThat(update.get("checksum")).asString().isNotBlank();
        assertThat(update.get("timestamp")).isNotNull();

        // Spectators cannot publish editor updates.
        CountDownLatch spectatorLatch = new CountDownLatch(1);
        AtomicReference<Map<String, Object>> spectatorSent = new AtomicReference<>();
        spectatorSession.subscribe("/topic/room/" + code + "/updates", new StompFrameHandler() {
            @Override
            public java.lang.reflect.Type getPayloadType(StompHeaders headers) {
                return Map.class;
            }

            @Override
            @SuppressWarnings("unchecked")
            public void handleFrame(StompHeaders headers, Object payload) {
                spectatorSent.set((Map<String, Object>) payload);
                spectatorLatch.countDown();
            }
        });
        spectatorSession.send("/app/room/" + code + "/editor", Map.of("fileId", fileId, "content", "hacked"));
        assertThat(spectatorLatch.await(500, TimeUnit.MILLISECONDS)).isFalse();
        assertThat(spectatorSent.get()).isNull();

        hostSession.disconnect();
        spectatorSession.disconnect();
    }

    private StompSession connectStomp(String cookiePair) throws Exception {
        WebSocketStompClient client = new WebSocketStompClient(new StandardWebSocketClient());
        client.setMessageConverter(new MappingJackson2MessageConverter());
        WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
        headers.add(HttpHeaders.COOKIE, cookiePair);
        return client.connectAsync(
                "ws://localhost:" + port + "/ws-codelive",
                headers,
                new StompSessionHandlerAdapter() {})
                .get(5, TimeUnit.SECONDS);
    }

    private static void assertError(MvcResult result, int status, String code) throws Exception {
        assertThat(result.getResponse().getStatus())
                .as("body: %s", result.getResponse().getContentAsString())
                .isEqualTo(status);
        assertThat(result.getResponse().getContentAsString()).contains("\"error\":\"" + code + "\"");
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
