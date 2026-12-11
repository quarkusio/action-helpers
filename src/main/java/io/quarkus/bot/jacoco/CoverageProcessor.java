package io.quarkus.bot.jacoco;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.ToDoubleFunction;

/**
 * Computes the coverage of the files changed by a pull request.
 * <p>
 * This is a port of {@code src/process.ts} (plus {@code getFilesWithCoverage} from
 * {@code src/util.ts}) of madrapps/jacoco-report v1.8.0. It is deliberately a literal port: the
 * numbers it produces have to match the ones the original action produced, including its quirks
 * (only the {@code INSTRUCTION} counter is considered, a source file without that counter is
 * skipped entirely, a module root without that counter counts as 100%, and so on).
 */
public final class CoverageProcessor {

    private CoverageProcessor() {
    }

    /**
     * Equivalent of {@code getProjectCoverage(reports, changedFiles)}.
     *
     * @param reports the parsed JaCoCo reports
     * @param changedFiles the files changed by the pull request, with their added line numbers
     * @return the coverage of the changed files, grouped by module
     */
    public static CoverageModel.ProjectCoverage getProjectCoverage(
            List<JacocoModel.Report> reports,
            List<JacocoModel.ChangedFile> changedFiles) {
        List<JacocoModel.Report> safeReports = orEmpty(reports);
        List<JacocoModel.ChangedFile> safeChangedFiles = orEmpty(changedFiles);

        List<CoverageModel.ModuleCoverage> moduleCoverages = new ArrayList<>();
        List<LocalModule> modules = getModulesFromReports(safeReports);
        for (LocalModule module : modules) {
            List<CoverageModel.FileCoverage> files = getFileCoverageFromPackages(module.packages(), safeChangedFiles);
            if (!files.isEmpty()) {
                CoverageModel.Coverage moduleCoverage = getModuleCoverage(module);
                CoverageModel.Coverage changedCoverage = getCoverage(
                        files.stream().map(CoverageModel.FileCoverage::changed).toList());
                moduleCoverages.add(new CoverageModel.ModuleCoverage(
                        module.name(),
                        files,
                        new CoverageModel.Coverage(moduleCoverage.missed(), moduleCoverage.covered(),
                                moduleCoverage.percentage()),
                        changedCoverage));
            }
        }
        moduleCoverages.sort(descendingBy(module -> module.overall().percentage()));

        List<CoverageModel.FileCoverage> totalFiles = new ArrayList<>();
        for (CoverageModel.ModuleCoverage module : moduleCoverages) {
            totalFiles.addAll(module.files());
        }

        CoverageModel.Coverage changedCoverage = getCoverage(
                moduleCoverages.stream().map(CoverageModel.ModuleCoverage::changed).toList());
        CoverageModel.Coverage projectCoverage = getOverallProjectCoverage(safeReports);
        Double totalPercentage = getTotalPercentage(totalFiles);

        return new CoverageModel.ProjectCoverage(
                moduleCoverages,
                safeReports.size() > 1 || modules.size() > 1,
                projectCoverage,
                changedCoverage,
                totalPercentage != null ? totalPercentage : 100);
    }

    /*
     * ------------------------------------------------------------------ module discovery
     */

    /**
     * A module as the original understands it: anything that directly holds packages. Note that a
     * report that has both groups and packages of its own yields several modules, the groups first.
     */
    private record LocalModule(String name, List<JacocoModel.Package> packages, List<JacocoModel.Counter> counters) {
    }

    /** Equivalent of {@code getModulesFromReports}. */
    private static List<LocalModule> getModulesFromReports(List<JacocoModel.Report> reports) {
        List<LocalModule> modules = new ArrayList<>();
        for (JacocoModel.Report report : reports) {
            for (JacocoModel.Group group : orEmpty(report.groups())) {
                if (group == null) {
                    continue;
                }
                LocalModule module = getModuleFromParent(group.name(), group.packages(), group.counters());
                if (module != null) {
                    modules.add(module);
                }
            }
            LocalModule module = getModuleFromParent(report.name(), report.packages(), report.counters());
            if (module != null) {
                modules.add(module);
            }
        }
        return modules;
    }

    /** Equivalent of {@code getModuleFromParent}: only parents with at least one package qualify. */
    private static LocalModule getModuleFromParent(String name, List<JacocoModel.Package> packages,
            List<JacocoModel.Counter> counters) {
        if (packages != null && !packages.isEmpty()) {
            return new LocalModule(name, packages, orEmpty(counters));
        }
        return null;
    }

