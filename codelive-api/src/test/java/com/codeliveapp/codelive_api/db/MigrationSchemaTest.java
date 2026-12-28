package com.codeliveapp.codelive_api.db;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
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
    void flywayOwnsPhase1AndPhase2Schema() {
        List<Map<String, Object>> history = jdbcTemplate.queryForList(
                "SELECT version, success FROM flyway_schema_history WHERE version IN ('1', '2') ORDER BY version");
        assertThat(history).hasSize(2);
        assertThat(history).allSatisfy(row -> assertThat(row.get("success")).isEqualTo(true));

        List<String> tables = jdbcTemplate.queryForList(
                "SELECT table_name FROM information_schema.tables "
                        + "WHERE table_schema = 'public' AND table_type = 'BASE TABLE'",
                String.class);
        assertThat(Set.copyOf(tables)).containsExactlyInAnyOrder(
                "users", "user_settings", "refresh_tokens", "rooms", "workspace_items",
                "flyway_schema_history");
    }

    @Test
    void v2SchemaMatchesSpecContracts() {
        Map<String, Object> codeColumn = jdbcTemplate.queryForMap(
                "SELECT data_type, character_maximum_length FROM information_schema.columns "
                        + "WHERE table_name = 'rooms' AND column_name = 'code'");
        assertThat(codeColumn.get("data_type")).isEqualTo("character varying");
        assertThat(codeColumn.get("character_maximum_length")).isEqualTo(6);

        Integer codeUnique = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM information_schema.table_constraints tc "
                        + "JOIN information_schema.key_column_usage kcu "
                        + "ON tc.constraint_name = kcu.constraint_name AND tc.table_schema = kcu.table_schema "
                        + "WHERE tc.table_name = 'rooms' AND tc.constraint_type = 'UNIQUE' "
                        + "AND kcu.column_name = 'code'",
                Integer.class);
        assertThat(codeUnique).isEqualTo(1);

        String statusCheck = jdbcTemplate.queryForObject(
                "SELECT pg_get_constraintdef(c.oid) FROM pg_constraint c "
                        + "JOIN pg_class t ON t.oid = c.conrelid "
                        + "WHERE t.relname = 'rooms' AND c.contype = 'c'",
                String.class);
        assertThat(statusCheck).contains("ACTIVE").contains("INACTIVE");

        assertForeignKey("rooms", "host_id", "users", "CASCADE");
        assertForeignKey("workspace_items", "room_id", "rooms", "CASCADE");
        assertForeignKey("workspace_items", "parent_id", "workspace_items", "CASCADE");

        String passwordNullable = jdbcTemplate.queryForObject(
                "SELECT is_nullable FROM information_schema.columns "
                        + "WHERE table_name = 'rooms' AND column_name = 'password_hash'",
                String.class);
        assertThat(passwordNullable).isEqualTo("YES");

        Map<String, Object> parentColumn = jdbcTemplate.queryForMap(
                "SELECT data_type, is_nullable FROM information_schema.columns "
                        + "WHERE table_name = 'workspace_items' AND column_name = 'parent_id'");
        assertThat(parentColumn.get("data_type")).isEqualTo("uuid");
        assertThat(parentColumn.get("is_nullable")).isEqualTo("YES");

        Map<String, Object> contentColumn = jdbcTemplate.queryForMap(
                "SELECT data_type, is_nullable FROM information_schema.columns "
                        + "WHERE table_name = 'workspace_items' AND column_name = 'content'");
        assertThat(contentColumn.get("data_type")).isEqualTo("text");
        assertThat(contentColumn.get("is_nullable")).isEqualTo("YES");

        Integer siblingIndex = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM pg_indexes WHERE schemaname = 'public' "
                        + "AND tablename = 'workspace_items' "
                        + "AND indexname = 'uq_workspace_items_sibling_name'",
                Integer.class);
        assertThat(siblingIndex).isEqualTo(1);
    }

    @Test
    void siblingUniquenessIndexEnforcesD10() {
        UUID userId = UUID.randomUUID();
        UUID roomId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO users (id, email, password_hash) VALUES (?::uuid, ?, ?)",
                userId.toString(), "d10-" + userId + "@example.com", "not-a-real-hash");
        jdbcTemplate.update(
                "INSERT INTO rooms (id, host_id, code, name, status) "
                        + "VALUES (?::uuid, ?::uuid, ?, ?, 'INACTIVE')",
                roomId.toString(), userId.toString(),
                UUID.randomUUID().toString().replace("-", "").substring(0, 6).toUpperCase(Locale.ROOT),
                "Schema Room");
        try {
            insertItem(roomId, null, "Main", "FILE", "ts");
            assertThatThrownBy(() -> insertItem(roomId, null, "main", "FILE", "ts"))
                    .isInstanceOf(DataIntegrityViolationException.class);
            insertItem(roomId, null, "main", "FILE", "js");

            insertItem(roomId, null, "Docs", "FOLDER", null);
            assertThatThrownBy(() -> insertItem(roomId, null, "docs", "FOLDER", null))
                    .isInstanceOf(DataIntegrityViolationException.class);

            insertItem(roomId, null, "shared", "FILE", null);
            assertThatThrownBy(() -> insertItem(roomId, null, "shared", "FOLDER", null))
                    .isInstanceOf(DataIntegrityViolationException.class);

            insertItem(roomId, null, "a", "FOLDER", null);
            insertItem(roomId, null, "b", "FOLDER", null);
            UUID folderA = jdbcTemplate.queryForObject(
                    "SELECT id FROM workspace_items WHERE room_id = ?::uuid AND name = 'a' AND type = 'FOLDER'",
                    UUID.class, roomId.toString());
            UUID folderB = jdbcTemplate.queryForObject(
                    "SELECT id FROM workspace_items WHERE room_id = ?::uuid AND name = 'b' AND type = 'FOLDER'",
                    UUID.class, roomId.toString());
            insertItem(roomId, folderA, "index", "FILE", "ts");
            insertItem(roomId, folderB, "index", "FILE", "ts");
        } finally {
            jdbcTemplate.update("DELETE FROM rooms WHERE id = ?::uuid", roomId.toString());
            jdbcTemplate.update("DELETE FROM users WHERE id = ?::uuid", userId.toString());
        }
    }

    private void assertForeignKey(String table, String column, String refTable, String deleteRule) {
        Map<String, Object> fk = jdbcTemplate.queryForMap(
                "SELECT rc.delete_rule, ccu.table_name AS ref_table "
                        + "FROM information_schema.referential_constraints rc "
                        + "JOIN information_schema.key_column_usage kcu "
                        + "ON rc.constraint_name = kcu.constraint_name "
                        + "AND rc.constraint_schema = kcu.constraint_schema "
                        + "JOIN information_schema.constraint_column_usage ccu "
                        + "ON rc.unique_constraint_name = ccu.constraint_name "
                        + "AND rc.unique_constraint_schema = ccu.constraint_schema "
                        + "WHERE kcu.table_name = ? AND kcu.column_name = ?",
                table, column);
        assertThat(fk.get("ref_table")).isEqualTo(refTable);
        assertThat(fk.get("delete_rule")).isEqualTo(deleteRule);
    }

    private void insertItem(UUID roomId, UUID parentId, String name, String type, String extension) {
        jdbcTemplate.update(
                "INSERT INTO workspace_items (id, room_id, parent_id, name, type, extension) "
                        + "VALUES (?::uuid, ?::uuid, ?::uuid, ?, ?, ?)",
                UUID.randomUUID().toString(),
                roomId.toString(),
                parentId == null ? null : parentId.toString(),
                name,
                type,
                extension);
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
