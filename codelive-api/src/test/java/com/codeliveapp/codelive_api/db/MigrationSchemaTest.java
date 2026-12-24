package com.codeliveapp.codelive_api.db;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.codeliveapp.codelive_api.TestcontainersConfiguration;

import io.jsonwebtoken.Jwts;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class MigrationSchemaTest {

    static final String ACCESS_SECRET = Base64.getEncoder()
            .encodeToString(Jwts.SIG.HS256.key().build().getEncoded());
    static final String REFRESH_SECRET = Base64.getEncoder()
            .encodeToString(Jwts.SIG.HS256.key().build().getEncoded());

    @DynamicPropertySource
    static void secrets(DynamicPropertyRegistry registry) {
        registry.add("app.security.jwt.access-secret", () -> ACCESS_SECRET);
        registry.add("app.security.jwt.refresh-secret", () -> REFRESH_SECRET);
    }

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Test
    void flywayV1OwnsExactlyThePhase1AuthSchema() {
        List<Map<String, Object>> history = jdbcTemplate.queryForList(
                "SELECT version, success FROM flyway_schema_history WHERE version = '1'");
        assertThat(history).hasSize(1);
        assertThat(history.get(0).get("success")).isEqualTo(true);

        List<String> tables = jdbcTemplate.queryForList(
                "SELECT table_name FROM information_schema.tables "
                        + "WHERE table_schema = 'public' AND table_type = 'BASE TABLE'",
                String.class);
        assertThat(Set.copyOf(tables)).containsExactlyInAnyOrder(
                "users", "user_settings", "refresh_tokens", "flyway_schema_history");
        assertThat(tables).doesNotContain("rooms", "workspace_items");
    }

    @Test
    void constraintsAndColumnTypesMatchSpec() {
        String passwordNullable = jdbcTemplate.queryForObject(
                "SELECT is_nullable FROM information_schema.columns "
                        + "WHERE table_name = 'users' AND column_name = 'password_hash'",
                String.class);
        assertThat(passwordNullable).isEqualTo("NO");
        Integer passwordLength = jdbcTemplate.queryForObject(
                "SELECT character_maximum_length FROM information_schema.columns "
                        + "WHERE table_name = 'users' AND column_name = 'password_hash'",
                Integer.class);
        assertThat(passwordLength).isEqualTo(255);

        Integer emailUnique = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM information_schema.table_constraints tc "
                        + "JOIN information_schema.key_column_usage kcu "
                        + "ON tc.constraint_name = kcu.constraint_name AND tc.table_schema = kcu.table_schema "
                        + "WHERE tc.table_name = 'users' AND tc.constraint_type = 'UNIQUE' "
                        + "AND kcu.column_name = 'email'",
                Integer.class);
        assertThat(emailUnique).isEqualTo(1);

        Map<String, Object> tokenHash = jdbcTemplate.queryForMap(
                "SELECT data_type, character_maximum_length FROM information_schema.columns "
                        + "WHERE table_name = 'refresh_tokens' AND column_name = 'token_hash'");
        assertThat(tokenHash.get("data_type")).isEqualTo("character varying");
        assertThat(tokenHash.get("character_maximum_length")).isEqualTo(64);

        Integer tokenHashUnique = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM information_schema.table_constraints tc "
                        + "JOIN information_schema.key_column_usage kcu "
                        + "ON tc.constraint_name = kcu.constraint_name AND tc.table_schema = kcu.table_schema "
                        + "WHERE tc.table_name = 'refresh_tokens' AND tc.constraint_type = 'UNIQUE' "
                        + "AND kcu.column_name = 'token_hash'",
                Integer.class);
        assertThat(tokenHashUnique).isEqualTo(1);

        Integer refreshFk = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM information_schema.table_constraints tc "
                        + "JOIN information_schema.key_column_usage kcu "
                        + "ON tc.constraint_name = kcu.constraint_name AND tc.table_schema = kcu.table_schema "
                        + "WHERE tc.table_name = 'refresh_tokens' AND tc.constraint_type = 'FOREIGN KEY' "
                        + "AND kcu.column_name = 'user_id'",
                Integer.class);
        assertThat(refreshFk).isEqualTo(1);

        Integer settingsFk = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM information_schema.table_constraints tc "
                        + "JOIN information_schema.key_column_usage kcu "
                        + "ON tc.constraint_name = kcu.constraint_name AND tc.table_schema = kcu.table_schema "
                        + "WHERE tc.table_name = 'user_settings' AND tc.constraint_type = 'FOREIGN KEY' "
                        + "AND kcu.column_name = 'user_id'",
                Integer.class);
        assertThat(settingsFk).isEqualTo(1);
    }

    @Test
    void userSettingsPreferencesDefaultToDocumentedJsonb() {
        UUID userId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO users (id, email, password_hash) VALUES (?, ?, ?)",
                userId, "schema-" + userId + "@example.com", "not-a-real-hash");
        jdbcTemplate.update("INSERT INTO user_settings (user_id) VALUES (?)", userId);

        Map<String, Object> prefs = jdbcTemplate.queryForMap(
                "SELECT preferences->>'theme' AS theme, preferences->>'fontSize' AS font_size, "
                        + "preferences->>'minimap' AS minimap, preferences->>'tabSize' AS tab_size "
                        + "FROM user_settings WHERE user_id = ?",
                userId);
        assertThat(prefs.get("theme")).isEqualTo("vs-dark");
        assertThat(prefs.get("font_size")).isEqualTo("14");
        assertThat(prefs.get("minimap")).isEqualTo("true");
        assertThat(prefs.get("tab_size")).isEqualTo("2");
    }
}
