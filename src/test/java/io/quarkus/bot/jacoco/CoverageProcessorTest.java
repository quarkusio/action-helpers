package io.quarkus.bot.jacoco;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import io.quarkus.bot.jacoco.CoverageModel.FileCoverage;
import io.quarkus.bot.jacoco.CoverageModel.ModuleCoverage;
import io.quarkus.bot.jacoco.CoverageModel.ProjectCoverage;
import io.quarkus.bot.jacoco.JacocoModel.ChangedFile;
import io.quarkus.bot.jacoco.JacocoModel.Counter;
import io.quarkus.bot.jacoco.JacocoModel.Group;
import io.quarkus.bot.jacoco.JacocoModel.Line;
import io.quarkus.bot.jacoco.JacocoModel.Package;
import io.quarkus.bot.jacoco.JacocoModel.Report;
import io.quarkus.bot.jacoco.JacocoModel.SourceFile;

/**
 * Checks that {@link CoverageProcessor} reproduces the behaviour of {@code process.ts} of
 * madrapps/jacoco-report v1.8.0, quirks included.
 */
class CoverageProcessorTest {

    @Test
    void singleModuleReport() {
        Report report = report("root",
                List.of(),
                List.of(pkg("io/quarkus/bot",
                        sourceFile("Foo.java",
                                List.of(line(10, 0, 4, 0, 2), line(11, 3, 0, 1, 1)),
                                List.of(counter("INSTRUCTION", 4, 16), counter("BRANCH", 1, 3))))),
                List.of(counter("INSTRUCTION", 10, 30), counter("LINE", 2, 8)));

        ProjectCoverage project = CoverageProcessor.getProjectCoverage(List.of(report),
                List.of(changedFile("src/main/java/io/quarkus/bot/Foo.java", List.of(10, 11, 12))));

        assertThat(project.multiModule()).isFalse();
        // The project overall comes from the report root counter, not from the changed files.
        assertThat(project.overall()).isEqualTo(new CoverageModel.Coverage(10, 30, 75));
        assertThat(project.modules()).hasSize(1);

        ModuleCoverage module = project.modules().get(0);
        assertThat(module.name()).isEqualTo("root");
        assertThat(module.overall()).isEqualTo(new CoverageModel.Coverage(10, 30, 75));
        assertThat(module.files()).hasSize(1);

        FileCoverage file = module.files().get(0);
        assertThat(file.name()).isEqualTo("Foo.java");
        assertThat(file.url()).isEqualTo("https://github.com/o/r/blob/sha/src/main/java/io/quarkus/bot/Foo.java");
        // Only the instruction counter of the source file is used.
        assertThat(file.overall()).isEqualTo(new CoverageModel.Coverage(4, 16, 80));
        // Line 12 has no <line> element, so it is ignored: 4 covered / 3 missed instructions.
        assertThat(file.changed()).isEqualTo(new CoverageModel.Coverage(3, 4, 57.14));
        assertThat(file.lines()).containsExactly(
                new CoverageModel.LineCoverage(10,
                        new CoverageModel.Coverage(0, 4, 100),
                        new CoverageModel.Coverage(0, 2, 100)),
                new CoverageModel.LineCoverage(11,
                        new CoverageModel.Coverage(3, 0, 0),
                        new CoverageModel.Coverage(1, 1, 50)));

        assertThat(module.changed()).isEqualTo(new CoverageModel.Coverage(3, 4, 57.14));
        assertThat(project.changed()).isEqualTo(new CoverageModel.Coverage(3, 4, 57.14));
        assertThat(project.coverageChangedFiles()).isEqualTo(80);
    }

