package ru.itmo.splitguard.experiments;

import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.DataClassRowMapper;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ExperimentPlanService {

    private static final String COLUMNS = """
            id, author_id, experiment_key, title, status, hypothesis, variant_a, variant_b,
            extract(epoch FROM purchase_window) / 3600 AS purchase_window_hours, traffic_b_pct, baseline_pct,
            mde_pp, alpha * 100 AS alpha_pct, power * 100 AS power_pct, target_n_a, target_n_b
            """;
    private static final RowMapper<ExperimentPlan> PLAN = DataClassRowMapper.newInstance(ExperimentPlan.class);

    private final NamedParameterJdbcTemplate jdbc;

    public ExperimentPlanService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public ExperimentPlan create(String login, DraftChanges changes) {
        MapSqlParameterSource params = parameters(changes, null).addValue("login", login);
        return jdbc.query("""
                INSERT INTO experiment (author_id, experiment_key, title, hypothesis, variant_a, variant_b,
                    purchase_window, traffic_b_pct, baseline_pct, mde_pp, alpha, power, target_n_a, target_n_b)
                SELECT id, :key, :title, :hypothesis, :variantA, :variantB,
                    :hours * interval '1 hour', :traffic, :baseline, :mde, :alpha, :power, :nA, :nB
                FROM users WHERE login = :login
                RETURNING %s
                """.formatted(COLUMNS), params, PLAN)
                .stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ExperimentCard get(long id) {
        return card(find(id, false));
    }

    @Transactional
    public ExperimentCard update(long id, DraftChanges changes) {
        ExperimentPlan current = find(id, true);
        if (!"DRAFT".equals(current.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Изменить можно только черновик");
        }
        MapSqlParameterSource params = parameters(changes, current).addValue("id", id)
                .addValue("changeWindow", changes.numbers().containsKey("purchaseWindowHours"));
        ExperimentPlan updated = jdbc.queryForObject("""
                UPDATE experiment SET experiment_key = :key, title = :title, hypothesis = :hypothesis,
                    variant_a = :variantA, variant_b = :variantB, traffic_b_pct = :traffic, baseline_pct = :baseline,
                    purchase_window = CASE WHEN :changeWindow THEN :hours * interval '1 hour' ELSE purchase_window END,
                    mde_pp = :mde, alpha = :alpha, power = :power, target_n_a = :nA, target_n_b = :nB
                WHERE id = :id
                RETURNING %s
                """.formatted(COLUMNS), params, PLAN);
        return card(updated);
    }

    @Transactional
    public ExperimentCard review(long id, String login, ReviewAction action, String comment, Long expectedReviewId) {
        MapSqlParameterSource params = new MapSqlParameterSource("id", id)
                .addValue("login", login).addValue("role", action.role)
                .addValue("action", action.name()).addValue("status", action.to);
        long actor = jdbc.queryForList("SELECT id FROM users WHERE login = :login AND role = :role", params, Long.class)
                .stream().findFirst().orElseThrow(() ->
                        new ResponseStatusException(HttpStatus.FORBIDDEN, "Действие недоступно для вашей роли"));
        ExperimentPlan plan = find(id, true);
        if (!plan.status().equals(action.from)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Действие недоступно в текущем статусе");
        }
        // Reject an action from a card that was returned and resubmitted in another session.
        if (expectedReviewId != null) {
            Long latest = jdbc.queryForObject(
                    "SELECT coalesce(max(id), 0) FROM plan_review WHERE experiment_id = :id", params, Long.class);
            if (!expectedReviewId.equals(latest)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Согласование изменилось. Обновите карточку");
            }
        }
        if (action == ReviewAction.SUBMITTED) {
            List<String> missing = plan.missingReviewFields();
            if (!missing.isEmpty()) {
                var error = new ResponseStatusException(HttpStatus.BAD_REQUEST, "Заполните план: " + String.join(", ", missing));
                error.getBody().setProperty("missingFields", missing);
                throw error;
            }
        }
        if (action == ReviewAction.RETURNED && (comment == null || comment.isBlank())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Для возврата нужен комментарий");
        }
        params.addValue("actor", actor).addValue("comment", action == ReviewAction.RETURNED ? comment.strip() : null);
        ExperimentPlan updated = jdbc.queryForObject(
                "UPDATE experiment SET status = :status WHERE id = :id RETURNING " + COLUMNS, params, PLAN);
        jdbc.update("""
                INSERT INTO plan_review (experiment_id, actor_id, action, comment, acted_at)
                VALUES (:id, :actor, :action, :comment, clock_timestamp())
                """, params);
        return card(updated);
    }

    private ExperimentCard card(ExperimentPlan plan) {
        List<ExperimentCard.ReviewEntry> history = jdbc.query("""
                SELECT r.id, r.action, u.login, r.acted_at, r.comment FROM plan_review r
                JOIN users u ON u.id = r.actor_id WHERE r.experiment_id = :id ORDER BY r.id DESC
                """, Map.of("id", plan.id()), (rs, index) -> new ExperimentCard.ReviewEntry(
                rs.getLong("id"), rs.getString("action"), rs.getString("login"),
                rs.getTimestamp("acted_at").toInstant(), rs.getString("comment")));
        return new ExperimentCard(plan, history);
    }

    private MapSqlParameterSource parameters(DraftChanges changes, ExperimentPlan current) {
        PlanParameters plan = changes.parameters(current);
        PlanParameters.SampleSize size = plan.sampleSize();
        Map<String, String> text = changes.fields();
        return new MapSqlParameterSource()
                .addValue("key", text.getOrDefault("experimentKey", current == null ? null : current.experimentKey()))
                .addValue("title", text.getOrDefault("title", current == null ? null : current.title()))
                .addValue("hypothesis", text.getOrDefault("hypothesis", current == null ? null : current.hypothesis()))
                .addValue("variantA", text.getOrDefault("variantA", current == null ? null : current.variantA()))
                .addValue("variantB", text.getOrDefault("variantB", current == null ? null : current.variantB()))
                .addValue("hours", plan.purchaseWindowHours()).addValue("traffic", plan.trafficBPct())
                .addValue("baseline", plan.baselinePct()).addValue("mde", plan.mdePp())
                .addValue("alpha", plan.alphaPct() == null ? null : plan.alphaPct().movePointLeft(2))
                .addValue("power", plan.powerPct() == null ? null : plan.powerPct().movePointLeft(2))
                .addValue("nA", size.targetNA()).addValue("nB", size.targetNB());
    }

    private ExperimentPlan find(long id, boolean forUpdate) {
        String sql = "SELECT " + COLUMNS + " FROM experiment WHERE id = :id" + (forUpdate ? " FOR UPDATE" : "");
        return jdbc.query(sql, Map.of("id", id), PLAN).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Эксперимент не найден"));
    }
}
