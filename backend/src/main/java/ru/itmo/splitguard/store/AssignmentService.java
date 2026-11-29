package ru.itmo.splitguard.store;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class AssignmentService {
    private static final BigDecimal HASH_SPACE = new BigDecimal(BigInteger.ONE.shiftLeft(256));

    private final JdbcTemplate jdbc;

    AssignmentService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private record Plan(long id, String status, BigDecimal trafficBPct, int targetA, int targetB) {}

    @Transactional
    public String assign(String experimentKey, String subjectKey) {
        // Take the same experiment lock as status transitions, before reading counts or inserting.
        Plan plan = jdbc.query("""
                SELECT id, status, traffic_b_pct, target_n_a, target_n_b FROM experiment
                WHERE experiment_key = ? FOR UPDATE
                """, (row, index) -> new Plan(row.getLong("id"), row.getString("status"),
                row.getBigDecimal("traffic_b_pct"), row.getInt("target_n_a"), row.getInt("target_n_b")), experimentKey)
                .stream().findFirst().orElseThrow(() ->
                        new ResponseStatusException(HttpStatus.NOT_FOUND, "Эксперимент не найден"));
        if (!plan.status().equals("RUNNING") && !plan.status().equals("COMPLETED")) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Эксперимент ещё не запущен");
        }
        Optional<String> previous = jdbc.queryForList(
                "SELECT variant FROM assignment WHERE experiment_id = ? AND subject_key = ?",
                String.class, plan.id(), subjectKey).stream().findFirst();
        if (previous.isPresent()) return previous.get();
        if (plan.status().equals("COMPLETED") || bothGroupsFull(plan)) return "A";

        String variant = variantFor(experimentKey, subjectKey, plan.trafficBPct());
        jdbc.update("""
                INSERT INTO assignment (experiment_id, subject_key, variant, assigned_at)
                VALUES (?, ?, ?, clock_timestamp())
                """, plan.id(), subjectKey, variant);
        return variant;
    }

    private boolean bothGroupsFull(Plan plan) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT count(*) FILTER (WHERE variant = 'A') >= ? AND count(*) FILTER (WHERE variant = 'B') >= ?
                FROM assignment WHERE experiment_id = ?
                """, Boolean.class, plan.targetA(), plan.targetB(), plan.id()));
    }

    static String variantFor(String experimentKey, String subjectKey, BigDecimal trafficBPct) {
        // A zero byte separates the two opaque UTF-8 keys unambiguously (PostgreSQL text cannot contain NUL).
        byte[] pair = (experimentKey + '\0' + subjectKey).getBytes(StandardCharsets.UTF_8);
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(pair);
            BigDecimal bucket = new BigDecimal(new BigInteger(1, hash));
            return bucket.movePointRight(2).compareTo(trafficBPct.multiply(HASH_SPACE)) < 0 ? "B" : "A";
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 недоступен", ex);
        }
    }
}
