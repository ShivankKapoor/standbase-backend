package com.shivankkapoor.standbase;

import com.jayway.jsonpath.JsonPath;
import com.shivankkapoor.standbase.service.AuthService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Parent/child todos end to end against a real Postgres built from schema.sql, connected as the
 * least-privilege app role. Only session validation is stubbed. Uses the database at TEST_DB_URL if set
 * (already loaded with schema.sql), otherwise starts one with Testcontainers, which needs Docker.
 */
@SpringBootTest
class TodoHierarchyIntegrationTest {

    private static final String EXTERNAL_DB_URL = System.getenv("TEST_DB_URL");

    private static final PostgreSQLContainer postgres = EXTERNAL_DB_URL == null ? startPostgres() : null;

    private static PostgreSQLContainer startPostgres() {
        PostgreSQLContainer container = new PostgreSQLContainer("postgres:17")
                .withDatabaseName("standbase")
                .withCopyFileToContainer(MountableFile.forHostPath("schema.sql"), "/docker-entrypoint-initdb.d/schema.sql");
        container.start();
        return container;
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> postgres == null ? EXTERNAL_DB_URL : postgres.getJdbcUrl());
        registry.add("spring.datasource.username", () -> "standbase_app");
        registry.add("spring.datasource.password", () -> "your_secure_password_here");
        registry.add("aldrop.base-url", () -> "http://localhost:1");
        registry.add("aldrop.api-key", () -> "test-key");
    }

    private static final String DAY = "2026-05-26";
    private static final String NEXT_DAY = "2026-05-27";

    @Autowired WebApplicationContext wac;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean AuthService authService;

    private MockMvc mockMvc;
    private String token;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(wac).apply(springSecurity()).build();
        token = newUser();
    }

    /** A fresh user per test, which also gives each test its own rate-limit bucket. */
    private String newUser() {
        UUID userId = UUID.randomUUID();
        String newToken = "token-" + userId;
        jdbc.update("INSERT INTO users (id, username) VALUES (?, ?)", userId, "user-" + userId);
        when(authService.getSessionUserID(eq(newToken), any(), any())).thenReturn(userId);
        return newToken;
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String body) throws Exception {
        request.header("Authorization", "Bearer " + token);
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(body);
        return mockMvc.perform(request);
    }

    private String create(String content, String parentId) throws Exception {
        String parent = parentId == null ? "" : ",\"parentId\":\"" + parentId + "\"";
        String response = send(post("/todos"), "{\"entryDate\":\"" + DAY + "\",\"content\":\"" + content + "\"" + parent + "}")
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.id");
    }

    private String list(String date) throws Exception {
        return send(get("/todos").param("date", date), null)
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private <T> T field(String date, String id, String name) throws Exception {
        List<T> values = JsonPath.read(list(date), "$[?(@.id=='" + id + "')]." + name);
        return values.getFirst();
    }

    private List<String> ids(String date) throws Exception {
        return JsonPath.read(list(date), "$[*].id");
    }

    private boolean allCompleted() throws Exception {
        String response = send(get("/todos/summary?year=2026&month=5"), null)
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$[0].allCompleted");
    }

    @Test
    void childIsStoredUnderItsParent() throws Exception {
        String parent = create("Parent", null);
        String child = create("Child", parent);

        assertThat(this.<String>field(DAY, child, "parentId")).isEqualTo(parent);
        assertThat(this.<Integer>field(DAY, child, "position")).isZero();
    }

    @Test
    void grandchildIsRejected() throws Exception {
        String child = create("Child", create("Parent", null));

        send(post("/todos"), "{\"entryDate\":\"" + DAY + "\",\"content\":\"x\",\"parentId\":\"" + child + "\"}")
                .andExpect(status().isBadRequest());
        assertThat(ids(DAY)).hasSize(2);
    }

    @Test
    void anotherUsersTodoCannotBeUsedAsParent() throws Exception {
        String parent = create("Parent", null);
        token = newUser();

        send(post("/todos"), "{\"entryDate\":\"" + DAY + "\",\"content\":\"x\",\"parentId\":\"" + parent + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Parent todo not found"));
    }

    @Test
    void deletingParentCascadesToChildren() throws Exception {
        String parent = create("Parent", null);
        create("Child", parent);
        String other = create("Other", null);

        send(delete("/todos/" + parent), null).andExpect(status().isNoContent());

        assertThat(ids(DAY)).containsExactly(other);
    }

    @Test
    void deletingChildKeepsParent() throws Exception {
        String parent = create("Parent", null);
        String child = create("Child", parent);

        send(delete("/todos/" + child), null).andExpect(status().isNoContent());

        assertThat(ids(DAY)).containsExactly(parent);
    }

    @Test
    void movingParentTakesChildrenAndKeepsTheirOrder() throws Exception {
        String parent = create("Parent", null);
        String first = create("First", parent);
        String second = create("Second", parent);

        send(put("/todos/" + parent), "{\"entryDate\":\"" + NEXT_DAY + "\"}").andExpect(status().isOk());

        assertThat(ids(DAY)).isEmpty();
        assertThat(ids(NEXT_DAY)).containsExactlyInAnyOrder(parent, first, second);
        assertThat(this.<Integer>field(NEXT_DAY, first, "position")).isZero();
        assertThat(this.<Integer>field(NEXT_DAY, second, "position")).isEqualTo(1);
    }

    @Test
    void movingChildAloneIsRejectedAndChangesNothing() throws Exception {
        String child = create("Child", create("Parent", null));

        send(put("/todos/" + child), "{\"entryDate\":\"" + NEXT_DAY + "\",\"content\":\"changed\"}")
                .andExpect(status().isBadRequest());

        assertThat(this.<String>field(DAY, child, "content")).isEqualTo("Child");
    }

    @Test
    void completingParentPersistsOnOpenChildrenOnly() throws Exception {
        String parent = create("Parent", null);
        String open = create("Open", parent);
        String cancelled = create("Cancelled", parent);
        send(put("/todos/" + cancelled), "{\"cancelled\":true}").andExpect(status().isOk());

        send(put("/todos/" + parent), "{\"completed\":true}").andExpect(status().isOk());

        assertThat(this.<Boolean>field(DAY, open, "completed")).isTrue();
        assertThat(this.<Boolean>field(DAY, cancelled, "completed")).isFalse();
        assertThat(allCompleted()).isTrue();
    }

    @Test
    void cancellingParentCountsTheDayAsDoneWithoutChangingChildren() throws Exception {
        String parent = create("Parent", null);
        String child = create("Child", parent);
        assertThat(allCompleted()).isFalse();

        send(put("/todos/" + parent), "{\"cancelled\":true}").andExpect(status().isOk());

        assertThat(allCompleted()).isTrue();
        assertThat(this.<Boolean>field(DAY, child, "cancelled")).isFalse();
    }

    @Test
    void childrenReorderWithinTheirParentOnly() throws Exception {
        String parent = create("Parent", null);
        String first = create("First", parent);
        String second = create("Second", parent);

        send(put("/todos/reorder"), "{\"ids\":[\"" + second + "\",\"" + first + "\"]}").andExpect(status().isOk());
        assertThat(this.<Integer>field(DAY, second, "position")).isZero();
        assertThat(this.<Integer>field(DAY, first, "position")).isEqualTo(1);

        send(put("/todos/reorder"), "{\"ids\":[\"" + first + "\",\"" + parent + "\"]}").andExpect(status().isBadRequest());
        assertThat(this.<Integer>field(DAY, first, "position")).isEqualTo(1);
    }

    @Test
    void positionsStayUniqueAfterADelete() throws Exception {
        create("A", null);
        String b = create("B", null);
        String c = create("C", null);
        send(delete("/todos/" + b), null).andExpect(status().isNoContent());

        String d = create("D", null);

        assertThat(this.<Integer>field(DAY, d, "position"))
                .isGreaterThan(this.<Integer>field(DAY, c, "position"));
    }
}