    @Test
    void multiModuleReportSortsModulesByOverallDescending() {
        Report report = report("root",
                List.of(
                        group("module-a", List.of(counter("INSTRUCTION", 50, 50)),
                                List.of(pkg("a", sourceFile("A.java", List.of(line(1, 0, 2, 0, 0)),
                                        List.of(counter("INSTRUCTION", 0, 2)))))),
                        group("module-b", List.of(counter("INSTRUCTION", 10, 90)),
                                List.of(pkg("b", sourceFile("B.java", List.of(line(1, 1, 1, 0, 0)),
                                        List.of(counter("INSTRUCTION", 1, 1))))))),
                List.of(),
                List.of(counter("INSTRUCTION", 60, 140)));

        ProjectCoverage project = CoverageProcessor.getProjectCoverage(List.of(report),
                List.of(changedFile("a/A.java", List.of(1)), changedFile("b/B.java", List.of(1))));

        assertThat(project.multiModule()).isTrue();
        assertThat(project.modules()).extracting(ModuleCoverage::name).containsExactly("module-b", "module-a");
        assertThat(project.modules().get(0).overall()).isEqualTo(new CoverageModel.Coverage(10, 90, 90));
        assertThat(project.modules().get(1).overall()).isEqualTo(new CoverageModel.Coverage(50, 50, 50));
        assertThat(project.overall()).isEqualTo(new CoverageModel.Coverage(60, 140, 70));
        // changed: module-b contributes 1 missed / 1 covered, module-a 0 missed / 2 covered.
        assertThat(project.changed()).isEqualTo(new CoverageModel.Coverage(1, 3, 75));
        assertThat(project.coverageChangedFiles()).isEqualTo(75);
    }

    @Test
    void groupsAreDiscoveredBeforeTheReportItself() {
        // Equal percentages, so the sort is stable and the discovery order shows through.
        Report report = report("root",
                List.of(group("group-module", List.of(counter("INSTRUCTION", 10, 10)),
                        List.of(pkg("g", sourceFile("G.java", List.of(line(1, 0, 1, 0, 0)),
                                List.of(counter("INSTRUCTION", 0, 1))))))),
                List.of(pkg("r", sourceFile("R.java", List.of(line(1, 0, 1, 0, 0)),
                        List.of(counter("INSTRUCTION", 0, 1))))),
                List.of(counter("INSTRUCTION", 20, 20)));

        ProjectCoverage project = CoverageProcessor.getProjectCoverage(List.of(report),
                List.of(changedFile("g/G.java", List.of(1)), changedFile("r/R.java", List.of(1))));

        assertThat(project.modules()).extracting(ModuleCoverage::name).containsExactly("group-module", "root");
        assertThat(project.multiModule()).isTrue();
    }

    @Test
    void groupWithoutPackagesIsNotAModule() {
        Report report = report("root",
                List.of(group("empty-group", List.of(counter("INSTRUCTION", 1, 1)), List.of())),
                List.of(pkg("r", sourceFile("R.java", List.of(line(1, 0, 1, 0, 0)),
                        List.of(counter("INSTRUCTION", 0, 1))))),
                List.of(counter("INSTRUCTION", 0, 1)));

        ProjectCoverage project = CoverageProcessor.getProjectCoverage(List.of(report),
                List.of(changedFile("r/R.java", List.of(1))));

        assertThat(project.modules()).extracting(ModuleCoverage::name).containsExactly("root");
        // Only one module was discovered, and there is a single report.
        assertThat(project.multiModule()).isFalse();
    }

    @Test
    void multiModuleCountsDiscoveredModulesNotIncludedOnes() {
        Report report = report("root",
                List.of(
                        group("module-a", List.of(counter("INSTRUCTION", 0, 10)),
                                List.of(pkg("a", sourceFile("A.java", List.of(line(1, 0, 2, 0, 0)),
                                        List.of(counter("INSTRUCTION", 0, 2)))))),
                        group("module-b", List.of(counter("INSTRUCTION", 0, 10)),
                                List.of(pkg("b", sourceFile("B.java", List.of(line(1, 0, 2, 0, 0)),
                                        List.of(counter("INSTRUCTION", 0, 2))))))),
                List.of(),
                List.of(counter("INSTRUCTION", 0, 20)));

        // Only module-a has a changed file.
        ProjectCoverage project = CoverageProcessor.getProjectCoverage(List.of(report),
                List.of(changedFile("a/A.java", List.of(1))));

        assertThat(project.modules()).extracting(ModuleCoverage::name).containsExactly("module-a");
        assertThat(project.multiModule()).isTrue();
    }

