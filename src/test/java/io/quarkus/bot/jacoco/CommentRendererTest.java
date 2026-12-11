package io.quarkus.bot.jacoco;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import io.quarkus.bot.jacoco.CoverageModel.Coverage;
import io.quarkus.bot.jacoco.CoverageModel.Emoji;
import io.quarkus.bot.jacoco.CoverageModel.FileCoverage;
import io.quarkus.bot.jacoco.CoverageModel.MinCoverage;
import io.quarkus.bot.jacoco.CoverageModel.ModuleCoverage;
import io.quarkus.bot.jacoco.CoverageModel.ProjectCoverage;

/**
 * Behavioural tests for the port of {@code src/render.ts} from madrapps/jacoco-report v1.8.0.
 * <p>
 * The interesting cases assert on the whole rendered comment, because the value of this class is
 * exactly its byte-for-byte output.
 */
class CommentRendererTest {

    private static final Emoji EMOJI = new Emoji(":white_check_mark:", ":x:");

    private static FileCoverage file(String name, String url, Coverage overall, Coverage changed) {
        return new FileCoverage(name, url, overall, changed, List.of());
    }

    // ---------------------------------------------------------------- getTitle

    @Test
    void titleIsEmptyWhenAbsent() {
        assertThat(CommentRenderer.getTitle(null)).isEmpty();
        assertThat(CommentRenderer.getTitle("")).isEmpty();
        assertThat(CommentRenderer.getTitle("   ")).isEmpty();
    }

    @Test
    void titleIsRenderedAsLevelThreeHeadingAndTrimmed() {
        assertThat(CommentRenderer.getTitle("Coverage Report")).isEqualTo("### Coverage Report\n");
        assertThat(CommentRenderer.getTitle("  Coverage Report  ")).isEqualTo("### Coverage Report\n");
    }

    @Test
    void titleAlreadyCarryingAHeadingMarkerIsLeftAlone() {
        assertThat(CommentRenderer.getTitle("# Coverage Report")).isEqualTo("# Coverage Report\n");
        assertThat(CommentRenderer.getTitle("  ## Coverage Report  ")).isEqualTo("## Coverage Report\n");
    }

    // ------------------------------------------------------------ whole comment

    @Test
    void rendersSingleModuleProject() {
        ProjectCoverage project = new ProjectCoverage(
                List.of(new ModuleCoverage("app",
                        List.of(
                                file("Foo.java", "https://host/Foo.java", new Coverage(5, 95, 95),
                                        new Coverage(0, 2, 100)),
                                file("Bar.java", "https://host/Bar.java", new Coverage(50, 50, 50),
                                        new Coverage(2, 1, 33.33))),
                        new Coverage(55, 145, 72.5), new Coverage(2, 3, 60))),
                false,
                new Coverage(20, 80, 80),
                new Coverage(1, 3, 75),
                75);

        String comment = CommentRenderer.getPRComment(project, new MinCoverage(80, 60), "Coverage Report", EMOJI);

        assertThat(comment).isEqualTo("""
                ### Coverage Report
                |Overall Project|80% **`-1%`**|:white_check_mark:|
                |:-|:-|:-:|
                |Files changed|75%|:white_check_mark:|
                <br>

                |File|Coverage||
                |:-|:-|:-:|
                |[Foo.java](https://host/Foo.java)|95%|:white_check_mark:|
                |[Bar.java](https://host/Bar.java)|50% **`-2%`**|:x:|""");
    }

    @Test
    void rendersMultiModuleProject() {
        ModuleCoverage core = new ModuleCoverage("core",
                List.of(
                        file("Core.java", "https://host/core/Core.java", new Coverage(20, 80, 80),
                                new Coverage(0, 3, 100)),
                        file("Util.java", "https://host/core/Util.java", new Coverage(30, 70, 70),
                                new Coverage(1, 1, 50))),
                new Coverage(50, 150, 75), new Coverage(1, 4, 80));
        ModuleCoverage web = new ModuleCoverage("web",
                List.of(file("Web.java", "https://host/web/Web.java", new Coverage(50, 150, 75),
                        new Coverage(3, 2, 40))),
                new Coverage(50, 150, 75), new Coverage(3, 2, 40));

        ProjectCoverage project = new ProjectCoverage(List.of(core, web), true,
                new Coverage(100, 300, 75), new Coverage(4, 6, 60), 60);

        String comment = CommentRenderer.getPRComment(project, new MinCoverage(70, 80), "Code Coverage", EMOJI);

        assertThat(comment).isEqualTo("""
                ### Code Coverage
                |Overall Project|75% **`-1%`**|:white_check_mark:|
                |:-|:-|:-:|
                |Files changed|60%|:x:|
                <br>

                |Module|Coverage||
                |:-|:-|:-:|
                |core|75% **`-0.5%`**|:white_check_mark:|
                |web|75% **`-1.5%`**|:x:|

                <details>
                <summary>Files</summary>

                |Module|File|Coverage||
                |:-|:-|:-|:-:|
                |core|[Core.java](https://host/core/Core.java)|80%|:white_check_mark:|
                ||[Util.java](https://host/core/Util.java)|70% **`-1%`**|:x:|
                |web|[Web.java](https://host/web/Web.java)|75% **`-1.5%`**|:x:|

                </details>""");
    }

