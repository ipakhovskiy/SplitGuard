package ru.itmo.splitguard.store;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "STORE_API_KEY=assignment-test-store")
@AutoConfigureMockMvc
class AssignmentTest {
    private static final String API_KEY = "assignment-test-store";
    private final String key = "assign_" + UUID.randomUUID();
    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper json;
    private long experimentId;
    private long authorId;

    @BeforeEach
    void createRunningExperiment() {
        authorId = jdbc.queryForObject("""
                INSERT INTO users (login, password_hash, role) VALUES (?, 'unused', 'PM') RETURNING id
                """, Long.class, key);
        experimentId = jdbc.queryForObject("""
                INSERT INTO experiment (experiment_key, author_id, title, status, hypothesis, variant_a, variant_b,
                    traffic_b_pct, purchase_window, baseline_pct, mde_pp, alpha, power, target_n_a, target_n_b)
                VALUES (?, ?, 'Test', 'RUNNING', 'h', 'a', 'b', 20, interval '1 hour', 10, 1, 0.05, 0.8, 1, 1)
                RETURNING id
                """, Long.class, key, authorId);
    }

    @AfterEach
    void removeFixture() {
        jdbc.update("DELETE FROM assignment WHERE experiment_id = ?", experimentId);
        jdbc.update("DELETE FROM experiment WHERE id = ?", experimentId);
        jdbc.update("DELETE FROM users WHERE id = ?", authorId);
    }

    @Test
    void requiresStoreCredentialIndependentlyOfEmployeeSession() throws Exception {
        MockHttpSession employee = new MockHttpSession();
        var pm = UsernamePasswordAuthenticationToken.authenticated(key, null, List.of(new SimpleGrantedAuthority("PM")));
        employee.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, new SecurityContextImpl(pm));
        mvc.perform(request("{\"subjectKey\":\"new\"}")).andExpect(status().isUnauthorized());
        mvc.perform(request("{\"subjectKey\":\"new\"}").header("X-API-Key", "incorrect")).andExpect(status().isUnauthorized());
        mvc.perform(request("{\"subjectKey\":\"new\"}").session(employee)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/experiments").header("X-API-Key", API_KEY)).andExpect(status().isUnauthorized());
        assertThat(count()).isZero();
    }

    @Test
    void rejectsInvalidRequestsAndDoesNotEnrollBeforeLaunch() throws Exception {
        for (String body : List.of("{}", "{\"subjectKey\":\" \"}", "{\"subjectKey\":23}",
                "{\"subjectKey\":\"u\",\"variant\":\"B\"}")) {
            mvc.perform(request(body).header("X-API-Key", API_KEY)).andExpect(status().isBadRequest());
        }
        mvc.perform(post(AssignmentController.ROUTE, "unknown_" + key).header("X-API-Key", API_KEY)
                .contentType(MediaType.APPLICATION_JSON).content("{\"subjectKey\":\"u\"}")).andExpect(status().isNotFound());
        for (String phase : List.of("DRAFT", "IN_REVIEW")) {
            jdbc.update("UPDATE experiment SET status = ? WHERE id = ?", phase, experimentId);
            mvc.perform(request("{\"subjectKey\":\"u\"}").header("X-API-Key", API_KEY))
                    .andExpect(status().isConflict());
        }
        assertThat(count()).isZero();
    }

    @Test
    void mapsStableHashToTheConfiguredFraction() {
        // SHA-256("checkout_button_v2\0one") is at 46.85% of the hash space; "two" is at 7.68%.
        assertThat(AssignmentService.variantFor("checkout_button_v2", "one", BigDecimal.valueOf(50))).isEqualTo("B");
        assertThat(AssignmentService.variantFor("checkout_button_v2", "one", BigDecimal.valueOf(20))).isEqualTo("A");
        assertThat(AssignmentService.variantFor("checkout_button_v2", "two", BigDecimal.valueOf(7.67))).isEqualTo("A");
        assertThat(AssignmentService.variantFor("checkout_button_v2", "two", BigDecimal.valueOf(7.68))).isEqualTo("B");
    }

    @Test
    void concurrentRetriesKeepOnlyOneAssignmentAndOriginalTime() throws Exception {
        List<String> variants = concurrentAssignments("repeat", "repeat");
        assertThat(variants.getFirst()).isIn("A", "B").isEqualTo(variants.getLast());
        OffsetDateTime first = jdbc.queryForObject("SELECT assigned_at FROM assignment WHERE experiment_id = ?",
                OffsetDateTime.class, experimentId);
        assertThat(assign("repeat")).isEqualTo(variants.getFirst());
        assertThat(jdbc.queryForObject("SELECT assigned_at FROM assignment WHERE experiment_id = ?",
                OffsetDateTime.class, experimentId)).isEqualTo(first);
        assertThat(count()).isOne();
    }

    @Test
    void stopsOnlyAfterBothTargetsAndKeepsPreviousAssignmentsAfterCompletion() throws Exception {
        // One full group must not redirect new traffic to the other group.
        assertThat(assign(subjectFor("A", "a1"))).isEqualTo("A");
        assertThat(assign(subjectFor("A", "a2"))).isEqualTo("A");
        assertThat(count()).isEqualTo(2);
        String b1 = subjectFor("B", "b1");
        String b2 = subjectFor("B", "b2");
        List<String> last = concurrentAssignments(b1, b2);
        assertThat(last).containsExactlyInAnyOrder("A", "B");
        String enrolled = last.getFirst().equals("B") ? b1 : b2;
        String excluded = enrolled.equals(b1) ? b2 : b1;
        assertThat(assign(enrolled)).isEqualTo("B");
        assertThat(assign(excluded)).isEqualTo("A");
        assertThat(count()).isEqualTo(3);
        // Completion can also stop recruitment before the original targets are reached.
        jdbc.update("UPDATE experiment SET status = 'COMPLETED', target_n_b = 5 WHERE id = ?", experimentId);
        assertThat(assign(subjectFor("B", "later"))).isEqualTo("A");
        assertThat(assign(enrolled)).isEqualTo("B");
        assertThat(count()).isEqualTo(3);
    }

    private String subjectFor(String variant, String prefix) {
        for (int i = 0; i < 1000; i++) {
            String subject = prefix + "_" + i;
            if (AssignmentService.variantFor(key, subject, BigDecimal.valueOf(20)).equals(variant)) return subject;
        }
        throw new AssertionError("No test subject for " + variant);
    }

    private List<String> concurrentAssignments(String first, String second) throws Exception {
        var ready = new CyclicBarrier(2);
        try (var threads = Executors.newFixedThreadPool(2)) {
            var a = threads.submit(() -> { ready.await(10, TimeUnit.SECONDS); return assign(first); });
            var b = threads.submit(() -> { ready.await(10, TimeUnit.SECONDS); return assign(second); });
            return List.of(a.get(15, TimeUnit.SECONDS), b.get(15, TimeUnit.SECONDS));
        }
    }

    private int count() {
        return jdbc.queryForObject("SELECT count(*) FROM assignment WHERE experiment_id = ?", Integer.class, experimentId);
    }

    private String assign(String subject) throws Exception {
        String body = json.createObjectNode().put("subjectKey", subject).toString();
        byte[] result = mvc.perform(request(body).header("X-API-Key", API_KEY))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        return json.readTree(result).get("variant").textValue();
    }

    private MockHttpServletRequestBuilder request(String body) {
        return post(AssignmentController.ROUTE, key).contentType(MediaType.APPLICATION_JSON).content(body);
    }
}
