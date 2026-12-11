package io.quarkus.bot.jacoco;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * Behavioural tests for the port of {@code getChangedLines} from madrapps/jacoco-report v1.8.0.
 */
class DiffParserTest {

    @Test
    void nullPatchYieldsNoLines() {
        assertThat(DiffParser.getChangedLines(null)).isEmpty();
    }

    @Test
    void blankPatchYieldsNoLines() {
        assertThat(DiffParser.getChangedLines("")).isEmpty();
        assertThat(DiffParser.getChangedLines("   \n  ")).isEmpty();
    }

    @Test
    void patchWithoutHunkHeaderYieldsNoLines() {
        String patch = """
                diff --git a/F.java b/F.java
                +this line is not inside a hunk""";

        assertThat(DiffParser.getChangedLines(patch)).isEmpty();
    }

    @Test
    void singleHunkRecordsAddedLines() {
        String patch = """
                @@ -1,4 +1,5 @@
                 context
                +added1
                 context
                +added2""";

        assertThat(DiffParser.getChangedLines(patch)).containsExactly(2, 4);
    }

    @Test
    void multipleHunksAreWalkedIndependently() {
        String patch = """
                @@ -1,4 +1,5 @@
                 context
                +added1
                 context
                +added2
                @@ -20,3 +25,4 @@
                 ctx
                +added3""";

        assertThat(DiffParser.getChangedLines(patch)).containsExactly(2, 4, 26);
    }

    @Test
    void deletionsDoNotAdvanceTheNewFileCounter() {
        String patch = """
                @@ -10,6 +10,5 @@
                 ctx
                -removed1
                +added1
                -removed2
                 ctx""";

        assertThat(DiffParser.getChangedLines(patch)).containsExactly(11);
    }

    @Test
    void additionsAndDeletionsInterleavedAcrossHunks() {
        String patch = """
                @@ -1,5 +1,5 @@
                 a
                -b
                +b2
                 c
                -d
                +d2
                @@ -30,4 +40,6 @@
                -gone
                +one
                +two
                 tail""";

        assertThat(DiffParser.getChangedLines(patch)).containsExactly(2, 4, 40, 41);
    }

    @Test
    void patchWithOnlyDeletionsYieldsNoLines() {
        String patch = """
                @@ -1,3 +1,1 @@
                 ctx
                -gone1
                -gone2""";

        assertThat(DiffParser.getChangedLines(patch)).isEmpty();
    }

    @Test
    void preambleBeforeTheFirstHunkIsIgnored() {
        String patch = """
                diff --git a/F.java b/F.java
                index 1234567..89abcde 100644
                --- a/F.java
                +++ b/F.java
                @@ -1,2 +1,3 @@
                 ctx
                +new""";

        assertThat(DiffParser.getChangedLines(patch)).containsExactly(2);
    }

    @Test
    void hunkHeaderWithoutLineCountsIsSupported() {
        String patch = """
                @@ -1 +7 @@
                +only""";

        assertThat(DiffParser.getChangedLines(patch)).containsExactly(7);
    }

    @Test
    void duplicateLineNumbersAreDeduplicatedPreservingOrder() {
        String patch = """
                @@ -1,2 +5,2 @@
                +five
                +six
                @@ -1,2 +5,2 @@
                +five again""";

        assertThat(DiffParser.getChangedLines(patch)).containsExactly(5, 6);
    }
}
