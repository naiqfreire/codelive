package com.codeliveapp.codelive_api.workspace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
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
class WorkspaceIntegrationTest {

    static final String ACCESS_SECRET = randomSecret();
    static final String REFRESH_SECRET = randomSecret();

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbcTemplate;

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

    private String createRoom(String access, String name) throws Exception {
        MvcResult result = mockMvc.perform(post("/rooms")
                .cookie(new Cookie("access_token", access))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + name + "\",\"accessMode\":\"PUBLIC\"}"))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return extractJsonString(result.getResponse().getContentAsString(), "code");
    }

    private MvcResult createItem(
            String access, String code, String name, String type, String parentId, String extension) throws Exception {
        StringBuilder json = new StringBuilder("{\"name\":").append(escapeJson(name))
                .append(",\"type\":\"").append(type).append("\"");
        if (parentId != null) {
            json.append(",\"parentId\":\"").append(parentId).append("\"");
        }
        if (extension != null) {
            json.append(",\"extension\":\"").append(extension).append("\"");
        }
        json.append("}");
        return mockMvc.perform(post("/rooms/{code}/items", code)
                .cookie(new Cookie("access_token", access))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.toString()))
                .andReturn();
    }

    private String createItemOk(
            String access, String code, String name, String type, String parentId, String extension) throws Exception {
        MvcResult result = createItem(access, code, name, type, parentId, extension);
        assertThat(result.getResponse().getStatus())
                .as("create %s %s: %s", type, name, result.getResponse().getContentAsString())
                .isEqualTo(201);
        return extractJsonString(result.getResponse().getContentAsString(), "id");
    }

    private MvcResult renameItem(String access, String code, String id, String name) throws Exception {
        return mockMvc.perform(patch("/rooms/{code}/items/{id}", code, id)
                .cookie(new Cookie("access_token", access))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":" + escapeJson(name) + "}"))
                .andReturn();
    }

    private MvcResult moveItem(String access, String code, String id, String parentId) throws Exception {
        String parent = parentId == null ? "null" : "\"" + parentId + "\"";
        return mockMvc.perform(post("/rooms/{code}/items/{id}/move", code, id)
                .cookie(new Cookie("access_token", access))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"parentId\":" + parent + "}"))
                .andReturn();
    }

    private MvcResult deleteItem(String access, String code, String id) throws Exception {
        return mockMvc.perform(delete("/rooms/{code}/items/{id}", code, id)
                .cookie(new Cookie("access_token", access)))
                .andReturn();
    }

    private MvcResult saveContent(String access, String code, String id, String content) throws Exception {
        return mockMvc.perform(put("/rooms/{code}/items/{id}/content", code, id)
                .cookie(new Cookie("access_token", access))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":" + escapeJson(content) + "}"))
                .andReturn();
    }

    private static void assertError(MvcResult result, int status, String code) throws Exception {
        assertThat(result.getResponse().getStatus())
                .as("body: %s", result.getResponse().getContentAsString())
                .isEqualTo(status);
        assertThat(result.getResponse().getContentAsString()).contains("\"error\":\"" + code + "\"");
    }

    @Test
    void createFileAndFolderAndReadMetadataOnlyTree() throws Exception {
        String access = register(uniqueEmail("host"));
        String code = createRoom(access, "Tree Room");

        MvcResult folder = createItem(access, code, "Docs", "FOLDER", null, null);
        assertThat(folder.getResponse().getStatus()).isEqualTo(201);
        String folderBody = folder.getResponse().getContentAsString();
        assertThat(folderBody).contains("\"name\":\"Docs\"", "\"type\":\"FOLDER\"", "\"extension\":null");
        String folderId = extractJsonString(folderBody, "id");

        MvcResult file = createItem(access, code, "Main.ts", "FILE", null, null);
        assertThat(file.getResponse().getStatus()).isEqualTo(201);
        String fileBody = file.getResponse().getContentAsString();
        assertThat(fileBody).contains("\"name\":\"Main\"", "\"type\":\"FILE\"", "\"extension\":\"ts\"");
        String fileId = extractJsonString(fileBody, "id");

        assertThat(jdbcTemplate.queryForMap(
                "SELECT name, type, extension, content FROM workspace_items WHERE id = ?::uuid", fileId))
                .containsEntry("name", "Main")
                .containsEntry("type", "FILE")
                .containsEntry("extension", "ts")
                .containsEntry("content", null);

        String nestedId = createItemOk(access, code, "Util.ts", "FILE", folderId, null);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT parent_id::text FROM workspace_items WHERE id = ?::uuid", String.class, nestedId))
                .isEqualTo(folderId);

        assertThat(saveContent(access, code, fileId, "secret-content-marker").getResponse().getStatus()).isEqualTo(200);

        MvcResult tree = mockMvc.perform(get("/rooms/{code}/items", code)
                .cookie(new Cookie("access_token", access)))
                .andExpect(status().isOk())
                .andReturn();
        String treeBody = tree.getResponse().getContentAsString();
        assertThat(treeBody)
                .contains(folderId, fileId, nestedId)
                .doesNotContain("\"content\"")
                .doesNotContain("secret-content-marker");
    }

    @Test
    void treeOrdersFoldersFirstThenCaseInsensitiveName() throws Exception {
        String access = register(uniqueEmail("host"));
        String code = createRoom(access, "Order Room");
        createItemOk(access, code, "b.ts", "FILE", null, null);
        createItemOk(access, code, "Zed", "FOLDER", null, null);
        createItemOk(access, code, "A.ts", "FILE", null, null);
        createItemOk(access, code, "alpha", "FOLDER", null, null);

        mockMvc.perform(get("/rooms/{code}/items", code)
                .cookie(new Cookie("access_token", access)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(4))
                .andExpect(jsonPath("$.items[0].name").value("alpha"))
                .andExpect(jsonPath("$.items[0].type").value("FOLDER"))
                .andExpect(jsonPath("$.items[1].name").value("Zed"))
                .andExpect(jsonPath("$.items[1].type").value("FOLDER"))
                .andExpect(jsonPath("$.items[2].name").value("A"))
                .andExpect(jsonPath("$.items[2].extension").value("ts"))
                .andExpect(jsonPath("$.items[3].name").value("b"))
                .andExpect(jsonPath("$.items[3].extension").value("ts"));
    }

    @Test
    void roomHoldsAtMostFiftyItemsAndDeleteFreesCapacity() throws Exception {
        String access = register(uniqueEmail("host"));
        String code = createRoom(access, "Cap Room");
        String firstId = null;
        for (int i = 0; i < 50; i++) {
            String id = createItemOk(access, code, "file" + i + ".txt", "FILE", null, null);
            if (i == 0) {
                firstId = id;
            }
        }
        assertError(createItem(access, code, "overflow.txt", "FILE", null, null), 400, "LIMIT_EXCEEDED");

        assertThat(deleteItem(access, code, firstId).getResponse().getStatus()).isEqualTo(204);
        createItemOk(access, code, "fresh.txt", "FILE", null, null);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM workspace_items WHERE room_id = (SELECT id FROM rooms WHERE code = ?)",
                Integer.class, code)).isEqualTo(50);
    }

    @Test
    void d10SiblingUniquenessRules() throws Exception {
        String access = register(uniqueEmail("host"));
        String code = createRoom(access, "Unique Room");

        createItemOk(access, code, "Main.ts", "FILE", null, null);
        assertError(createItem(access, code, "main.ts", "FILE", null, null), 409, "NAME_CONFLICT");
        createItemOk(access, code, "main.js", "FILE", null, null);
        createItemOk(access, code, "README.md", "FILE", null, null);
        assertError(createItem(access, code, "readme.MD", "FILE", null, null), 409, "NAME_CONFLICT");

        createItemOk(access, code, "Docs", "FOLDER", null, null);
        assertError(createItem(access, code, "docs", "FOLDER", null, null), 409, "NAME_CONFLICT");

        createItemOk(access, code, "main", "FILE", null, null);
        assertError(createItem(access, code, "main", "FOLDER", null, null), 409, "NAME_CONFLICT");
        assertError(createItem(access, code, "MAIN", "FOLDER", null, null), 409, "NAME_CONFLICT");
        assertError(createItem(access, code, "main.ts", "FOLDER", null, null), 409, "NAME_CONFLICT");

        String notesId = createItemOk(access, code, "notes", "FILE", null, "txt");
        assertThat(jdbcTemplate.queryForMap(
                "SELECT name, extension FROM workspace_items WHERE id = ?::uuid", notesId))
                .containsEntry("name", "notes")
                .containsEntry("extension", "txt");
        assertError(createItem(access, code, "notes.txt", "FILE", null, null), 409, "NAME_CONFLICT");

        String sub1 = createItemOk(access, code, "Sub1", "FOLDER", null, null);
        String sub2 = createItemOk(access, code, "Sub2", "FOLDER", null, null);
        createItemOk(access, code, "shared.ts", "FILE", sub1, null);
        createItemOk(access, code, "shared.ts", "FILE", sub2, null);
    }

    @Test
    void concurrentSameNameCreateYieldsOneSuccessAndOneConflict() throws Exception {
        String access = register(uniqueEmail("host"));
        String code = createRoom(access, "Race Room");

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<MvcResult>> futures = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return createItem(access, code, "Race.ts", "FILE", null, null);
                }));
            }
            start.countDown();
            List<MvcResult> results = new ArrayList<>();
            for (Future<MvcResult> future : futures) {
                results.add(future.get());
            }
            List<MvcResult> created = results.stream()
                    .filter(r -> r.getResponse().getStatus() == 201)
                    .toList();
            List<MvcResult> conflicted = results.stream()
                    .filter(r -> r.getResponse().getStatus() == 409)
                    .toList();
            assertThat(created).hasSize(1);
            assertThat(conflicted).hasSize(1);
            assertThat(conflicted.get(0).getResponse().getContentAsString())
                    .contains("\"error\":\"NAME_CONFLICT\"");
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM workspace_items WHERE room_id = (SELECT id FROM rooms WHERE code = ?)",
                Integer.class, code)).isEqualTo(1);
    }

    @Test
    void createRejectsInvalidInputAndUnauthenticatedRequests() throws Exception {
        String access = register(uniqueEmail("host"));
        String code = createRoom(access, "Validation Room");

        assertError(createItem(access, code, "   ", "FILE", null, null), 400, "Invalid request");
        assertError(createItem(access, code, "a/b.ts", "FILE", null, null), 400, "Invalid request");
        assertError(createItem(access, code, "x".repeat(256), "FILE", null, null), 400, "Invalid request");

        String fileId = createItemOk(access, code, "base.ts", "FILE", null, null);
        assertError(createItem(access, code, "child", "FOLDER", fileId, null), 400, "Invalid request");
        assertError(createItem(access, code, "orphan.ts", "FILE", UUID.randomUUID().toString(), null),
                404, "WORKSPACE_ITEM_NOT_FOUND");
        assertError(createItem(access, "ZZZZZZ", "orphan.ts", "FILE", null, null),
                404, "WORKSPACE_ITEM_NOT_FOUND");

        mockMvc.perform(get("/rooms/{code}/items", code)).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/rooms/{code}/items", code)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"x.ts\",\"type\":\"FILE\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(patch("/rooms/{code}/items/{id}", code, fileId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"y.ts\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/rooms/{code}/items/{id}/move", code, fileId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"parentId\":null}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/rooms/{code}/items/{id}", code, fileId))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/rooms/{code}/items/{id}/content", code, fileId))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(put("/rooms/{code}/items/{id}/content", code, fileId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"x\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void renameRespectsUniquenessAndHandlesExtensions() throws Exception {
        String access = register(uniqueEmail("host"));
        String code = createRoom(access, "Rename Room");
        String fileId = createItemOk(access, code, "Main.ts", "FILE", null, null);
        String siblingId = createItemOk(access, code, "Sibling.ts", "FILE", null, null);

        MvcResult renamed = renameItem(access, code, fileId, "App.ts");
        assertThat(renamed.getResponse().getStatus()).isEqualTo(200);
        assertThat(renamed.getResponse().getContentAsString())
                .contains("\"name\":\"App\"", "\"extension\":\"ts\"");
        assertThat(renameItem(access, code, fileId, "App.ts").getResponse().getStatus()).isEqualTo(200);
        assertError(renameItem(access, code, fileId, "sibling.ts"), 409, "NAME_CONFLICT");
        assertError(renameItem(access, code, siblingId, "app.ts"), 409, "NAME_CONFLICT");

        MvcResult extensionless = renameItem(access, code, fileId, "Readme");
        assertThat(extensionless.getResponse().getStatus()).isEqualTo(200);
        assertThat(extensionless.getResponse().getContentAsString())
                .contains("\"name\":\"Readme\"", "\"extension\":null");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT extension FROM workspace_items WHERE id = ?::uuid", String.class, fileId)).isNull();

        String folderId = createItemOk(access, code, "Docs", "FOLDER", null, null);
        String otherFolderId = createItemOk(access, code, "Other", "FOLDER", null, null);
        MvcResult folderRenamed = renameItem(access, code, folderId, "docs");
        assertThat(folderRenamed.getResponse().getStatus()).isEqualTo(200);
        assertError(renameItem(access, code, otherFolderId, "DOCS"), 409, "NAME_CONFLICT");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT extension FROM workspace_items WHERE id = ?::uuid", String.class, folderId)).isNull();

        assertError(renameItem(access, code, fileId, "bad/name"), 400, "Invalid request");
        assertError(renameItem(access, code, UUID.randomUUID().toString(), "ok.ts"),
                404, "WORKSPACE_ITEM_NOT_FOUND");
    }

    @Test
    void moveValidatesCyclesTargetsAndCollisions() throws Exception {
        String access = register(uniqueEmail("host"));
        String code = createRoom(access, "Move Room");
        String folderA = createItemOk(access, code, "A", "FOLDER", null, null);
        String folderB = createItemOk(access, code, "B", "FOLDER", folderA, null);
        String folderC = createItemOk(access, code, "C", "FOLDER", folderB, null);
        String fileF = createItemOk(access, code, "F.ts", "FILE", folderA, null);
        String freeFolder = createItemOk(access, code, "Free", "FOLDER", null, null);

        assertError(moveItem(access, code, folderA, folderA), 409, "INVALID_MOVE");
        assertError(moveItem(access, code, folderA, folderC), 409, "INVALID_MOVE");
        assertError(moveItem(access, code, folderB, folderB), 409, "INVALID_MOVE");
        assertError(moveItem(access, code, folderA, null), 409, "INVALID_MOVE");

        MvcResult moved = moveItem(access, code, fileF, freeFolder);
        assertThat(moved.getResponse().getStatus()).isEqualTo(200);
        assertThat(moved.getResponse().getContentAsString()).contains("\"parentId\":\"" + freeFolder + "\"");
        MvcResult movedToRoot = moveItem(access, code, fileF, null);
        assertThat(movedToRoot.getResponse().getStatus()).isEqualTo(200);
        assertThat(movedToRoot.getResponse().getContentAsString()).contains("\"parentId\":null");
        assertError(moveItem(access, code, fileF, null), 409, "INVALID_MOVE");
    }

    @Test
    void moveRejectsFileTargetCollisionAndMissingTarget() throws Exception {
        String access = register(uniqueEmail("host"));
        String code = createRoom(access, "Move Conflict Room");
        String folderA = createItemOk(access, code, "A", "FOLDER", null, null);
        String folderB = createItemOk(access, code, "B", "FOLDER", null, null);
        String fileInA = createItemOk(access, code, "x.ts", "FILE", folderA, null);
        createItemOk(access, code, "X.ts", "FILE", folderB, null);
        String fileG = createItemOk(access, code, "G.ts", "FILE", null, null);

        assertError(moveItem(access, code, fileInA, folderB), 409, "NAME_CONFLICT");
        assertError(moveItem(access, code, fileInA, fileG), 400, "Invalid request");
        assertError(moveItem(access, code, fileG, UUID.randomUUID().toString()), 404, "WORKSPACE_ITEM_NOT_FOUND");
        assertError(moveItem(access, code, UUID.randomUUID().toString(), folderA), 404, "WORKSPACE_ITEM_NOT_FOUND");

        MvcResult movedOk = moveItem(access, code, fileInA, null);
        assertThat(movedOk.getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void deleteFolderCascadesDescendantsAndFreesCapacity() throws Exception {
        String access = register(uniqueEmail("host"));
        String code = createRoom(access, "Cascade Room");
        String rootFolder = createItemOk(access, code, "Root", "FOLDER", null, null);
        String subFolder = createItemOk(access, code, "Sub", "FOLDER", rootFolder, null);
        String nestedFile = createItemOk(access, code, "nested.ts", "FILE", subFolder, null);
        for (int i = 0; i < 46; i++) {
            createItemOk(access, code, "f" + i + ".ts", "FILE", rootFolder, null);
        }
        String survivor = createItemOk(access, code, "survivor.ts", "FILE", null, null);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM workspace_items WHERE room_id = (SELECT id FROM rooms WHERE code = ?)",
                Integer.class, code)).isEqualTo(50);
        assertError(createItem(access, code, "overflow.ts", "FILE", null, null), 400, "LIMIT_EXCEEDED");

        assertThat(deleteItem(access, code, rootFolder).getResponse().getStatus()).isEqualTo(204);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM workspace_items WHERE room_id = (SELECT id FROM rooms WHERE code = ?)",
                Integer.class, code)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM workspace_items WHERE id = ?::uuid", Integer.class, survivor)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM workspace_items WHERE id = ?::uuid", Integer.class, nestedFile)).isZero();

        createItemOk(access, code, "fresh.ts", "FILE", null, null);
        assertError(deleteItem(access, code, UUID.randomUUID().toString()),
                404, "WORKSPACE_ITEM_NOT_FOUND");
    }

    @Test
    void contentSaveEnforcesFiveThousandLineLimitAndTrailingNewline() throws Exception {
        String access = register(uniqueEmail("host"));
        String code = createRoom(access, "Content Room");
        String fileId = createItemOk(access, code, "code.js", "FILE", null, null);

        MvcResult save = saveContent(access, code, fileId, "line1\nline2");
        assertThat(save.getResponse().getStatus()).isEqualTo(200);
        mockMvc.perform(get("/rooms/{code}/items/{id}/content", code, fileId)
                .cookie(new Cookie("access_token", access)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value("line1\nline2"));

        String fiveThousand = String.join("\n", Collections.nCopies(5000, "x"));
        assertThat(saveContent(access, code, fileId, fiveThousand).getResponse().getStatus()).isEqualTo(200);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT content FROM workspace_items WHERE id = ?::uuid", String.class, fileId))
                .isEqualTo(fiveThousand);

        String fiveThousandOne = String.join("\n", Collections.nCopies(5001, "x"));
        assertError(saveContent(access, code, fileId, fiveThousandOne), 400, "LIMIT_EXCEEDED");
        assertError(saveContent(access, code, fileId, fiveThousand + "\n"), 400, "LIMIT_EXCEEDED");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT content FROM workspace_items WHERE id = ?::uuid", String.class, fileId))
                .isEqualTo(fiveThousand);

        assertThat(saveContent(access, code, fileId, null).getResponse().getStatus()).isEqualTo(200);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT content FROM workspace_items WHERE id = ?::uuid", String.class, fileId)).isNull();
        mockMvc.perform(get("/rooms/{code}/items/{id}/content", code, fileId)
                .cookie(new Cookie("access_token", access)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value(""));

        assertThat(saveContent(access, code, fileId, "").getResponse().getStatus()).isEqualTo(200);
        mockMvc.perform(get("/rooms/{code}/items/{id}/content", code, fileId)
                .cookie(new Cookie("access_token", access)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value(""));
    }

    @Test
    void contentEndpointsRejectFoldersAndMissingItems() throws Exception {
        String access = register(uniqueEmail("host"));
        String code = createRoom(access, "Folder Content Room");
        String folderId = createItemOk(access, code, "Docs", "FOLDER", null, null);

        mockMvc.perform(get("/rooms/{code}/items/{id}/content", code, folderId)
                .cookie(new Cookie("access_token", access)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("NOT_A_FILE"));
        assertError(saveContent(access, code, folderId, "nope"), 400, "NOT_A_FILE");
        mockMvc.perform(get("/rooms/{code}/items/{id}/content", code, UUID.randomUUID())
                .cookie(new Cookie("access_token", access)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("WORKSPACE_ITEM_NOT_FOUND"));
    }

    @Test
    void everyEndpointIsOwnerScoped() throws Exception {
        String ownerAccess = register(uniqueEmail("owner"));
        String ownerCode = createRoom(ownerAccess, "Owner Room");
        String ownerFile = createItemOk(ownerAccess, ownerCode, "secret.ts", "FILE", null, null);

        String otherAccess = register(uniqueEmail("other"));
        String otherCode = createRoom(otherAccess, "Other Room");

        assertError(mockMvc.perform(get("/rooms/{code}/items", ownerCode)
                .cookie(new Cookie("access_token", otherAccess))).andReturn(),
                404, "WORKSPACE_ITEM_NOT_FOUND");
        assertError(createItem(otherAccess, ownerCode, "intrude.ts", "FILE", null, null),
                404, "WORKSPACE_ITEM_NOT_FOUND");
        assertError(renameItem(otherAccess, ownerCode, ownerFile, "hacked.ts"),
                404, "WORKSPACE_ITEM_NOT_FOUND");
        assertError(moveItem(otherAccess, ownerCode, ownerFile, null),
                404, "WORKSPACE_ITEM_NOT_FOUND");
        assertError(deleteItem(otherAccess, ownerCode, ownerFile),
                404, "WORKSPACE_ITEM_NOT_FOUND");
        assertError(mockMvc.perform(get("/rooms/{code}/items/{id}/content", ownerCode, ownerFile)
                .cookie(new Cookie("access_token", otherAccess))).andReturn(),
                404, "WORKSPACE_ITEM_NOT_FOUND");
        assertError(saveContent(otherAccess, ownerCode, ownerFile, "hacked"),
                404, "WORKSPACE_ITEM_NOT_FOUND");

        assertError(renameItem(otherAccess, otherCode, ownerFile, "hacked.ts"),
                404, "WORKSPACE_ITEM_NOT_FOUND");
        assertError(deleteItem(otherAccess, otherCode, ownerFile),
                404, "WORKSPACE_ITEM_NOT_FOUND");
        assertError(mockMvc.perform(get("/rooms/{code}/items/{id}/content", otherCode, ownerFile)
                .cookie(new Cookie("access_token", otherAccess))).andReturn(),
                404, "WORKSPACE_ITEM_NOT_FOUND");
    }

    private static String escapeJson(String value) {
        if (value == null) {
            return "null";
        }
        StringBuilder builder = new StringBuilder("\"");
        for (char c : value.toCharArray()) {
            switch (c) {
                case '"' -> builder.append("\\\"");
                case '\\' -> builder.append("\\\\");
                case '\n' -> builder.append("\\n");
                case '\r' -> builder.append("\\r");
                case '\t' -> builder.append("\\t");
                default -> builder.append(c);
            }
        }
        return builder.append('"').toString();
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