    @Test
    void sourceFileWithoutInstructionCounterIsSkipped() {
        Report report = report("root",
                List.of(),
                List.of(pkg("io/quarkus/bot",
                        sourceFile("NoInstruction.java",
                                List.of(line(1, 0, 5, 0, 0)),
                                List.of(counter("LINE", 0, 1), counter("BRANCH", 0, 2))))),
                List.of(counter("INSTRUCTION", 1, 3)));

        ProjectCoverage project = CoverageProcessor.getProjectCoverage(List.of(report),
                List.of(changedFile("io/quarkus/bot/NoInstruction.java", List.of(1))));

        // No file, hence no module at all.
        assertThat(project.modules()).isEmpty();
        assertThat(project.changed()).isNull();
        assertThat(project.coverageChangedFiles()).isEqualTo(100);
        // The project overall is still computed, from the report root.
        assertThat(project.overall()).isEqualTo(new CoverageModel.Coverage(1, 3, 75));
    }

    @Test
    void sourceFileCounterTypeIsMatchedCaseInsensitively() {
        // getFilesWithCoverage lowercases the counter type of a source file...
        Report report = report("root",
                List.of(),
                List.of(pkg("p", sourceFile("Mixed.java", List.of(line(1, 1, 3, 0, 0)),
                        List.of(counter("Instruction", 1, 3))))),
                // ...while getDetailedCoverage compares the module counter type verbatim, so this
                // one does not match and the 100% fallback kicks in.
                List.of(counter("Instruction", 10, 10)));

        ProjectCoverage project = CoverageProcessor.getProjectCoverage(List.of(report),
                List.of(changedFile("p/Mixed.java", List.of(1))));

        assertThat(project.modules()).hasSize(1);
        assertThat(project.modules().get(0).files()).hasSize(1);
        assertThat(project.modules().get(0).files().get(0).overall())
                .isEqualTo(new CoverageModel.Coverage(1, 3, 75));
        assertThat(project.modules().get(0).overall()).isEqualTo(new CoverageModel.Coverage(0, 0, 100));
        assertThat(project.overall()).isNull();
    }

    @Test
    void changedFileMatchingNothingYieldsNoCoverage() {
        Report report = report("root",
                List.of(),
                List.of(pkg("io/quarkus/bot", sourceFile("Foo.java", List.of(line(1, 0, 1, 0, 0)),
                        List.of(counter("INSTRUCTION", 0, 1))))),
                List.of(counter("INSTRUCTION", 5, 5)));

        ProjectCoverage project = CoverageProcessor.getProjectCoverage(List.of(report),
                List.of(changedFile("src/main/java/io/other/Bar.java", List.of(1))));

        assertThat(project.modules()).isEmpty();
        assertThat(project.changed()).isNull();
        assertThat(project.coverageChangedFiles()).isEqualTo(100);
        assertThat(project.overall()).isEqualTo(new CoverageModel.Coverage(5, 5, 50));
    }

    @Test
    void matchingIsOnThePackageAndFileNameSuffixAndTakesTheFirstMatch() {
        Report report = report("root",
                List.of(),
                List.of(pkg("io/quarkus/bot", sourceFile("Foo.java", List.of(line(1, 0, 1, 0, 0)),
                        List.of(counter("INSTRUCTION", 0, 1))))),
                List.of(counter("INSTRUCTION", 0, 1)));

        // The first one does not end with "io/quarkus/bot/Foo.java"; the next two do.
        ProjectCoverage project = CoverageProcessor.getProjectCoverage(List.of(report),
                List.of(
                        changedFile("io/quarkus/bot/FooBar.java", List.of(1)),
                        changedFile("extensions/main/src/main/java/io/quarkus/bot/Foo.java", List.of(1)),
                        changedFile("integration-tests/src/main/java/io/quarkus/bot/Foo.java", List.of(1))));

        assertThat(project.modules()).hasSize(1);
        assertThat(project.modules().get(0).files()).hasSize(1);
        assertThat(project.modules().get(0).files().get(0).url())
                .isEqualTo("https://github.com/o/r/blob/sha/extensions/main/src/main/java/io/quarkus/bot/Foo.java");
    }

