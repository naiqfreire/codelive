package com.codeliveapp.codelive_api.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.codeliveapp.codelive_api.TestcontainersConfiguration;

import io.jsonwebtoken.Jwts;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class PasswordAndTokenHashingTest {

    static final String ACCESS_SECRET = Base64.getEncoder()
            .encodeToString(Jwts.SIG.HS256.key().build().getEncoded());
    static final String REFRESH_SECRET = Base64.getEncoder()
            .encodeToString(Jwts.SIG.HS256.key().build().getEncoded());

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @DynamicPropertySource
    static void secrets(DynamicPropertyRegistry registry) {
        registry.add("app.security.jwt.access-secret", () -> ACCESS_SECRET);
        registry.add("app.security.jwt.refresh-secret", () -> REFRESH_SECRET);
    }

    @Test
    void passwordEncoderIsArgon2idAtOwaspMinimum() {
        assertThat(passwordEncoder).isInstanceOf(Argon2PasswordEncoder.class);

        String encoded = passwordEncoder.encode("correct horse battery");
        assertThat(encoded).startsWith("$argon2id$").contains("m=19456,t=2,p=1");
        assertThat(encoded).isNotEqualTo("correct horse battery");
        assertThat(passwordEncoder.matches("correct horse battery", encoded)).isTrue();
        assertThat(passwordEncoder.matches("wrong horse battery", encoded)).isFalse();
    }

    @Test
    void refreshTokenHashIsSha256OfCookieJwtAndRotatesOnRefresh() throws Exception {
        String email = "hash-" + UUID.randomUUID() + "@example.com";
        String password = "correct horse battery";
        MvcResult registered = mockMvc.perform(post("/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"))
                .andReturn();
        assertThat(registered.getResponse().getStatus()).isEqualTo(201);

        String refreshJwt = registered.getResponse().getHeaders(HttpHeaders.SET_COOKIE).stream()
                .filter(c -> c.startsWith("refresh_token="))
                .map(c -> c.substring("refresh_token=".length(), c.indexOf(';')))
                .findFirst()
                .orElseThrow();
        String expectedHash = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(refreshJwt.getBytes(StandardCharsets.UTF_8)));

        UUID userId = jdbcTemplate.queryForObject("SELECT id FROM users WHERE email = ?", UUID.class, email);
        String storedHash = jdbcTemplate.queryForObject(
                "SELECT token_hash FROM refresh_tokens WHERE user_id = ?", String.class, userId);
        assertThat(storedHash).isEqualTo(expectedHash).hasSize(64).matches("[0-9a-f]{64}");

        String passwordHash = jdbcTemplate.queryForObject(
                "SELECT password_hash FROM users WHERE id = ?", String.class, userId);
        assertThat(passwordHash).startsWith("$argon2id$").isNotEqualTo(password);
        assertThat(registered.getResponse().getContentAsString()).doesNotContain(refreshJwt);

        MvcResult refreshed = mockMvc.perform(post("/auth/refresh")
                .cookie(new jakarta.servlet.http.Cookie("refresh_token", refreshJwt)))
                .andReturn();
        assertThat(refreshed.getResponse().getStatus()).isEqualTo(200);
        Boolean oldRevoked = jdbcTemplate.queryForObject(
                "SELECT revoked FROM refresh_tokens WHERE token_hash = ?", Boolean.class, storedHash);
        assertThat(oldRevoked).isTrue();
        Integer active = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM refresh_tokens WHERE user_id = ? AND revoked = false", Integer.class, userId);
        assertThat(active).isEqualTo(1);
    }
}
