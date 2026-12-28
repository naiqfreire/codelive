package com.codeliveapp.codelive_api.room;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.codeliveapp.codelive_api.TestcontainersConfiguration;

import io.jsonwebtoken.Jwts;
import jakarta.servlet.http.Cookie;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class RoomLifecycleIntegrationTest {

    static final String ACCESS_SECRET = randomSecret();
    static final String REFRESH_SECRET = randomSecret();

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    StringRedisTemplate stringRedisTemplate;

    private void markActive(String roomId, String code) {
        jdbcTemplate.update("UPDATE rooms SET status = 'ACTIVE' WHERE id = ?::uuid", roomId);
        stringRedisTemplate.opsForValue().set(
                "room:" + code + ":heartbeat", Instant.now().toString(), Duration.ofSeconds(30));
    }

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

    private static List<String> setCookies(MvcResult result) {
        List<String> headers = result.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
        return headers == null ? List.of() : headers;
    }

    private static String cookieValue(MvcResult result, String name) {
        return setCookies(result).stream()
                .filter(c -> c.startsWith(name + "="))
                .map(c -> c.substring(name.length() + 1, c.indexOf(';')))
                .findFirst()
                .orElse(null);
    }

    private String registerAndGetAccessCookie(String email) throws Exception {
        MvcResult result = mockMvc.perform(post("/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"correct horse battery\"}"))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return cookieValue(result, "access_token");
    }

    private static String roomJson(String name, String accessMode, String password) {
        StringBuilder json = new StringBuilder("{\"name\":\"").append(name)
                .append("\",\"accessMode\":\"").append(accessMode).append("\"");
        if (password != null) {
            json.append(",\"password\":\"").append(password).append("\"");
        }
        return json.append("}").toString();
    }

    private MvcResult createRoom(String access, String json) throws Exception {
        return mockMvc.perform(post("/rooms")
                .cookie(new Cookie("access_token", access))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json))
                .andReturn();
    }

    @Test
    void createRoomReturnsInactiveResponseWithValidCodeAndPersists() throws Exception {
        String access = registerAndGetAccessCookie(uniqueEmail("host"));
        MvcResult result = createRoom(access, roomJson("  Math 101  ", "PUBLIC", null));

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        String body = result.getResponse().getContentAsString();
        assertThat(body).contains("\"name\":\"Math 101\"")
                .contains("\"isPrivate\":false")
                .contains("\"status\":\"INACTIVE\"")
                .doesNotContain("passwordHash")
                .doesNotContain("password_hash");

        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT id, code, name, status, is_private, password_hash FROM rooms "
                        + "WHERE code = (SELECT code FROM rooms WHERE id = ?::uuid)",
                extractJsonString(body, "id"));
        String code = (String) row.get("code");
        assertThat(code).matches("^[A-Z2-9]{6}$").doesNotContain("0", "O", "1", "I");
        assertThat(row.get("name")).isEqualTo("Math 101");
        assertThat(row.get("status")).isEqualTo("INACTIVE");
        assertThat(row.get("is_private")).isEqualTo(false);
        assertThat(row.get("password_hash")).isNull();
        assertThat(body).contains("\"code\":\"" + code + "\"");
    }

    @Test
    void generatedCodesAreUniqueAndMatchAlphabet() throws Exception {
        String access = registerAndGetAccessCookie(uniqueEmail("host"));
        for (int i = 0; i < 15; i++) {
            MvcResult result = createRoom(access, roomJson("Room " + i, "PUBLIC", null));
            assertThat(result.getResponse().getStatus()).isEqualTo(201);
            String code = extractJsonString(result.getResponse().getContentAsString(), "code");
            assertThat(code).matches("^[A-Z2-9]{6}$").doesNotContain("0", "O", "1", "I");
        }
        Integer distinct = jdbcTemplate.queryForObject(
                "SELECT count(DISTINCT code) FROM rooms", Integer.class);
        Integer total = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM rooms", Integer.class);
        assertThat(distinct).isEqualTo(total);
    }

    @Test
    void createRoomRejectsInvalidInputWith400() throws Exception {
        String access = registerAndGetAccessCookie(uniqueEmail("host"));

        MvcResult blank = createRoom(access, roomJson("   ", "PUBLIC", null));
        assertThat(blank.getResponse().getStatus()).isEqualTo(400);
        assertThat(blank.getResponse().getContentAsString()).contains("\"error\"");

        MvcResult tooLong = createRoom(access, roomJson("x".repeat(101), "PUBLIC", null));
        assertThat(tooLong.getResponse().getStatus()).isEqualTo(400);
        assertThat(tooLong.getResponse().getContentAsString()).contains("\"error\"");

        MvcResult publicWithPassword = createRoom(access, roomJson("Public Room", "PUBLIC", "password123"));
        assertThat(publicWithPassword.getResponse().getStatus()).isEqualTo(400);
        assertThat(publicWithPassword.getResponse().getContentAsString()).contains("\"error\"");

        MvcResult privateWithoutPassword = createRoom(access, roomJson("Private Room", "PRIVATE", null));
        assertThat(privateWithoutPassword.getResponse().getStatus()).isEqualTo(400);
        assertThat(privateWithoutPassword.getResponse().getContentAsString()).contains("\"error\"");

        MvcResult privateShortPassword = createRoom(access, roomJson("Private Room", "PRIVATE", "short"));
        assertThat(privateShortPassword.getResponse().getStatus()).isEqualTo(400);
        assertThat(privateShortPassword.getResponse().getContentAsString()).contains("\"error\"");
    }

    @Test
    void privateRoomHashesPasswordWithArgon2id() throws Exception {
        String access = registerAndGetAccessCookie(uniqueEmail("host"));
        String password = "s3cret-pw";
        MvcResult result = createRoom(access, roomJson("Private Lab", "PRIVATE", password));

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        String body = result.getResponse().getContentAsString();
        assertThat(body).contains("\"isPrivate\":true").doesNotContain(password);
        assertThat(body).doesNotContain("passwordHash");

        String roomId = extractJsonString(body, "id");
        String storedHash = jdbcTemplate.queryForObject(
                "SELECT password_hash FROM rooms WHERE id = ?::uuid", String.class, roomId);
        assertThat(storedHash).isNotEqualTo(password).startsWith("$argon2id$");
        assertThat(passwordEncoder.matches(password, storedHash)).isTrue();
    }

    @Test
    void lookupActiveRoomIsPublicAndNormalizesCode() throws Exception {
        String access = registerAndGetAccessCookie(uniqueEmail("host"));
        MvcResult created = createRoom(access, roomJson("Algorithms", "PUBLIC", null));
        String body = created.getResponse().getContentAsString();
        String id = extractJsonString(body, "id");
        String code = extractJsonString(body, "code");
        markActive(id, code);

        mockMvc.perform(get("/rooms/{code}/lookup", "  " + code.toLowerCase() + "  "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.name").value("Algorithms"))
                .andExpect(jsonPath("$.isPrivate").value(false))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.hostId").doesNotExist());
    }

    @Test
    void lookupInactiveAndUnknownRoomsReturnNamedErrors() throws Exception {
        String access = registerAndGetAccessCookie(uniqueEmail("host"));
        MvcResult created = createRoom(access, roomJson("Dormant", "PUBLIC", null));
        String code = extractJsonString(created.getResponse().getContentAsString(), "code");

        mockMvc.perform(get("/rooms/{code}/lookup", code))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.error").value("ROOM_INACTIVE"));

        mockMvc.perform(get("/rooms/ZZZZZZ/lookup"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("ROOM_NOT_FOUND"));
    }

    @Test
    void listOwnRoomsIncludesActiveAndInactiveAndExcludesOtherHosts() throws Exception {
        String hostAccess = registerAndGetAccessCookie(uniqueEmail("host"));
        String otherAccess = registerAndGetAccessCookie(uniqueEmail("other"));

        MvcResult activeCreated = createRoom(hostAccess, roomJson("Active Room", "PUBLIC", null));
        String activeBody = activeCreated.getResponse().getContentAsString();
        markActive(extractJsonString(activeBody, "id"), extractJsonString(activeBody, "code"));
        MvcResult inactiveCreated = createRoom(hostAccess, roomJson("Inactive Room", "PUBLIC", null));
        String inactiveCode = extractJsonString(inactiveCreated.getResponse().getContentAsString(), "code");
        MvcResult otherCreated = createRoom(otherAccess, roomJson("Other Room", "PUBLIC", null));
        String otherCode = extractJsonString(otherCreated.getResponse().getContentAsString(), "code");

        MvcResult listed = mockMvc.perform(get("/rooms")
                .cookie(new Cookie("access_token", hostAccess)))
                .andExpect(status().isOk())
                .andReturn();
        String listBody = listed.getResponse().getContentAsString();
        assertThat(listBody).contains("Active Room", "Inactive Room", "\"status\":\"ACTIVE\"",
                "\"status\":\"INACTIVE\"").doesNotContain("Other Room");
        assertThat(listBody).doesNotContain(otherCode);
        assertThat(listBody).doesNotContain("passwordHash");
        assertThat(inactiveCode).matches("^[A-Z2-9]{6}$");
    }

    @Test
    void deleteOwnerInactiveRoomCascadesWorkspaceItems() throws Exception {
        String access = registerAndGetAccessCookie(uniqueEmail("host"));
        MvcResult created = createRoom(access, roomJson("Disposable", "PUBLIC", null));
        String body = created.getResponse().getContentAsString();
        String roomId = extractJsonString(body, "id");
        String code = extractJsonString(body, "code");
        UUID itemId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO workspace_items (id, room_id, name, type, extension) VALUES (?, ?::uuid, ?, 'FILE', 'txt')",
                itemId, roomId, "notes");

        mockMvc.perform(delete("/rooms/{code}", code)
                .cookie(new Cookie("access_token", access)))
                .andExpect(status().isNoContent());

        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM rooms WHERE id = ?::uuid", Integer.class, roomId)).isZero();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM workspace_items WHERE room_id = ?::uuid", Integer.class, roomId)).isZero();
    }

    @Test
    void deleteActiveRoomReturns409AndOtherHostGets404() throws Exception {
        String hostAccess = registerAndGetAccessCookie(uniqueEmail("host"));
        String otherAccess = registerAndGetAccessCookie(uniqueEmail("other"));

        MvcResult activeCreated = createRoom(hostAccess, roomJson("Live Room", "PUBLIC", null));
        String activeBody = activeCreated.getResponse().getContentAsString();
        String activeId = extractJsonString(activeBody, "id");
        String activeCode = extractJsonString(activeBody, "code");
        markActive(activeId, activeCode);

        mockMvc.perform(delete("/rooms/{code}", activeCode)
                .cookie(new Cookie("access_token", hostAccess)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("ROOM_ACTIVE"));

        MvcResult inactiveCreated = createRoom(hostAccess, roomJson("Owned Inactive", "PUBLIC", null));
        String inactiveCode = extractJsonString(inactiveCreated.getResponse().getContentAsString(), "code");

        mockMvc.perform(delete("/rooms/{code}", inactiveCode)
                .cookie(new Cookie("access_token", otherAccess)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("ROOM_NOT_FOUND"));
    }

    @Test
    void unauthenticatedCreateListAndDeleteAreRejectedWith401() throws Exception {
        mockMvc.perform(post("/rooms")
                .contentType(MediaType.APPLICATION_JSON)
                .content(roomJson("No Auth", "PUBLIC", null)))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/rooms"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(delete("/rooms/ABCDEF"))
                .andExpect(status().isUnauthorized());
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
