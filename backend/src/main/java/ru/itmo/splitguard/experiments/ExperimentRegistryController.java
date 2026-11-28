package ru.itmo.splitguard.experiments;

import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ExperimentRegistryController {

    private final JdbcTemplate jdbc;

    public ExperimentRegistryController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/api/experiments")
    public List<ExperimentSummary> list() {
        return jdbc.query("""
                SELECT id, experiment_key, title, status
                FROM experiment
                ORDER BY id DESC
                """, (row, index) -> new ExperimentSummary(
                row.getLong("id"), row.getString("experiment_key"), row.getString("title"), row.getString("status")));
    }

    public record ExperimentSummary(long id, String experimentKey, String title, String status) {}
}