    @Test
    void changedLinesThatMatchNoJacocoLineLeaveTheChangedCoverageNull() {
        Report report = report("root",
                List.of(),
                List.of(pkg("io/quarkus/bot", sourceFile("Foo.java",
                        List.of(line(10, 0, 4, 0, 0), line(11, 2, 0, 0, 0)),
                        List.of(counter("INSTRUCTION", 2, 4))))),
                List.of(counter("INSTRUCTION", 2, 4)));

        ProjectCoverage project = CoverageProcessor.getProjectCoverage(List.of(report),
                List.of(changedFile("io/quarkus/bot/Foo.java", List.of(99, 100))));

        assertThat(project.modules()).hasSize(1);
        FileCoverage file = project.modules().get(0).files().get(0);
        assertThat(file.lines()).isEmpty();
        assertThat(file.changed()).isNull();
        // The file is still reported, with its overall coverage.
        assertThat(file.overall()).isEqualTo(new CoverageModel.Coverage(2, 4, 66.67));
        assertThat(project.modules().get(0).changed()).isNull();
        assertThat(project.changed()).isNull();
        assertThat(project.coverageChangedFiles()).isEqualTo(66.67);
    }

    @Test
    void changedLinesWithoutInstructionsLeaveTheChangedCoverageNull() {
        // Line 10 exists but carries no instruction, so calculatePercentage returns null.
        Report report = report("root",
                List.of(),
                List.of(pkg("p", sourceFile("Foo.java", List.of(line(10, 0, 0, 0, 0)),
                        List.of(counter("INSTRUCTION", 1, 1))))),
                List.of(counter("INSTRUCTION", 1, 1)));

        ProjectCoverage project = CoverageProcessor.getProjectCoverage(List.of(report),
                List.of(changedFile("p/Foo.java", List.of(10))));

        FileCoverage file = project.modules().get(0).files().get(0);
        assertThat(file.lines()).hasSize(1);
        assertThat(file.lines().get(0).instruction()).isEqualTo(new CoverageModel.Coverage(0, 0, 0));
        assertThat(file.changed()).isNull();
    }

    @Test
    void filesAreSortedByOverallPercentageDescending() {
        Report report = report("root",
                List.of(),
                List.of(pkg("p",
                        sourceFile("Low.java", List.of(line(1, 0, 1, 0, 0)), List.of(counter("INSTRUCTION", 9, 1))),
                        sourceFile("High.java", List.of(line(1, 0, 1, 0, 0)), List.of(counter("INSTRUCTION", 1, 9))),
                        sourceFile("Mid.java", List.of(line(1, 0, 1, 0, 0)), List.of(counter("INSTRUCTION", 5, 5))))),
                List.of(counter("INSTRUCTION", 15, 15)));

        ProjectCoverage project = CoverageProcessor.getProjectCoverage(List.of(report),
                List.of(
                        changedFile("p/Low.java", List.of(1)),
                        changedFile("p/High.java", List.of(1)),
                        changedFile("p/Mid.java", List.of(1))));

        assertThat(project.modules().get(0).files()).extracting(FileCoverage::name)
                .containsExactly("High.java", "Mid.java", "Low.java");
    }

    @Test
    void fileWithoutInstructionsAtAllIsDropped() {
        Report report = report("root",
                List.of(),
                List.of(pkg("p",
                        sourceFile("Empty.java", List.of(line(1, 0, 0, 0, 0)), List.of(counter("INSTRUCTION", 0, 0))),
                        sourceFile("Real.java", List.of(line(1, 0, 2, 0, 0)), List.of(counter("INSTRUCTION", 0, 2))))),
                List.of(counter("INSTRUCTION", 0, 2)));

        ProjectCoverage project = CoverageProcessor.getProjectCoverage(List.of(report),
                List.of(changedFile("p/Empty.java", List.of(1)), changedFile("p/Real.java", List.of(1))));

        assertThat(project.modules().get(0).files()).extracting(FileCoverage::name).containsExactly("Real.java");
        assertThat(project.coverageChangedFiles()).isEqualTo(100);
    }