    @Test
    void rendersWithoutTitleAndWithoutChangedLinesAndKeepsTrailingZerosOff() {
        ProjectCoverage project = new ProjectCoverage(
                List.of(new ModuleCoverage("app",
                        List.of(file("A.java", "u", new Coverage(15, 85, 85), null)),
                        new Coverage(15, 85, 85), null)),
                false,
                new Coverage(15, 85, 85),
                null,
                100);

        String comment = CommentRenderer.getPRComment(project, new MinCoverage(80, 60), null, EMOJI);

        // 85 must render as "85%", not "85.00%": the original does parseFloat(value.toFixed(2)).
        assertThat(comment).isEqualTo("""
                |Overall Project|85%|:white_check_mark:|
                |:-|:-|:-:|

                |File|Coverage||
                |:-|:-|:-:|
                |[A.java](u)|85%|:white_check_mark:|""");
        assertThat(comment).doesNotContain("85.00");
    }

    @Test
    void rendersTitleThatAlreadyStartsWithAHash() {
        ProjectCoverage project = new ProjectCoverage(
                List.of(new ModuleCoverage("app",
                        List.of(file("A.java", "u", new Coverage(15, 85, 85), null)),
                        new Coverage(15, 85, 85), null)),
                false,
                new Coverage(15, 85, 85),
                null,
                100);

        String comment = CommentRenderer.getPRComment(project, new MinCoverage(80, 60), "# JaCoCo", EMOJI);

        assertThat(comment).startsWith("# JaCoCo\n|Overall Project|");
    }

    @Test
    void absentOverallCoverageRendersOnlyTheAbsenceNotice() {
        ProjectCoverage project = new ProjectCoverage(List.of(), false, null, null, 100);

        assertThat(CommentRenderer.getPRComment(project, new MinCoverage(80, 60), "Coverage", EMOJI))
                .isEqualTo("### Coverage\n> There is no coverage information present for the Files changed");

        assertThat(CommentRenderer.getPRComment(project, new MinCoverage(80, 60), null, EMOJI))
                .isEqualTo("> There is no coverage information present for the Files changed");
    }

    @Test
    void emptyModulesRenderTheOverallTableFollowedByTheAbsenceNotice() {
        ProjectCoverage project = new ProjectCoverage(List.of(), false, new Coverage(20, 80, 80), null, 100);

        assertThat(CommentRenderer.getPRComment(project, new MinCoverage(80, 60), null, EMOJI)).isEqualTo("""
                |Overall Project|80%|:white_check_mark:|
                |:-|:-|:-:|

                > There is no coverage information present for the Files changed""");
    }

    // ------------------------------------------------------- suppressed deltas

    @Test
    void deltaRoundingToZeroIsNotRendered() {
        // 1 missed instruction out of 100,000,000 is a 0.000001% drop, which rounds to 0.
        ProjectCoverage project = new ProjectCoverage(
                List.of(new ModuleCoverage("app",
                        List.of(file("A.java", "u", new Coverage(1000000, 99000000, 99), new Coverage(1, 9, 90))),
                        new Coverage(1000000, 99000000, 99), new Coverage(1, 9, 90))),
                false,
                new Coverage(1000000, 99000000, 99),
                new Coverage(1, 9, 90),
                90);

        String comment = CommentRenderer.getPRComment(project, new MinCoverage(80, 60), null, EMOJI);

        assertThat(comment).startsWith("|Overall Project|99%|:white_check_mark:|\n");
        assertThat(comment).contains("|[A.java](u)|99%|:white_check_mark:|");
        assertThat(comment).doesNotContain("**`");
    }

    @Test
    void deltaRoundingToOneHundredIsNotRendered() {
        // 99999 missed out of 100000 is a 99.999% drop, which rounds to 100.
        ProjectCoverage project = new ProjectCoverage(
                List.of(new ModuleCoverage("app",
                        List.of(file("A.java", "u", new Coverage(50000, 50000, 50), new Coverage(99999, 1, 0.001))),
                        new Coverage(50000, 50000, 50), new Coverage(99999, 1, 0.001))),
                false,
                new Coverage(50000, 50000, 50),
                new Coverage(99999, 1, 0.001),
                0.001);

        String comment = CommentRenderer.getPRComment(project, new MinCoverage(80, 60), null, EMOJI);

        assertThat(comment).doesNotContain("**`");
        assertThat(comment).startsWith("|Overall Project|50%|:x:|\n");
    }

    // ------------------------------------------------------- absent percentages

    @Test
    void absentPercentageRendersAsNaNAndStillPasses() {
        ProjectCoverage project = new ProjectCoverage(
                List.of(new ModuleCoverage("app",
                        List.of(file("A.java", "u", new Coverage(0, 0, Double.NaN), null)),
                        new Coverage(0, 0, Double.NaN), null)),
                false,
                new Coverage(0, 0, Double.NaN),
                null,
                100);

        assertThat(CommentRenderer.getPRComment(project, new MinCoverage(80, 60), null, EMOJI)).isEqualTo("""
                |Overall Project|NaN%|:white_check_mark:|
                |:-|:-|:-:|

                |File|Coverage||
                |:-|:-|:-:|
                |[A.java](u)|NaN%|:white_check_mark:|""");
    }
}
