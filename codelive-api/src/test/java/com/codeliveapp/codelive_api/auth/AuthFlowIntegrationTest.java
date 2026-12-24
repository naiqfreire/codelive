package com.codeliveapp.codelive_api.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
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
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.http.Cookie;
import org.springframework.context.annotation.Import;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class AuthFlowIntegrationTest {

    static final String ACCESS_SECRET = randomSecret();
    static final String REFRESH_SECRET = randomSecret();
    static final String ISSUER = "codelive";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    PasswordEncoder passwordEncoder;

    @DynamicPropertySource
    static void secrets(DynamicPropertyRegistry registry) {
        registry.add("app.security.jwt.access-secret", () -> ACCESS_SECRET);
        registry.add("app.security.jwt.refresh-secret", () -> REFRESH_SECRET);
    }

    private static String randomSecret() {
        return Base64.getEncoder().encodeToString(Jwts.SIG.HS256.key().build().getEncoded());
    }

    private MvcResult register(String email, String password) throws Exception {
        return mockMvc.perform(post("/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(email, password)))
                .andReturn();
    }

    private MvcResult login(String email, String password) throws Exception {
        return mockMvc.perform(post("/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(email, password)))
                .andReturn();
    }

    private static String json(String email, String password) {
        return "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}";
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

    private static String sha256Hex(String value) throws Exception {
        return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private UUID userId(String email) {
        return jdbcTemplate.queryForObject("SELECT id FROM users WHERE email = ?", UUID.class, email);
    }

    private static String uniqueEmail(String prefix) {
        return prefix + "-" + UUID.randomUUID() + "@example.com";
    }

    @Test
    void registerHashesPasswordSetsCookiesAndReturnsOnlyIdAndEmail() throws Exception {
        String email = uniqueEmail("host");
        String password = "correct horse battery";
        MvcResult result = register("  " + email.toUpperCase() + "  ", password);

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        String body = result.getResponse().getContentAsString();
        assertThat(body).contains("\"email\":\"" + email + "\"");
        assertThat(body).doesNotContain("access_token").doesNotContain("refresh_token")
                .doesNotContain("password").doesNotContain(password);
        Map<String, Object> parsed = jdbcTemplate.queryForMap("SELECT id, email FROM users WHERE email = ?", email);
        assertThat(body).contains("\"id\":\"" + parsed.get("id") + "\"");

        List<String> cookies = setCookies(result);
        assertThat(cookies).hasSize(2);
        String access = cookies.stream().filter(c -> c.startsWith("access_token=")).findFirst().orElseThrow();
        String refresh = cookies.stream().filter(c -> c.startsWith("refresh_token=")).findFirst().orElseThrow();
        assertThat(access).contains("Path=/", "Max-Age=900", "HttpOnly", "Secure", "SameSite=Strict");
        assertThat(refresh).contains("Path=/auth/refresh", "Max-Age=604800", "HttpOnly", "Secure", "SameSite=Strict");

        String storedHash = jdbcTemplate.queryForObject(
                "SELECT password_hash FROM users WHERE email = ?", String.class, email);
        assertThat(storedHash).isNotEqualTo(password).startsWith("$argon2id$");
        assertThat(passwordEncoder.matches(password, storedHash)).isTrue();

        String refreshJwt = cookieValue(result, "refresh_token");
        String tokenHash = jdbcTemplate.queryForObject(
                "SELECT token_hash FROM refresh_tokens WHERE user_id = ?", String.class, userId(email));
        assertThat(tokenHash).hasSize(64).matches("[0-9a-f]{64}")
                .isEqualTo(sha256Hex(refreshJwt)).isNotEqualTo(refreshJwt);
        assertThat(body).doesNotContain(refreshJwt);

        String preferences = jdbcTemplate.queryForObject(
                "SELECT preferences::text FROM user_settings WHERE user_id = ?", String.class, userId(email));
        assertThat(preferences).contains("vs-dark").contains("fontSize");
    }

    @Test
    void registerRejectsDuplicateEmailCaseAndWhitespaceInsensitive() throws Exception {
        String email = uniqueEmail("dup");
        assertThat(register(email, "correct horse battery").getResponse().getStatus()).isEqualTo(201);

        MvcResult duplicate = register("  " + email.toUpperCase() + " ", "another password");
        assertThat(duplicate.getResponse().getStatus()).isEqualTo(409);
        assertThat(duplicate.getResponse().getContentAsString())
                .isEqualTo("{\"error\":\"We couldn't create your account. Check your email and password and try again.\"}");
        assertThat(setCookies(duplicate)).isEmpty();
    }

    @Test
    void registerRejectsInvalidInputWith400() throws Exception {
        MvcResult badEmail = register("not-an-email", "correct horse battery");
        assertThat(badEmail.getResponse().getStatus()).isEqualTo(400);
        assertThat(badEmail.getResponse().getContentAsString()).contains("\"error\"");

        MvcResult shortPassword = register(uniqueEmail("short"), "short");
        assertThat(shortPassword.getResponse().getStatus()).isEqualTo(400);
        assertThat(shortPassword.getResponse().getContentAsString()).contains("\"error\"");
    }

    @Test
    void loginIssuesCookiesAndUsesGenericFailureForUnknownEmailAndWrongPassword() throws Exception {
        String email = uniqueEmail("login");
        String password = "correct horse battery";
        assertThat(register(email, password).getResponse().getStatus()).isEqualTo(201);

        MvcResult success = login(" " + email.toUpperCase() + " ", password);
        assertThat(success.getResponse().getStatus()).isEqualTo(200);
        assertThat(success.getResponse().getContentAsString()).contains(email);
        assertThat(setCookies(success)).hasSize(2);

        MvcResult wrongPassword = login(email, "wrong horse battery");
        MvcResult shortWrongPassword = login(email, "short");
        MvcResult unknownEmail = login(uniqueEmail("missing"), password);
        assertThat(wrongPassword.getResponse().getStatus()).isEqualTo(401);
        assertThat(shortWrongPassword.getResponse().getStatus()).isEqualTo(401);
        assertThat(unknownEmail.getResponse().getStatus()).isEqualTo(401);
        String expected = "{\"error\":\"Invalid email or password. Check your details and try again.\"}";
        assertThat(wrongPassword.getResponse().getContentAsString()).isEqualTo(expected);
        assertThat(shortWrongPassword.getResponse().getContentAsString()).isEqualTo(expected);
        assertThat(unknownEmail.getResponse().getContentAsString()).isEqualTo(expected);
        assertThat(setCookies(wrongPassword)).isEmpty();
        assertThat(setCookies(shortWrongPassword)).isEmpty();
        assertThat(setCookies(unknownEmail)).isEmpty();
    }

    @Test
    void meReturnsUserForValidAccessCookieAnd401Without() throws Exception {
        String email = uniqueEmail("me");
        String password = "correct horse battery";
        MvcResult registered = register(email, password);
        String access = cookieValue(registered, "access_token");
        String id = jdbcTemplate.queryForObject("SELECT id::text FROM users WHERE email = ?", String.class, email);

        mockMvc.perform(get("/auth/me").cookie(new Cookie("access_token", access)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.access_token").doesNotExist());

        mockMvc.perform(get("/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Unauthorized"));

        mockMvc.perform(get("/auth/me").cookie(new Cookie("access_token", access + "tampered")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Unauthorized"));
    }

    @Test
    void refreshRotatesTokenAndRejectsSequentialReplayWhileReplacementStaysValid() throws Exception {
        String email = uniqueEmail("rotate");
        String password = "correct horse battery";
        MvcResult registered = register(email, password);
        String oldRefresh = cookieValue(registered, "refresh_token");
        UUID userId = userId(email);
        String oldHash = sha256Hex(oldRefresh);

        MvcResult refreshed = mockMvc.perform(post("/auth/refresh")
                .cookie(new Cookie("refresh_token", oldRefresh)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email))
                .andReturn();
        List<String> rotatedCookies = setCookies(refreshed);
        assertThat(rotatedCookies).hasSize(2);
        String newRefresh = cookieValue(refreshed, "refresh_token");
        assertThat(newRefresh).isNotBlank().isNotEqualTo(oldRefresh);
        assertThat(newRefresh).doesNotContain(oldRefresh);

        Boolean oldRevoked = jdbcTemplate.queryForObject(
                "SELECT revoked FROM refresh_tokens WHERE token_hash = ?", Boolean.class, oldHash);
        assertThat(oldRevoked).isTrue();
        String newHash = sha256Hex(newRefresh);
        assertThat(newHash).isNotEqualTo(oldHash);
        Integer active = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM refresh_tokens WHERE user_id = ? AND revoked = false", Integer.class, userId);
        assertThat(active).isEqualTo(1);

        MvcResult replay = mockMvc.perform(post("/auth/refresh")
                .cookie(new Cookie("refresh_token", oldRefresh)))
                .andExpect(status().isUnauthorized())
                .andReturn();
        assertThat(setCookies(replay)).noneMatch(c -> c.startsWith("access_token=") || c.startsWith("refresh_token="));

        mockMvc.perform(post("/auth/refresh").cookie(new Cookie("refresh_token", newRefresh)))
                .andExpect(status().isOk());
    }

    @Test
    void concurrentRefreshWithSameTokenYieldsOneSuccessAndOneRejection() throws Exception {
        String email = uniqueEmail("race");
        String password = "correct horse battery";
        MvcResult registered = register(email, password);
        String refresh = cookieValue(registered, "refresh_token");
        UUID userId = userId(email);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<MvcResult>> futures = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return mockMvc.perform(post("/auth/refresh")
                            .cookie(new Cookie("refresh_token", refresh))).andReturn();
                }));
            }
            start.countDown();
            List<MvcResult> results = new ArrayList<>();
            for (Future<MvcResult> future : futures) {
                results.add(future.get());
            }

            List<MvcResult> ok = results.stream().filter(r -> r.getResponse().getStatus() == 200).toList();
            List<MvcResult> rejected = results.stream().filter(r -> r.getResponse().getStatus() == 401).toList();
            assertThat(ok).hasSize(1);
            assertThat(rejected).hasSize(1);
            assertThat(setCookies(ok.get(0))).hasSize(2);
            assertThat(setCookies(rejected.get(0)))
                    .noneMatch(c -> c.startsWith("access_token=") || c.startsWith("refresh_token="));
        } finally {
            pool.shutdownNow();
        }

        Integer active = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM refresh_tokens WHERE user_id = ? AND revoked = false", Integer.class, userId);
        assertThat(active).isEqualTo(1);
        Integer total = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM refresh_tokens WHERE user_id = ?", Integer.class, userId);
        assertThat(total).isEqualTo(2);
    }

    @Test
    void logoutRevokesAllRefreshRowsClearsCookiesAndRequiresAccessCookie() throws Exception {
        String email = uniqueEmail("logout");
        String password = "correct horse battery";
        MvcResult registered = register(email, password);
        String access = cookieValue(registered, "access_token");
        String refresh = cookieValue(registered, "refresh_token");
        UUID userId = userId(email);

        // Add a second active session row to prove logout revokes all rows for the user.
        mockMvc.perform(post("/auth/refresh").cookie(new Cookie("refresh_token", refresh)))
                .andExpect(status().isOk());

        MvcResult logout = mockMvc.perform(post("/auth/logout")
                .cookie(new Cookie("access_token", access)))
                .andExpect(status().isNoContent())
                .andReturn();
        List<String> cleared = setCookies(logout);
        assertThat(cleared).hasSize(2);
        String clearedAccess = cleared.stream().filter(c -> c.startsWith("access_token=")).findFirst().orElseThrow();
        String clearedRefresh = cleared.stream().filter(c -> c.startsWith("refresh_token=")).findFirst().orElseThrow();
        assertThat(clearedAccess).contains("Max-Age=0", "Path=/", "HttpOnly", "Secure", "SameSite=Strict");
        assertThat(clearedRefresh)
                .contains("Max-Age=0", "Path=/auth/refresh", "HttpOnly", "Secure", "SameSite=Strict");

        Integer active = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM refresh_tokens WHERE user_id = ? AND revoked = false", Integer.class, userId);
        assertThat(active).isZero();

        mockMvc.perform(post("/auth/logout"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Unauthorized"));
    }

    @Test
    void rejectedRefreshAfterLogoutSetsNoAuthCookies() throws Exception {
        String email = uniqueEmail("logout-refresh");
        String password = "correct horse battery";
        MvcResult registered = register(email, password);
        String access = cookieValue(registered, "access_token");
        String refresh = cookieValue(registered, "refresh_token");

        mockMvc.perform(post("/auth/logout").cookie(new Cookie("access_token", access)))
                .andExpect(status().isNoContent());

        MvcResult result = mockMvc.perform(post("/auth/refresh")
                .cookie(new Cookie("refresh_token", refresh)))
                .andExpect(status().isUnauthorized())
                .andReturn();
        assertThat(setCookies(result)).noneMatch(c -> c.startsWith("access_token=") || c.startsWith("refresh_token="));
    }

    @Test
    void expiredAccessTokenIsRejectedOnMe() throws Exception {
        String email = uniqueEmail("expired-access");
        String password = "correct horse battery";
        register(email, password);
        UUID userId = userId(email);

        String expired = Jwts.builder()
                .issuer(ISSUER)
                .subject(userId.toString())
                .id(UUID.randomUUID().toString())
                .issuedAt(Date.from(Instant.now().minusSeconds(3600)))
                .expiration(Date.from(Instant.now().minusSeconds(60)))
                .claim("token_type", "access")
                .signWith(secretKey(ACCESS_SECRET), Jwts.SIG.HS256)
                .compact();

        mockMvc.perform(get("/auth/me").cookie(new Cookie("access_token", expired)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Unauthorized"));
    }

    @Test
    void expiredRefreshRowIsRejectedWithNoAuthCookies() throws Exception {
        String email = uniqueEmail("expired-refresh");
        String password = "correct horse battery";
        MvcResult registered = register(email, password);
        String refresh = cookieValue(registered, "refresh_token");
        String hash = sha256Hex(refresh);

        jdbcTemplate.update("UPDATE refresh_tokens SET expires_at = ? WHERE token_hash = ?",
                java.sql.Timestamp.from(Instant.now().minusSeconds(60)), hash);

        MvcResult result = mockMvc.perform(post("/auth/refresh")
                .cookie(new Cookie("refresh_token", refresh)))
                .andExpect(status().isUnauthorized())
                .andReturn();
        assertThat(setCookies(result)).noneMatch(c -> c.startsWith("access_token=") || c.startsWith("refresh_token="));
    }

    private static javax.crypto.SecretKey secretKey(String base64) {
        return Keys.hmacShaKeyFor(Base64.getDecoder().decode(base64));
    }
}
