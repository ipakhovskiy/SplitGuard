package ru.itmo.splitguard.experiments;

import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ExperimentDraftTest {

    private static final String REGISTRY = "/api/experiments";
    private final String key = "checkout_" + UUID.randomUUID();

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PasswordEncoder passwords;

    @Test
    void createsReopensAndPartiallyUpdatesDraft() throws Exception {
        Employee pm = login("PM");
        String location = createDraft(pm);
        mvc.perform(get(REGISTRY).session(pm.session()))
                .andExpect(jsonPath("$[*].experimentKey", hasItem(key)));

        write(pm, patch(location), """
                {"hypothesis":"Упростим заказ","variantA":"Три шага","variantB":"Один шаг"}
                """).andExpect(status().isOk());
        write(pm, patch(location), """
                {"title":"Обновлённый план","variantB":null}
                """).andExpect(status().isOk());

        Employee analyst = login("ANALYST");
        mvc.perform(get(location).session(analyst.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Обновлённый план"))
                .andExpect(jsonPath("$.hypothesis").value("Упростим заказ"))
                .andExpect(jsonPath("$.variantA").value("Три шага"))
                .andExpect(jsonPath("$.variantB").isEmpty())
                .andExpect(jsonPath("$.experimentKey").value(key))
                .andExpect(jsonPath("$.authorId").value(pm.id()))
                .andExpect(jsonPath("$.status").value("DRAFT"));
    }

    @Test
    void writesRequirePmSessionAndCsrfToken() throws Exception {
        Employee pm = login("PM");
        String location = createDraft(pm);
        Employee analyst = login("ANALYST");
        write(analyst, post(REGISTRY), draftBody(key + "_other")).andExpect(status().isForbidden());
        write(analyst, patch(location), "{\"title\":\"Другой план\"}").andExpect(status().isForbidden());
        mvc.perform(patch(location).session(pm.session()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Другой план\"}")).andExpect(status().isForbidden());
        mvc.perform(get(location)).andExpect(status().isUnauthorized());
        mvc.perform(get(location).session(pm.session())).andExpect(jsonPath("$.title").value("Оформление заказа"));
    }

    @Test
    void nonDraftRemainsReadableButCannotBeEdited() throws Exception {
        Employee pm = login("PM");
        String location = createDraft(pm);
        jdbc.update("""
                UPDATE experiment SET status = 'IN_REVIEW', hypothesis = 'h', variant_a = 'a', variant_b = 'b',
                    purchase_window = interval '1 day', baseline_pct = 10, mde_pp = 1, alpha = 0.05, power = 0.8,
                    target_n_a = 100, target_n_b = 100 WHERE experiment_key = ?
                """, key);
        write(pm, patch(location), "{\"title\":\"Другой план\"}").andExpect(status().isConflict());
        mvc.perform(get(location).session(pm.session()))
                .andExpect(jsonPath("$.status").value("IN_REVIEW"))
                .andExpect(jsonPath("$.title").value("Оформление заказа"));
    }

    @Test
    void rejectsInvalidFieldsAndReportsMissingExperiments() throws Exception {
        Employee pm = login("PM");
        write(pm, post(REGISTRY), "{\"title\":\"Без ключа\"}").andExpect(status().isBadRequest());
        String location = createDraft(pm);
        for (String body : new String[]{"{\"experimentKey\":\"  \"}", "{\"title\":null}", "{\"variantA\":42}",
                "{\"status\":\"RUNNING\"}", "{\"authorId\":1}"}) {
            write(pm, patch(location), body).andExpect(status().isBadRequest());
        }
        mvc.perform(get(REGISTRY + "/-1").session(pm.session())).andExpect(status().isNotFound());
        write(pm, patch(REGISTRY + "/-1"), "{\"title\":\"Название\"}").andExpect(status().isNotFound());
    }

    @Test
    void reportsDuplicateExperimentKey() throws Exception {
        Employee pm = login("PM");
        createDraft(pm);
        write(pm, post(REGISTRY), draftBody(key)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Эксперимент с таким ключом уже существует"));
    }

    // SciPy 1.17.1 reference: brentq(n -> norm.sf((norm.isf(.025)*sd0 - delta*sqrt(n))/sd1) - .8).
    // Before ceil, nA = 6692.6072091, 16478.3738633, 36498.3310333 respectively;
    // nB = nA * trafficB / (100 - trafficB). Integer targets must match exactly.
    @ParameterizedTest
    @CsvSource({"50,1.5,6693,6693", "20,1.5,16479,4120", "20,1,36499,9125"})
    void previewsBothGroupTargets(String share, String mde, int nA, int nB) throws Exception {
        Employee pm = login("PM");
        mvc.perform(get(REGISTRY + "/sample-size").session(pm.session())
                        .param("trafficBPct", share).param("baselinePct", "10").param("mdePp", mde)
                        .param("alphaPct", "5").param("powerPct", "80"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.targetNA").value(nA)).andExpect(jsonPath("$.targetNB").value(nB));
    }

    @Test
    void recalculatesOnPartialUpdateAndClearsIncompleteTargets() throws Exception {
        Employee pm = login("PM");
        String location = createDraft(pm);
        write(pm, patch(location), """
                {"purchaseWindowHours":1.5,"baselinePct":10,"mdePp":1.5,"alphaPct":5,"powerPct":80}
                """).andExpect(status().isOk())
                .andExpect(jsonPath("$.trafficBPct").value(50))
                .andExpect(jsonPath("$.targetNA").value(6693)).andExpect(jsonPath("$.targetNB").value(6693));
        write(pm, patch(location), "{\"trafficBPct\":20}").andExpect(status().isOk());
        mvc.perform(get(location).session(pm.session()))
                .andExpect(jsonPath("$.purchaseWindowHours").value(1.5))
                .andExpect(jsonPath("$.targetNA").value(16479)).andExpect(jsonPath("$.targetNB").value(4120));
        write(pm, patch(location), "{\"mdePp\":null}").andExpect(status().isOk());
        mvc.perform(get(location).session(pm.session()))
                .andExpect(jsonPath("$.trafficBPct").value(20)).andExpect(jsonPath("$.baselinePct").value(10))
                .andExpect(jsonPath("$.mdePp").isEmpty())
                .andExpect(jsonPath("$.targetNA").isEmpty()).andExpect(jsonPath("$.targetNB").isEmpty());
    }

    @Test
    void savesCompleteParametersOnCreateAndRejectsInvalidChangesAtomically() throws Exception {
        Employee pm = login("PM");
        String body = """
                {"experimentKey":"%s","title":"План","trafficBPct":20,"baselinePct":10,"mdePp":1.5,
                 "purchaseWindowHours":24,"alphaPct":5,"powerPct":80}
                """.formatted(key);
        String location = write(pm, post(REGISTRY), body).andExpect(status().isCreated())
                .andExpect(jsonPath("$.targetNA").value(16479)).andExpect(jsonPath("$.targetNB").value(4120))
                .andReturn().getResponse().getHeader("Location");
        for (String invalid : new String[]{"{\"trafficBPct\":100}", "{\"baselinePct\":99}", "{\"trafficBPct\":null}",
                "{\"mdePp\":0.00000001}", "{\"powerPct\":\"80\"}", "{\"purchaseWindowHours\":0}", "{\"targetNA\":1}"}) {
            write(pm, patch(location), invalid).andExpect(status().isBadRequest());
        }
        mvc.perform(get(location).session(pm.session()))
                .andExpect(jsonPath("$.trafficBPct").value(20)).andExpect(jsonPath("$.purchaseWindowHours").value(24))
                .andExpect(jsonPath("$.alphaPct").value(5)).andExpect(jsonPath("$.powerPct").value(80))
                .andExpect(jsonPath("$.targetNA").value(16479)).andExpect(jsonPath("$.targetNB").value(4120));
    }

    private String createDraft(Employee pm) throws Exception {
        return write(pm, post(REGISTRY), draftBody(key)).andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.authorId").value(pm.id()))
                .andReturn().getResponse().getHeader("Location");
    }

    private String completePlan(Employee pm) throws Exception {
        String location = createDraft(pm);
        write(pm, patch(location), """
                {"hypothesis":"Упростим заказ","variantA":"Три шага","variantB":"Один шаг","purchaseWindowHours":24,
                 "baselinePct":10,"mdePp":1.5,"alphaPct":5,"powerPct":80}
                """).andExpect(status().isOk());
        return location;
    }

    @Test
    void returnsRevisesAndLaunchesSavedPlan() throws Exception {
        Employee pm = login("PM");
        Employee analyst = login("ANALYST");
        String location = completePlan(pm);
        var first = write(pm, post(location + "/submit"), "{}").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_REVIEW")).andReturn();
        long firstReview = json.readTree(first.getResponse().getContentAsByteArray()).at("/reviewHistory/0/id").asLong();
        write(pm, patch(location), "{\"trafficBPct\":20}").andExpect(status().isConflict());
        write(analyst, post(location + "/return"), "{\"comment\":\"  Уменьшите долю B  \"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.reviewHistory[0].comment").value("Уменьшите долю B"));
        write(pm, patch(location), "{\"trafficBPct\":20}").andExpect(status().isOk());
        write(pm, post(location + "/submit"), "{}").andExpect(status().isOk());
        write(analyst, post(location + "/approve").param("expectedReviewId", Long.toString(firstReview)), "{}")
                .andExpect(status().isConflict());
        write(analyst, post(location + "/approve"), "{}").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RUNNING"));
        write(analyst, post(location + "/approve"), "{}").andExpect(status().isConflict());
        write(pm, patch(location), "{\"trafficBPct\":50,\"purchaseWindowHours\":12}").andExpect(status().isConflict());
        mvc.perform(get(location).session(pm.session()))
                .andExpect(jsonPath("$.trafficBPct").value(20)).andExpect(jsonPath("$.purchaseWindowHours").value(24))
                .andExpect(jsonPath("$.targetNA").value(16479)).andExpect(jsonPath("$.targetNB").value(4120))
                .andExpect(jsonPath("$.reviewHistory[*].action", contains("APPROVED", "SUBMITTED", "RETURNED", "SUBMITTED")))
                .andExpect(jsonPath("$.reviewHistory[0].actor").value(jdbc.queryForObject(
                        "SELECT login FROM users WHERE id = ?", String.class, analyst.id())))
                .andExpect(jsonPath("$.reviewHistory[0].actedAt").isString());
    }

    @Test
    void incompletePlanWrongRoleAndEmptyCommentLeaveNoAuditEntries() throws Exception {
        Employee pm = login("PM");
        Employee analyst = login("ANALYST");
        String location = createDraft(pm);
        write(pm, post(location + "/submit"), "{}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.missingFields", hasItem("гипотеза")))
                .andExpect(jsonPath("$.missingFields", hasItem("срок на покупку")));
        write(analyst, post(location + "/submit"), "{}").andExpect(status().isForbidden());
        write(analyst, post(location + "/approve"), "{}").andExpect(status().isConflict());
        mvc.perform(get(location).session(pm.session())).andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.reviewHistory", hasSize(0)));

        write(pm, patch(location), """
                {"hypothesis":"h","variantA":"a","variantB":"b","purchaseWindowHours":1,
                 "baselinePct":10,"mdePp":1,"alphaPct":5,"powerPct":80}
                """).andExpect(status().isOk());
        mvc.perform(post(location + "/submit").session(pm.session())).andExpect(status().isForbidden());
        write(pm, post(location + "/submit"), "{}").andExpect(status().isOk());
        write(pm, post(location + "/approve"), "{}").andExpect(status().isForbidden());
        write(pm, post(location + "/return"), "{\"comment\":\"Нет\"}").andExpect(status().isForbidden());
        write(analyst, post(location + "/return"), "{\"comment\":\"   \"}").andExpect(status().isBadRequest());
        mvc.perform(get(location).session(analyst.session())).andExpect(jsonPath("$.status").value("IN_REVIEW"))
                .andExpect(jsonPath("$.reviewHistory", hasSize(1)));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void conflictingReviewerCommandsCommitExactlyOneOutcome() throws Exception {
        Employee pm = login("PM");
        Employee analyst = login("ANALYST");
        try (var threads = Executors.newFixedThreadPool(2)) {
            String location = completePlan(pm);
            write(pm, post(location + "/submit"), "{}").andExpect(status().isOk());
            var ready = new CyclicBarrier(2);
            var approve = threads.submit(() -> {
                ready.await(10, TimeUnit.SECONDS);
                return write(analyst, post(location + "/approve"), "{}").andReturn().getResponse().getStatus();
            });
            var sendBack = threads.submit(() -> {
                ready.await(10, TimeUnit.SECONDS);
                return write(analyst, post(location + "/return"), "{\"comment\":\"Уточните план\"}")
                        .andReturn().getResponse().getStatus();
            });
            int approveStatus = approve.get(15, TimeUnit.SECONDS);
            assertThat(new Integer[]{approveStatus, sendBack.get(15, TimeUnit.SECONDS)})
                    .containsExactlyInAnyOrder(200, 409);
            mvc.perform(get(location).session(analyst.session()))
                    .andExpect(jsonPath("$.status").value(approveStatus == 200 ? "RUNNING" : "DRAFT"))
                    .andExpect(jsonPath("$.reviewHistory", hasSize(2)))
                    .andExpect(jsonPath("$.reviewHistory[0].action").value(approveStatus == 200 ? "APPROVED" : "RETURNED"));
        } finally {
            jdbc.update("DELETE FROM plan_review WHERE experiment_id IN (SELECT id FROM experiment WHERE experiment_key = ?)", key);
            jdbc.update("DELETE FROM experiment WHERE experiment_key = ?", key);
            jdbc.update("DELETE FROM users WHERE id IN (?, ?)", pm.id(), analyst.id());
        }
    }

    private String draftBody(String experimentKey) {
        return json.createObjectNode().put("experimentKey", experimentKey).put("title", "Оформление заказа").toString();
    }

    private record Employee(long id, MockHttpSession session, String csrfHeader, String csrfToken) {}

    private Employee login(String role) throws Exception {
        String login = "draft_test_" + UUID.randomUUID();
        long id = jdbc.queryForObject("INSERT INTO users (login, password_hash, role) VALUES (?, ?, ?) RETURNING id",
                Long.class, login, passwords.encode("test-password"), role);
        MockHttpSession session = new MockHttpSession();
        JsonNode csrf = csrf(session);
        var result = mvc.perform(post("/api/auth/login").session(session)
                        .header(csrf.get("headerName").asText(), csrf.get("token").asText())
                        .param("username", login).param("password", "test-password"))
                .andExpect(status().isNoContent()).andReturn();
        session = (MockHttpSession) result.getRequest().getSession(false);
        csrf = csrf(session);
        return new Employee(id, session, csrf.get("headerName").asText(), csrf.get("token").asText());
    }

    private JsonNode csrf(MockHttpSession session) throws Exception {
        byte[] response = mvc.perform(get("/api/auth/csrf").session(session)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        return json.readTree(response);
    }

    private ResultActions write(Employee employee, MockHttpServletRequestBuilder request, String body) throws Exception {
        return mvc.perform(request.session(employee.session()).header(employee.csrfHeader(), employee.csrfToken())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
