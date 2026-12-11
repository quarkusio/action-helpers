package io.quarkus.bot.jacoco;

import java.util.List;

/**
 * Model of computed coverage.
 * <p>
 * Mirrors {@code src/models/project.ts} in madrapps/jacoco-report v1.8.0. Fields that are
 * {@code Coverage | null} in the original are nullable here too, because the renderer
 * distinguishes "no coverage information" from "zero coverage".
 */
public final class CoverageModel {

    private CoverageModel() {
    }

    /**
     * Covered/missed counts and the resulting percentage.
     * <p>
     * {@code missed} and {@code covered} are {@code double} rather than {@code int} because the
     * original sums them through {@code toFloat()} before reducing.
     */
    public record Coverage(double missed, double covered, double percentage) {
    }

    /** Per-line instruction and branch coverage for a changed line. */
    public record LineCoverage(int number, Coverage instruction, Coverage branch) {
    }

    /**
     * Coverage of a single changed file.
     *
     * @param changed nullable: {@code null} when none of the changed lines carry instruction data
     */
    public record FileCoverage(String name, String url, Coverage overall, Coverage changed, List<LineCoverage> lines) {
    }

    /**
     * Coverage of one module.
     *
     * @param changed nullable, as above
     */
    public record ModuleCoverage(String name, List<FileCoverage> files, Coverage overall, Coverage changed) {
    }

    /**
     * Coverage of the whole project.
     *
     * @param overall nullable: {@code null} when no report carries an INSTRUCTION counter
     * @param changed nullable
     * @param coverageChangedFiles value of the {@code coverage-changed-files} output; {@code 100}
     *        when no changed file has coverage, matching {@code ?? 100} in the original
     */
    public record ProjectCoverage(List<ModuleCoverage> modules, boolean multiModule, Coverage overall, Coverage changed,
            double coverageChangedFiles) {
    }

    /** Minimum coverage thresholds. These only select the pass/fail emoji; they never fail the build. */
    public record MinCoverage(double overall, double changed) {
    }

    /** Emoji used for the status column. */
    public record Emoji(String pass, String fail) {
    }
}
