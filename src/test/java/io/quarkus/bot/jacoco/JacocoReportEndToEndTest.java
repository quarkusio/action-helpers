package io.quarkus.bot.jacoco;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Walks a real JaCoCo report all the way through parsing, coverage computation and rendering, and
 * asserts the complete markdown.
 * <p>
 * The expected strings below were derived by hand from the TypeScript of madrapps/jacoco-report
 * v1.8.0 ({@code process.ts} and {@code render.ts}), not from this implementation's output. They
 * are the contract: if a refactoring changes them, the comment posted on pull requests has changed
 * too.
 */
class JacocoReportEndToEndTest {

    private static final CoverageModel.Emoji EMOJI = new CoverageModel.Emoji(":green_apple:", ":x:");
    private static final String URL = "https://github.com/o/r/blob/sha/src/main/java/io/quarkus/bot/Single.java";

    @Test
    void singleModuleReportRendersTheExpectedComment() throws IOException {
        CoverageModel.ProjectCoverage project = CoverageProcessor.getProjectCoverage(
                List.of(parse("jacoco/single-module.xml")),
                List.of(new JacocoModel.ChangedFile("src/main/java/io/quarkus/bot/Single.java", URL, List.of(3, 5))));

        // Report root INSTRUCTION is 6 missed / 8 covered -> 57.14%.
        assertThat(project.overall()).isEqualTo(new CoverageModel.Coverage(6, 8, 57.14));
        // Single.java's own INSTRUCTION counter is 2 missed / 8 covered -> 80%.
        assertThat(project.coverageChangedFiles()).isEqualTo(80);
        // Line 3 carries 3 covered instructions, line 5 none, so the changed lines are fully covered.
        assertThat(project.changed()).isEqualTo(new CoverageModel.Coverage(0, 3, 100));
        assertThat(project.multiModule()).isFalse();

        String comment = CommentRenderer.getPRComment(project, new CoverageModel.MinCoverage(40, 40), "📊 Coverage",
                EMOJI);

        assertThat(comment).isEqualTo("""
                ### 📊 Coverage
                |Overall Project|57.14%|:green_apple:|
                |:-|:-|:-:|
                |Files changed|100%|:green_apple:|
                <br>

                |File|Coverage||
                |:-|:-|:-:|
                |[Single.java](""" + URL + ")|80%|:green_apple:|");
    }

    @Test
    void coverageBelowTheThresholdOnlyChangesTheEmoji() throws IOException {
        CoverageModel.ProjectCoverage project = CoverageProcessor.getProjectCoverage(
                List.of(parse("jacoco/single-module.xml")),
                List.of(new JacocoModel.ChangedFile("src/main/java/io/quarkus/bot/Single.java", URL, List.of(3, 5))));

        // Thresholds above the measured coverage: the original never fails the build, it only
        // swaps the emoji.
        String comment = CommentRenderer.getPRComment(project, new CoverageModel.MinCoverage(90, 90), "", EMOJI);

        // Only the "Overall Project" row turns red. The per-file row is judged on the file's
        // *changed* coverage against the *changed* threshold - not on its overall coverage - so
        // Single.java still passes at 100% of its changed lines even though its overall 80% is
        // below the threshold. The percentage shown in that row is nonetheless the overall one.
        assertThat(comment).isEqualTo("""
                |Overall Project|57.14%|:x:|
                |:-|:-|:-:|
                |Files changed|100%|:green_apple:|
                <br>

                |File|Coverage||
                |:-|:-|:-:|
                |[Single.java](""" + URL + ")|80%|:green_apple:|");
    }

    @Test
    void aChangedFileWithNoCoverageInformationRendersTheAbsentNotice() throws IOException {
        CoverageModel.ProjectCoverage project = CoverageProcessor.getProjectCoverage(
                List.of(parse("jacoco/single-module.xml")),
                List.of(new JacocoModel.ChangedFile("docs/README.adoc", "https://example.invalid", List.of(1))));

        assertThat(project.modules()).isEmpty();

        String comment = CommentRenderer.getPRComment(project, new CoverageModel.MinCoverage(40, 40), "📊 Coverage",
                EMOJI);

        assertThat(comment).isEqualTo("""
                ### 📊 Coverage
                |Overall Project|57.14%|:green_apple:|
                |:-|:-|:-:|

                > There is no coverage information present for the Files changed""");
    }

    private static JacocoModel.Report parse(String resource) throws IOException {
        try (InputStream in = JacocoReportEndToEndTest.class.getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).as("test resource %s", resource).isNotNull();
            return JacocoXmlParser.parse(in);
        }
    }
}
