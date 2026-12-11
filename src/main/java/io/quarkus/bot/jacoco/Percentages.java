package io.quarkus.bot.jacoco;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Numeric helpers reproducing the JavaScript semantics of madrapps/jacoco-report v1.8.0.
 * <p>
 * These are deliberately fussy: the original formats numbers with
 * {@code parseFloat(value.toFixed(2))}, which rounds to two decimals <em>and then drops trailing
 * zeros</em>. So {@code 85} renders as {@code 85%}, not {@code 85.00%}, and {@code 85.5} renders as
 * {@code 85.5%}. Formatting these with {@code String.format("%.2f")} would silently change every
 * row of the rendered table.
 */
public final class Percentages {

    private Percentages() {
    }

    /** Sentinel used where the original models a {@code number | null} percentage. */
    public static final Double ABSENT = null;

    /**
     * Equivalent of {@code parseFloat(value.toFixed(2))}.
     * <p>
     * {@code toFixed} rounds half away from zero, hence {@link RoundingMode#HALF_UP}.
     */
    public static double toFloat(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return value;
        }
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    /**
     * Equivalent of {@code calculatePercentage(covered, missed)}: {@code null} when there is
     * nothing to measure, otherwise {@code covered / (covered + missed) * 100} rounded to two
     * decimals.
     */
    public static Double calculatePercentage(double covered, double missed) {
        double total = covered + missed;
        if (total != 0) {
            return toFloat((covered / total) * 100);
        }
        return null;
    }

    /** Equivalent of {@code Math.round((value + Number.EPSILON) * 100) / 100}. */
    public static double round(double value) {
        return Math.round((value + Math.ulp(1.0)) * 100) / 100.0;
    }

    /**
     * Equivalent of {@code shouldShow}: a coverage delta is only rendered when it is neither
     * absent, nor rounds to exactly 0, nor rounds to exactly 100.
     */
    public static boolean shouldShow(Double value) {
        if (value == null) {
            return false;
        }
        double rounded = Math.abs(round(value));
        return rounded != 0 && rounded != 100;
    }

    /**
     * Equivalent of {@code formatCoverage}: {@code NaN%} when absent, otherwise the number with
     * trailing zeros stripped, followed by {@code %}.
     */
    public static String formatCoverage(Double coverage) {
        if (coverage == null) {
            return "NaN%";
        }
        return stripTrailingZeros(toFloat(coverage)) + "%";
    }

    /**
     * Renders a double the way JavaScript renders a number: no trailing zeros, no exponent for the
     * magnitudes involved here. {@code 85.0} becomes {@code "85"}, {@code 85.50} becomes
     * {@code "85.5"}.
     */
    public static String stripTrailingZeros(double value) {
        if (Double.isNaN(value)) {
            return "NaN";
        }
        BigDecimal decimal = BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros();
        return decimal.toPlainString();
    }
}