    @Test
    void moduleWithoutInstructionCounterFallsBackToHundredPercent() {
        Report report = report("root",
                List.of(group("no-counter", List.of(),
                        List.of(pkg("p", sourceFile("Foo.java", List.of(line(1, 1, 1, 0, 0)),
                                List.of(counter("INSTRUCTION", 1, 1))))))),
                List.of(),
                List.of());

        ProjectCoverage project = CoverageProcessor.getProjectCoverage(List.of(report),
                List.of(changedFile("p/Foo.java", List.of(1))));

        assertThat(project.modules()).hasSize(1);
        assertThat(project.modules().get(0).overall()).isEqualTo(new CoverageModel.Coverage(0, 0, 100));
        // No INSTRUCTION counter anywhere at the report root: the percentage is NaN, hence null.
        assertThat(project.overall()).isNull();
    }

    @Test
    void severalReportsAreSummedForTheProjectOverall() {
        Report first = report("first",
                List.of(),
                List.of(pkg("p", sourceFile("A.java", List.of(line(1, 0, 1, 0, 0)),
                        List.of(counter("INSTRUCTION", 0, 1))))),
                List.of(counter("INSTRUCTION", 10, 30)));
        Report second = report("second",
                List.of(),
                List.of(pkg("q", sourceFile("B.java", List.of(line(1, 1, 0, 0, 0)),
                        List.of(counter("INSTRUCTION", 1, 0))))),
                List.of(counter("INSTRUCTION", 30, 30)));

        ProjectCoverage project = CoverageProcessor.getProjectCoverage(List.of(first, second),
                List.of(changedFile("p/A.java", List.of(1)), changedFile("q/B.java", List.of(1))));

        assertThat(project.multiModule()).isTrue();
        assertThat(project.overall()).isEqualTo(new CoverageModel.Coverage(40, 60, 60));
        assertThat(project.modules()).extracting(ModuleCoverage::name).containsExactly("first", "second");
        assertThat(project.coverageChangedFiles()).isEqualTo(50);
        assertThat(project.changed()).isEqualTo(new CoverageModel.Coverage(1, 1, 50));
    }

    @Test
    void emptyReportListYieldsAnEmptyProject() {
        ProjectCoverage project = CoverageProcessor.getProjectCoverage(List.of(), List.of());

        assertThat(project.modules()).isEmpty();
        assertThat(project.multiModule()).isFalse();
        assertThat(project.overall()).isNull();
        assertThat(project.changed()).isNull();
        assertThat(project.coverageChangedFiles()).isEqualTo(100);
    }

    @Test
    void percentagesAreRoundedToTwoDecimals() {
        Report report = report("root",
                List.of(),
                List.of(pkg("p", sourceFile("Foo.java",
                        List.of(line(1, 1, 2, 0, 0)),
                        List.of(counter("INSTRUCTION", 1, 2))))),
                List.of(counter("INSTRUCTION", 1, 2)));

        ProjectCoverage project = CoverageProcessor.getProjectCoverage(List.of(report),
                List.of(changedFile("p/Foo.java", List.of(1))));

        FileCoverage file = project.modules().get(0).files().get(0);
        assertThat(file.overall().percentage()).isEqualTo(66.67);
        assertThat(file.changed().percentage()).isEqualTo(66.67);
        assertThat(file.lines().get(0).instruction().percentage()).isEqualTo(66.67);
        assertThat(project.overall().percentage()).isEqualTo(66.67);
        assertThat(project.coverageChangedFiles()).isEqualTo(66.67);
    }

    // ------------------------------------------------------------------ builders

    private static Counter counter(String type, int missed, int covered) {
        return new Counter(type, missed, covered);
    }

    private static Line line(int nr, int mi, int ci, int mb, int cb) {
        return new Line(nr, mi, ci, mb, cb);
    }

    private static SourceFile sourceFile(String name, List<Line> lines, List<Counter> counters) {
        return new SourceFile(name, lines, counters);
    }

    private static Package pkg(String name, SourceFile... sourceFiles) {
        return new Package(name, List.of(sourceFiles), List.of());
    }

    private static Group group(String name, List<Counter> counters, List<Package> packages) {
        return new Group(name, packages, counters);
    }

    private static Report report(String name, List<Group> groups, List<Package> packages, List<Counter> counters) {
        return new Report(name, groups, packages, counters);
    }

    private static ChangedFile changedFile(String filePath, List<Integer> lines) {
        return new ChangedFile(filePath, "https://github.com/o/r/blob/sha/" + filePath, lines);
    }
}