    /*
     * ------------------------------------------------------------------ file coverage
     */

    /** Equivalent of {@code getFileCoverageFromPackages}. */
    private static List<CoverageModel.FileCoverage> getFileCoverageFromPackages(List<JacocoModel.Package> packages,
            List<JacocoModel.ChangedFile> files) {
        List<CoverageModel.FileCoverage> resultFiles = new ArrayList<>();
        for (JacocoFile jacocoFile : getFilesWithCoverage(packages)) {
            String name = jacocoFile.name();
            String packageName = jacocoFile.packageName();
            JacocoModel.ChangedFile githubFile = findChangedFile(files, packageName + "/" + name);
            if (githubFile == null) {
                continue;
            }
            JacocoCounter instruction = findCounterByName(jacocoFile.counters(), "instruction");
            if (instruction == null) {
                // The original skips the whole file when it has no instruction counter.
                continue;
            }
            int missed = instruction.missed();
            int covered = instruction.covered();

            List<CoverageModel.LineCoverage> lines = new ArrayList<>();
            for (Integer lineNumber : orEmpty(githubFile.lines())) {
                JacocoModel.Line jacocoLine = findLine(jacocoFile.lines(), lineNumber);
                if (jacocoLine != null) {
                    lines.add(new CoverageModel.LineCoverage(
                            lineNumber,
                            new CoverageModel.Coverage(jacocoLine.mi(), jacocoLine.ci(),
                                    orZero(Percentages.calculatePercentage(jacocoLine.ci(), jacocoLine.mi()))),
                            new CoverageModel.Coverage(jacocoLine.mb(), jacocoLine.cb(),
                                    orZero(Percentages.calculatePercentage(jacocoLine.cb(), jacocoLine.mb())))));
                }
            }

            double changedMissed = 0.0;
            double changedCovered = 0.0;
            for (CoverageModel.LineCoverage line : lines) {
                changedMissed += Percentages.toFloat(line.instruction().missed());
                changedCovered += Percentages.toFloat(line.instruction().covered());
            }
            Double changedPercentage = Percentages.calculatePercentage(changedCovered, changedMissed);
            CoverageModel.Coverage changedCoverage = changedPercentage != null
                    ? new CoverageModel.Coverage(changedMissed, changedCovered, changedPercentage)
                    : null;

            Double overallPercentage = Percentages.calculatePercentage(covered, missed);
            if (overallPercentage != null) {
                resultFiles.add(new CoverageModel.FileCoverage(
                        name,
                        githubFile.url(),
                        new CoverageModel.Coverage(missed, covered, overallPercentage),
                        changedCoverage,
                        lines));
            }
        }
        resultFiles.sort(descendingBy(file -> file.overall().percentage()));
        return resultFiles;
    }

    /** Equivalent of {@code files.find(f => f.filePath.endsWith(`${packageName}/${name}`))}. */
    private static JacocoModel.ChangedFile findChangedFile(List<JacocoModel.ChangedFile> files, String suffix) {
        for (JacocoModel.ChangedFile file : files) {
            if (file != null && file.filePath() != null && file.filePath().endsWith(suffix)) {
                return file;
            }
        }
        return null;
    }

    private static JacocoCounter findCounterByName(List<JacocoCounter> counters, String name) {
        for (JacocoCounter counter : counters) {
            if (name.equals(counter.name())) {
                return counter;
            }
        }
        return null;
    }

    private static JacocoModel.Line findLine(List<JacocoModel.Line> lines, int number) {
        for (JacocoModel.Line line : lines) {
            if (line.nr() == number) {
                return line;
            }
        }
        return null;
    }

    /*
     * ------------------------------------------------------------------ aggregation
     */

    /** Equivalent of {@code getTotalPercentage}. */
    private static Double getTotalPercentage(List<CoverageModel.FileCoverage> files) {
        if (files.isEmpty()) {
            return null;
        }
        double missed = 0;
        double covered = 0;
        for (CoverageModel.FileCoverage file : files) {
            missed += file.overall().missed();
            covered += file.overall().covered();
        }
        return Percentages.toFloat((covered / (covered + missed)) * 100);
    }

    /** Equivalent of {@code getModuleCoverage}. */
    private static CoverageModel.Coverage getModuleCoverage(LocalModule module) {
        return getDetailedCoverage(module.counters(), "INSTRUCTION");
    }

