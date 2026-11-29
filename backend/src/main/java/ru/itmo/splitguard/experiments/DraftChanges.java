package ru.itmo.splitguard.experiments;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

record DraftChanges(Map<String, String> fields, Map<String, BigDecimal> numbers) {

    private static final Set<String> EDITABLE = Set.of("experimentKey", "title", "hypothesis", "variantA", "variantB");
    private static final Set<String> REQUIRED = Set.of("experimentKey", "title");
    private static final Set<String> NUMERIC = Set.of("purchaseWindowHours", "trafficBPct", "baselinePct",
            "mdePp", "alphaPct", "powerPct");

    static DraftChanges parse(ObjectNode body) {
        Map<String, String> fields = new HashMap<>();
        Map<String, BigDecimal> numbers = new HashMap<>();
        body.properties().forEach(entry -> {
            String name = entry.getKey();
            JsonNode value = entry.getValue();
            if (NUMERIC.contains(name)) {
                if (!value.isNull() && (!value.isNumber() || !Double.isFinite(value.doubleValue()))) {
                    throw badRequest("Ожидается число в поле: " + name);
                }
                numbers.put(name, value.isNull() ? null : value.decimalValue());
                return;
            }
            if (!EDITABLE.contains(name)) {
                throw badRequest("Поле недоступно для записи: " + name);
            }
            if (!value.isTextual() && !value.isNull()) {
                throw badRequest("Ожидается текстовое значение поля: " + name);
            }
            String text = value.isNull() ? null : value.textValue().strip();
            if (text == null || text.isEmpty()) {
                if (REQUIRED.contains(name)) {
                    throw badRequest("Поле не может быть пустым: " + name);
                }
                text = null;
            }
            fields.put(name, text);
        });
        return new DraftChanges(fields, numbers);
    }

    PlanParameters parameters(ExperimentPlan current) {
        return new PlanParameters(
                numbers.getOrDefault("purchaseWindowHours", current == null ? null : current.purchaseWindowHours()),
                numbers.getOrDefault("trafficBPct", current == null ? BigDecimal.valueOf(50) : current.trafficBPct()),
                numbers.getOrDefault("baselinePct", current == null ? null : current.baselinePct()),
                numbers.getOrDefault("mdePp", current == null ? null : current.mdePp()),
                numbers.getOrDefault("alphaPct", current == null ? null : current.alphaPct()),
                numbers.getOrDefault("powerPct", current == null ? null : current.powerPct()));
    }

    void requireKeyAndTitle() {
        if (!fields.keySet().containsAll(REQUIRED)) {
            throw badRequest("Для создания черновика нужны experimentKey и title");
        }
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
