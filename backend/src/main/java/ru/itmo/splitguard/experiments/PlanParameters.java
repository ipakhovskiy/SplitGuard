package ru.itmo.splitguard.experiments;

import java.math.BigDecimal;

import org.apache.commons.math3.distribution.NormalDistribution;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

record PlanParameters(BigDecimal purchaseWindowHours, BigDecimal trafficBPct, BigDecimal baselinePct,
                      BigDecimal mdePp, BigDecimal alphaPct, BigDecimal powerPct) {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final NormalDistribution NORMAL = new NormalDistribution();

    PlanParameters {
        if (purchaseWindowHours != null) {
            // PostgreSQL intervals store the time component in whole microseconds.
            BigDecimal micros = purchaseWindowHours.multiply(BigDecimal.valueOf(3_600_000_000L));
            if (micros.compareTo(BigDecimal.ONE) < 0 || micros.compareTo(BigDecimal.valueOf(Long.MAX_VALUE)) >= 0) {
                throw invalid("Срок на покупку выходит за допустимый диапазон");
            }
        }
        if (trafficBPct == null) throw invalid("Укажите долю B");
        validatePercent("Доля B", trafficBPct);
        validatePercent("Базовая конверсия", baselinePct);
        validatePercent("Уровень значимости", alphaPct);
        validatePercent("Мощность", powerPct);
        if (mdePp != null && (mdePp.signum() <= 0 || mdePp.compareTo(HUNDRED) >= 0)) {
            throw invalid("Прирост должен быть больше 0 и меньше 100 п.п.");
        }
        if (baselinePct != null && mdePp != null && baselinePct.add(mdePp).compareTo(HUNDRED) > 0) {
            throw invalid("Базовая конверсия вместе с приростом превышает 100%");
        }
    }

    record SampleSize(Integer targetNA, Integer targetNB) {}

    SampleSize sampleSize() {
        if (baselinePct == null || mdePp == null || alphaPct == null || powerPct == null) {
            return new SampleSize(null, null);
        }
        double pA = baselinePct.movePointLeft(2).doubleValue();
        double delta = mdePp.movePointLeft(2).doubleValue();
        double pB = baselinePct.add(mdePp).movePointLeft(2).doubleValue();
        double weightB = trafficBPct.movePointLeft(2).doubleValue();
        double ratio = trafficBPct.doubleValue() / HUNDRED.subtract(trafficBPct).doubleValue();
        double pooled = pA + weightB * delta;

        // Normal approximation for a two-sided pooled z-test, planning for an increase.
        // Both standard deviations are expressed on the sqrt(nA) scale; nB = ratio * nA.
        double nullSd = Math.sqrt(pooled * (1 - pooled) * (1 + 1 / ratio));
        double alternativeSd = Math.sqrt(pA * (1 - pA) + pB * (1 - pB) / ratio);
        double critical = -NORMAL.inverseCumulativeProbability(alphaPct.doubleValue() / 200);
        double powerQuantile = NORMAL.inverseCumulativeProbability(powerPct.doubleValue() / 100);
        double rootNA = Math.max(0, (critical * nullSd + powerQuantile * alternativeSd) / delta);
        double nA = rootNA * rootNA;
        return new SampleSize(roundedTarget(nA), roundedTarget(nA * ratio));
    }

    private static int roundedTarget(double count) {
        if (!Double.isFinite(count) || count > Integer.MAX_VALUE) {
            throw invalid("Размер выборки выходит за допустимый диапазон. Проверьте параметры расчёта");
        }
        return Math.max(1, (int) Math.ceil(count));
    }

    private static void validatePercent(String label, BigDecimal value) {
        if (value != null && (value.signum() <= 0 || value.compareTo(HUNDRED) >= 0)) {
            throw invalid(label + ": укажите значение больше 0% и меньше 100%");
        }
    }

    private static ResponseStatusException invalid(String detail) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, detail);
    }
}
