package io.quarkus.bot.jacoco;

import java.util.List;

import io.quarkus.bot.jacoco.CoverageModel.Coverage;
import io.quarkus.bot.jacoco.CoverageModel.Emoji;
import io.quarkus.bot.jacoco.CoverageModel.FileCoverage;
import io.quarkus.bot.jacoco.CoverageModel.MinCoverage;
import io.quarkus.bot.jacoco.CoverageModel.ModuleCoverage;
import io.quarkus.bot.jacoco.CoverageModel.ProjectCoverage;

/**
 * Renders the pull request comment.
 * <p>
 * Port of {@code src/render.ts} in madrapps/jacoco-report v1.8.0. The output is meant to be
 * byte-identical to the action's, so every separator, blank line and literal {@code <br>} below is
 * load-bearing. Numbers go through {@link Percentages}, which reproduces
 * {@code parseFloat(value.toFixed(2))} including the dropping of trailing zeros.
 */
public final class CommentRenderer {

    private static final String COVERAGE_ABSENT = "> There is no coverage information present for the Files changed";

    private CommentRenderer() {
    }

    /**
     * Renders the comment heading: empty when there is no title, the title as-is (plus a newline)
     * when it already carries its own Markdown heading marker, otherwise an {@code h3}.
     */
    public static String getTitle(String title) {
        if (title != null && !title.trim().isEmpty()) {
            String trimmed = title.trim();
            return trimmed.startsWith("#") ? trimmed + "\n" : "### " + trimmed + "\n";
        }
        return "";
    }

    /** Renders the whole comment body. */
    public static String getPRComment(ProjectCoverage project, MinCoverage minCoverage, String title, Emoji emoji) {
        String heading = getTitle(title);
        if (project.overall() == null) {
            return heading + COVERAGE_ABSENT;
        }
        String overallTable = getOverallTable(project.overall(), project.changed(), minCoverage, emoji);
        String moduleTable = getModuleTable(project.modules(), minCoverage, emoji);
        String filesTable = getFileTable(project, minCoverage, emoji);

        String tables;
        if (project.modules().isEmpty()) {
            tables = COVERAGE_ABSENT;
        } else if (project.multiModule()) {
            tables = moduleTable + "\n\n" + filesTable;
        } else {
            tables = filesTable;
        }

        return heading + overallTable + "\n\n" + tables;
    }

    private static String getModuleTable(List<ModuleCoverage> modules, MinCoverage minCoverage, Emoji emoji) {
        StringBuilder table = new StringBuilder("|Module|Coverage||").append('\n').append("|:-|:-|:-:|");
        for (ModuleCoverage module : modules) {
            Double coverageDifference = getCoverageDifference(module.overall(), module.changed());
            Double changedCoverage = module.changed() == null ? null : module.changed().percentage();
            String status = getStatus(changedCoverage, minCoverage.changed(), emoji);
            String coveragePercentage = renderCoverage(module.overall().percentage(), coverageDifference);
            table.append('\n').append('|').append(module.name()).append('|')
                    .append(coveragePercentage).append('|').append(status).append('|');
        }
        return table.toString();
    }

    private static String getFileTable(ProjectCoverage project, MinCoverage minCoverage, Emoji emoji) {
        boolean multiModule = project.multiModule();
        String tableHeader = multiModule ? "|Module|File|Coverage||" : "|File|Coverage||";
        String tableStructure = multiModule ? "|:-|:-|:-|:-:|" : "|:-|:-|:-:|";
        StringBuilder table = new StringBuilder(tableHeader).append('\n').append(tableStructure);
        for (ModuleCoverage module : project.modules()) {
            List<FileCoverage> files = module.files();
            for (int index = 0; index < files.size(); index++) {
                FileCoverage file = files.get(index);
                // The module name is only printed on the first row of the module.
                String moduleName = index == 0 ? module.name() : "";
                Double coverageDifference = getCoverageDifference(file.overall(), file.changed());
                Double changedCoverage = file.changed() == null ? null : file.changed().percentage();
                String status = getStatus(changedCoverage, minCoverage.changed(), emoji);
                String coveragePercentage = renderCoverage(file.overall().percentage(), coverageDifference);
                String fileName = "[" + file.name() + "](" + file.url() + ")";
                table.append('\n').append('|');
                if (multiModule) {
                    table.append(moduleName).append('|');
                }
                table.append(fileName).append('|').append(coveragePercentage).append('|').append(status).append('|');
            }
        }
        return multiModule
                ? "<details>\n<summary>Files</summary>\n\n" + table + "\n\n</details>"
                : table.toString();
    }

    private static String getOverallTable(Coverage overall, Coverage changed, MinCoverage minCoverage, Emoji emoji) {
        String overallStatus = getStatus(overall.percentage(), minCoverage.overall(), emoji);
        Double coverageDifference = getCoverageDifference(overall, changed);
        String coveragePercentage = renderCoverage(overall.percentage(), coverageDifference);
        String tableHeader = "|Overall Project|" + coveragePercentage + "|" + overallStatus + "|";
        String tableStructure = "|:-|:-|:-:|";

        double missedLines = changed == null ? 0 : changed.missed();
        double coveredLines = changed == null ? 0 : changed.covered();
        double totalChangedLines = missedLines + coveredLines;
        String changedCoverageRow = "";
        if (totalChangedLines != 0) {
            // Deliberately recomputed here rather than read from changed.percentage().
            double changedLinesPercentage = (coveredLines / totalChangedLines) * 100;
            String filesChangedStatus = getStatus(changedLinesPercentage, minCoverage.changed(), emoji);
            changedCoverageRow = "\n"
                    + "|Files changed|" + Percentages.formatCoverage(changedLinesPercentage) + "|" + filesChangedStatus
                    + "|"
                    + "\n<br>";
        }
        return tableHeader + "\n" + tableStructure + changedCoverageRow;
    }

    /**
     * The coverage cell: the percentage, followed by the delta in bold code ticks when the delta is
     * worth showing.
     */
    private static String renderCoverage(Double overallCoverage, Double coverageDiff) {
        String coveragePercentage = Percentages.formatCoverage(overallCoverage);
        if (Percentages.shouldShow(coverageDiff)) {
            coveragePercentage += " **`" + Percentages.formatCoverage(coverageDiff) + "`**";
        }
        return coveragePercentage;
    }

    /**
     * The drop in overall coverage attributable to the changed lines, as a negative number, or
     * {@code null} when there is nothing to report. Note that it is expressed as a fraction of the
     * <em>overall</em> instruction count, not of the changed lines.
     */
    private static Double getCoverageDifference(Coverage overall, Coverage changed) {
        if (changed == null) {
            return null;
        }
        double totalInstructions = overall.covered() + overall.missed();
        double missed = changed.missed();
        double changedPercentage = (missed / totalInstructions) * 100;
        if (changedPercentage > 0 && changedPercentage < 100) {
            return -changedPercentage;
        }
        return null;
    }

    /**
     * The pass emoji unless the coverage is known and below the threshold. An absent coverage (and,
     * as in JavaScript, a {@code NaN} one) passes.
     */
    private static String getStatus(Double coverage, double minCoverage, Emoji emoji) {
        String status = emoji.pass();
        if (coverage != null && coverage < minCoverage) {
            status = emoji.fail();
        }
        return status;
    }
}
