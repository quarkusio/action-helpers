package io.quarkus.bot.jacoco;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import io.quarkus.bot.jacoco.JacocoModel.Counter;
import io.quarkus.bot.jacoco.JacocoModel.Group;
import io.quarkus.bot.jacoco.JacocoModel.Line;
import io.quarkus.bot.jacoco.JacocoModel.Package;
import io.quarkus.bot.jacoco.JacocoModel.Report;
import io.quarkus.bot.jacoco.JacocoModel.SourceFile;

/**
 * Tests {@link JacocoXmlParser} against the behaviour of {@code parseToReport} in
 * madrapps/jacoco-report v1.8.0.
 */
class JacocoXmlParserTest {

    @Test
    void parsesTheGroupsOfAMultiModuleReport() throws IOException {
        Report report = parseResource("jacoco/multi-module.xml");

        assertThat(report.name()).isEqualTo("action-helpers");
        assertThat(report.groups()).extracting(Group::name).containsExactly("core", "extensions");
        // A multi-module report has no package directly under <report>; getElementsByTagName would
        // wrongly report the groups' packages here.
        assertThat(report.packages()).isEmpty();
    }

    @Test
    void keepsEveryPackageInItsOwnGroup() throws IOException {
        Report report = parseResource("jacoco/multi-module.xml");

        assertThat(group(report, "core").packages()).extracting(Package::name)
                .containsExactly("io/quarkus/bot/core", "io/quarkus/bot/core/internal");
        assertThat(group(report, "extensions").packages()).extracting(Package::name)
                .containsExactly("io/quarkus/bot/ext");
    }

    @Test
    void doesNotFlattenAGroupNestedInsideAGroup() throws IOException {
        Report report = parseResource("jacoco/multi-module.xml");

        // The original reads only the name and the counters of a nested group, never its packages,
        // so 'extensions-internal' and its package contribute nothing at all.
        assertThat(report.groups()).extracting(Group::name).doesNotContain("extensions-internal");
        assertThat(report.groups()).flatExtracting(Group::packages).extracting(Package::name)
                .doesNotContain("io/quarkus/bot/nested");
        assertThat(group(report, "extensions").counters())
                .containsExactly(new Counter("INSTRUCTION", 4, 7), new Counter("LINE", 1, 2));
    }

    @Test
    void parsesTheSourceFilesAndLinesOfAGroupedPackage() throws IOException {
        Report report = parseResource("jacoco/multi-module.xml");

        Package pkg = group(report, "core").packages().get(0);
        assertThat(pkg.sourceFiles()).extracting(SourceFile::name).containsExactly("Core.java", "CoreUtil.java");

        SourceFile core = pkg.sourceFiles().get(0);
        assertThat(core.lines()).containsExactly(
                new Line(10, 0, 5, 0, 2),
                new Line(11, 3, 0, 2, 0),
                new Line(12, 0, 4, 0, 0));
        assertThat(core.counters()).containsExactly(
                new Counter("INSTRUCTION", 3, 9),
                new Counter("BRANCH", 2, 2),
                new Counter("LINE", 1, 2));
    }

    @Test
    void parsesPackagesDeclaredDirectlyUnderTheReport() throws IOException {
        Report report = parseResource("jacoco/single-module.xml");

        assertThat(report.name()).isEqualTo("single");
        assertThat(report.groups()).isEmpty();
        assertThat(report.packages()).extracting(Package::name)
                .containsExactly("io/quarkus/bot", "io/quarkus/bot/empty");
    }

    @Test
    void parsesCountersAtEveryLevelKeepingTheTypeVerbatim() throws IOException {
        Report report = parseResource("jacoco/single-module.xml");

        assertThat(report.counters()).containsExactly(
                new Counter("INSTRUCTION", 6, 8),
                new Counter("LINE", 1, 2));

        Package pkg = report.packages().get(0);
        assertThat(pkg.counters()).containsExactly(
                new Counter("INSTRUCTION", 2, 8),
                new Counter("LINE", 1, 2));
        assertThat(pkg.sourceFiles().get(0).counters()).containsExactly(
                new Counter("INSTRUCTION", 2, 8),
                new Counter("LINE", 1, 2));
    }

    @Test
    void ignoresTheCountersOfClassesAndMethods() throws IOException {
        Report report = parseResource("jacoco/multi-module.xml");

        // <class> and <method> carry counters of their own; only the package's direct counters
        // belong to the package.
        Package pkg = group(report, "core").packages().get(0);
        assertThat(pkg.counters()).containsExactly(
                new Counter("INSTRUCTION", 3, 13),
                new Counter("BRANCH", 2, 2),
                new Counter("LINE", 1, 3),
                new Counter("CLASS", 0, 2));
    }