    /** Equivalent of {@code getOverallProjectCoverage}: summed over the report roots, not the modules. */
    private static CoverageModel.Coverage getOverallProjectCoverage(List<JacocoModel.Report> reports) {
        if (reports.isEmpty()) {
            return null;
        }
        double covered = 0;
        double missed = 0;
        for (JacocoModel.Report report : reports) {
            CoverageModel.Coverage coverage = getDetailedCoverage(orEmpty(report.counters()), "INSTRUCTION");
            covered += coverage.covered();
            missed += coverage.missed();
        }
        double percentage = Percentages.toFloat((covered / (covered + missed)) * 100);
        if (Double.isNaN(percentage)) {
            return null;
        }
        return new CoverageModel.Coverage(missed, covered, percentage);
    }

    /**
     * Equivalent of {@code getDetailedCoverage}. Note the fallback when the counter is absent: the
     * original returns a <em>100%</em> coverage, not a 0% one.
     */
    private static CoverageModel.Coverage getDetailedCoverage(List<JacocoModel.Counter> counters, String type) {
        for (JacocoModel.Counter counter : orEmpty(counters)) {
            if (counter != null && type.equals(counter.type())) {
                double missed = counter.missed();
                double covered = counter.covered();
                return new CoverageModel.Coverage(missed, covered,
                        Percentages.toFloat((covered / (covered + missed)) * 100));
            }
        }
        return new CoverageModel.Coverage(0, 0, 100);
    }

    /**
     * Equivalent of the generic {@code getCoverage(entity)}, which sums the {@code changed} coverage
     * of a list of files or of modules. The argument is the list of their {@code changed} values, so
     * an empty list means an empty entity list, and a {@code null} element a missing coverage.
     */
    private static CoverageModel.Coverage getCoverage(List<CoverageModel.Coverage> changedCoverages) {
        if (changedCoverages.isEmpty()) {
            return null;
        }
        double changedMissed = 0.0;
        double changedCovered = 0.0;
        for (CoverageModel.Coverage coverage : changedCoverages) {
            changedMissed += Percentages.toFloat(coverage != null ? coverage.missed() : 0);
            changedCovered += Percentages.toFloat(coverage != null ? coverage.covered() : 0);
        }
        Double changedPercentage = Percentages.calculatePercentage(changedCovered, changedMissed);
        if (changedPercentage == null || Double.isNaN(changedPercentage)) {
            return null;
        }
        return new CoverageModel.Coverage(changedMissed, changedCovered, changedPercentage);
    }

    /*
     * ------------------------------------------------------------------ getFilesWithCoverage
     */

    /** A source file flattened out of its package, as {@code JacocoFile} in {@code models/jacoco.ts}. */
    private record JacocoFile(String name, String packageName, List<JacocoCounter> counters,
            List<JacocoModel.Line> lines) {
    }

    /** A counter whose type has been lowercased, as {@code JacocoCounter} in {@code models/jacoco.ts}. */
    private record JacocoCounter(String name, int missed, int covered) {
    }

    /**
     * Equivalent of {@code getFilesWithCoverage}: flattens the packages into one record per source
     * file, keeping the package name (with slashes) and lowercasing the counter types.
     */
    private static List<JacocoFile> getFilesWithCoverage(List<JacocoModel.Package> packages) {
        List<JacocoFile> files = new ArrayList<>();
        for (JacocoModel.Package item : orEmpty(packages)) {
            String packageName = item.name();
            for (JacocoModel.SourceFile sourceFile : orEmpty(item.sourceFiles())) {
                List<JacocoCounter> counters = new ArrayList<>();
                for (JacocoModel.Counter counter : orEmpty(sourceFile.counters())) {
                    counters.add(new JacocoCounter(counter.type().toLowerCase(), counter.missed(), counter.covered()));
                }
                files.add(new JacocoFile(sourceFile.name(), packageName, counters, orEmpty(sourceFile.lines())));
            }
        }
        return files;
    }

    /*
     * ------------------------------------------------------------------ helpers
     */

    /**
     * Mirrors the JavaScript comparator {@code (a, b) => b.percentage - a.percentage}, including the
     * way a {@code NaN} difference leaves the two elements in their original order.
     */
    private static <T> Comparator<T> descendingBy(ToDoubleFunction<T> percentage) {
        return (a, b) -> {
            double difference = percentage.applyAsDouble(b) - percentage.applyAsDouble(a);
            if (difference < 0) {
                return -1;
            }
            if (difference > 0) {
                return 1;
            }
            return 0;
        };
    }

    private static double orZero(Double value) {
        return value != null ? value : 0;
    }

    private static <T> List<T> orEmpty(List<T> list) {
        return list != null ? list : List.of();
    }
}
