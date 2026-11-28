package ru.itmo.splitguard.users;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Profile("local")
public class LocalAccountInitializer implements ApplicationRunner {

    private final JdbcTemplate jdbc;
    private final Environment environment;
    private final PasswordEncoder encoder;

    public LocalAccountInitializer(JdbcTemplate jdbc, Environment environment, PasswordEncoder encoder) {
        this.jdbc = jdbc;
        this.environment = environment;
        this.encoder = encoder;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        createIfMissing("product_manager", "PM", "PM_PASSWORD");
        createIfMissing("analyst", "ANALYST", "ANALYST_PASSWORD");
    }

    private void createIfMissing(String login, String role, String passwordProperty) {
        boolean exists = jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM users WHERE login = ?)", Boolean.class, login);
        if (exists) {
            return;
        }

        String password = environment.getRequiredProperty(passwordProperty);
        if (password.isBlank()) {
            throw new IllegalStateException(passwordProperty + " must not be blank");
        }
        jdbc.update("""
                INSERT INTO users (login, password_hash, role) VALUES (?, ?, ?)
                ON CONFLICT (login) DO NOTHING
                """, login, encoder.encode(password), role);
    }
}
