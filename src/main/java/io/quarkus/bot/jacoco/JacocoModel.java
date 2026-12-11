package io.quarkus.bot.jacoco;

import java.util.List;

/**
 * Model of a parsed JaCoCo XML report.
 * <p>
 * Mirrors the shape of {@code src/models/jacoco-types.ts} in madrapps/jacoco-report v1.8.0,
 * so that the port can be compared against the original one-to-one.
 */
public final class JacocoModel {

    private JacocoModel() {
    }

    /** A {@code <counter>} element. {@code type} is kept verbatim, e.g. {@code INSTRUCTION}. */
    public record Counter(String type, int missed, int covered) {
    }

    /**
     * A {@code <line>} element.
     * <p>
     * {@code mi}/{@code ci} are missed/covered instructions, {@code mb}/{@code cb} missed/covered
     * branches. Absent attributes default to {@code 0}, as in the original.
     */
    public record Line(int nr, int mi, int ci, int mb, int cb) {
    }

    /** A {@code <sourcefile>} element. */
    public record SourceFile(String name, List<Line> lines, List<Counter> counters) {
    }

    /** A {@code <package>} element. Note {@code name} uses slashes, e.g. {@code io/quarkus/bot}. */
    public record Package(String name, List<SourceFile> sourceFiles, List<Counter> counters) {
    }

    /** A {@code <group>} element: one module of a multi-module report. */
    public record Group(String name, List<Package> packages, List<Counter> counters) {
    }

    /** The root {@code <report>} element. */
    public record Report(String name, List<Group> groups, List<Package> packages, List<Counter> counters) {
    }

    /**
     * A file changed in the pull request.
     *
     * @param filePath repository-relative path, as returned by the GitHub API
     * @param url blob URL of the file at the head commit
     * @param lines line numbers <em>added</em> by the pull request, in the order they appear in the patch
     */
    public record ChangedFile(String filePath, String url, List<Integer> lines) {
    }
}