    @Test
    void defaultsMissingLineAttributesToZero() throws IOException {
        Report report = parseResource("jacoco/single-module.xml");

        List<Line> lines = report.packages().get(0).sourceFiles().get(0).lines();
        assertThat(lines).containsExactly(
                new Line(3, 0, 3, 0, 0),
                new Line(5, 0, 0, 0, 0),
                new Line(8, 0, 2, 0, 1));
    }

    @Test
    void keepsExplicitZeroAttributes() throws IOException {
        Report report = parseResource("jacoco/multi-module.xml");

        SourceFile coreUtil = group(report, "core").packages().get(0).sourceFiles().get(1);
        assertThat(coreUtil.lines()).containsExactly(new Line(7, 0, 4, 0, 0));
    }

    @Test
    void missingCollectionsBecomeEmptyListsRatherThanNull() throws IOException {
        Package empty = parseResource("jacoco/single-module.xml").packages().get(1);
        assertThat(empty.sourceFiles()).isNotNull().isEmpty();

        Report bare = parse("<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<!DOCTYPE report PUBLIC \"-//JACOCO//DTD Report 1.1//EN\" \"report.dtd\">"
                + "<report name=\"bare\"/>");
        assertThat(bare.name()).isEqualTo("bare");
        assertThat(bare.groups()).isNotNull().isEmpty();
        assertThat(bare.packages()).isNotNull().isEmpty();
        assertThat(bare.counters()).isNotNull().isEmpty();

        Report emptySourceFile = parse("<report name=\"r\"><package name=\"p\">"
                + "<sourcefile name=\"S.java\"/></package></report>");
        SourceFile sourceFile = emptySourceFile.packages().get(0).sourceFiles().get(0);
        assertThat(sourceFile.lines()).isNotNull().isEmpty();
        assertThat(sourceFile.counters()).isNotNull().isEmpty();
    }

    @Test
    @Timeout(30)
    void parsesAReportWithADoctypeWithoutResolvingIt() throws IOException {
        // The standard JaCoCo DOCTYPE, whose system id is the relative "report.dtd" that is never
        // shipped next to the report.
        assertThat(parseResource("jacoco/single-module.xml").name()).isEqualTo("single");

        // A DOCTYPE and an external parameter entity pointing at an unreachable host: this parses
        // only because neither is fetched. A runner without network access behaves the same.
        Report report = parseResource("jacoco/doctype-unreachable-dtd.xml");
        assertThat(report.name()).isEqualTo("offline");
        assertThat(report.packages()).extracting(Package::name).containsExactly("io/quarkus/bot/offline");
        assertThat(report.counters()).containsExactly(new Counter("INSTRUCTION", 0, 2));
    }

    @Test
    void rejectsADocumentWhoseRootIsNotAReport() {
        assertThatThrownBy(() -> parseResource("jacoco/not-a-report.xml"))
                .isInstanceOf(IOException.class)
                .hasMessage("Invalid report");

        assertThatThrownBy(() -> parse("<report-bundle name=\"x\"/>"))
                .isInstanceOf(IOException.class)
                .hasMessage("Invalid report");
    }

    @Test
    void rejectsMalformedXml() {
        IOException exception = catchThrowableOfType(() -> parse("<report name=\"x\">"), IOException.class);

        assertThat(exception).isNotNull();
        assertThat(exception).hasMessageNotContaining("Invalid report");
    }

    @Test
    void parsesFromAPath() throws IOException, URISyntaxException {
        URL url = JacocoXmlParserTest.class.getClassLoader().getResource("jacoco/multi-module.xml");
        assertThat(url).isNotNull();

        Report report = JacocoXmlParser.parse(Path.of(url.toURI()));

        assertThat(report.name()).isEqualTo("action-helpers");
        assertThat(report.groups()).extracting(Group::name).containsExactly("core", "extensions");
    }

    private static Group group(Report report, String name) {
        return report.groups().stream().filter(g -> g.name().equals(name)).findFirst()
                .orElseThrow(() -> new AssertionError("No group named " + name));
    }

    private static Report parse(String xml) throws IOException {
        return JacocoXmlParser.parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }

    private static Report parseResource(String resource) throws IOException {
        try (InputStream in = JacocoXmlParserTest.class.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) {
                throw new UncheckedIOException(new IOException("Missing test resource " + resource));
            }
            return JacocoXmlParser.parse(in);
        }
    }
}
