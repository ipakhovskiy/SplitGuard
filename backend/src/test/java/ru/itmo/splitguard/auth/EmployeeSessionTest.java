package ru.itmo.splitguard.auth;

import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class EmployeeSessionTest {

    private static final String PASSWORD = "session-test-password";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PasswordEncoder encoder;

    @ParameterizedTest
    @ValueSource(strings = {"PM", "ANALYST"})
    void employeeCanReadRegistryUntilLogout(String role) throws Exception {
        String login = createEmployee(role);
        String key = "draft-" + UUID.randomUUID();
        jdbc.update("""
                INSERT INTO experiment (author_id, experiment_key, title)
                SELECT id, ?, 'Session test' FROM users WHERE login = ?
                """, key, role.equals("PM") ? login : createEmployee("PM"));

        MockHttpSession session = new MockHttpSession();
        HttpHeaders beforeLogin = csrf(session);
        mvc.perform(login(session, login, PASSWORD).headers(beforeLogin))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.login").value(login))
                .andExpect(jsonPath("$.role").value(role))
                .andExpect(jsonPath("$.password").doesNotExist());
        mvc.perform(get("/api/experiments").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].experimentKey", hasItem(key)));

        mvc.perform(post("/api/auth/logout").session(session).headers(beforeLogin))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/logout").session(session).headers(csrf(session)))
                .andExpect(status().isNoContent());
        assertThat(session.isInvalid()).isTrue();
        mvc.perform(get("/api/experiments")).andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsAnonymousAccessAndInvalidLoginAttempts() throws Exception {
        String login = createEmployee("PM");
        MockHttpSession session = new MockHttpSession();
        mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/experiments").session(session)).andExpect(status().isUnauthorized());
        mvc.perform(login(session, login, PASSWORD)).andExpect(status().isForbidden());

        HttpHeaders headers = csrf(session);
        mvc.perform(login(session, login, "wrong-password").headers(headers)).andExpect(status().isUnauthorized());
        mvc.perform(login(session, login + "_unknown", PASSWORD).headers(headers)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isUnauthorized());
    }

    private String createEmployee(String role) {
        String login = "test_" + UUID.randomUUID();
        jdbc.update("INSERT INTO users (login, password_hash, role) VALUES (?, ?, ?)",
                login, encoder.encode(PASSWORD), role);
        return login;
    }

    private HttpHeaders csrf(MockHttpSession session) throws Exception {
        String body = mvc.perform(get("/api/auth/csrf").session(session))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode token = json.readTree(body);
        HttpHeaders headers = new HttpHeaders();
        headers.set(token.required("headerName").asText(), token.required("token").asText());
        return headers;
    }

    private MockHttpServletRequestBuilder login(MockHttpSession session, String login, String password) {
        return post("/api/auth/login").session(session)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("username", login)
                .param("password", password);
    }
}
