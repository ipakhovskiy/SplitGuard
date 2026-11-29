package ru.itmo.splitguard.experiments;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import org.springframework.util.StringUtils;

public record ExperimentPlan(long id, long authorId, String experimentKey, String title, String status,
                             String hypothesis, String variantA, String variantB,
                             BigDecimal purchaseWindowHours, BigDecimal trafficBPct, BigDecimal baselinePct,
                             BigDecimal mdePp, BigDecimal alphaPct, BigDecimal powerPct,
                             Integer targetNA, Integer targetNB) {
    List<String> missingReviewFields() {
        List<String> missing = new ArrayList<>();
        if (!StringUtils.hasText(hypothesis)) missing.add("гипотеза");
        if (!StringUtils.hasText(variantA)) missing.add("вариант A");
        if (!StringUtils.hasText(variantB)) missing.add("вариант B");
        if (purchaseWindowHours == null) missing.add("срок на покупку");
        if (baselinePct == null) missing.add("базовая конверсия");
        if (mdePp == null) missing.add("минимальный прирост");
        if (alphaPct == null) missing.add("уровень значимости");
        if (powerPct == null) missing.add("мощность");
        if (targetNA == null || targetNB == null) missing.add("расчётная выборка A/B");
        return missing;
    }
}
