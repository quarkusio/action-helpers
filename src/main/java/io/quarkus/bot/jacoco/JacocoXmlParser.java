package io.quarkus.bot.jacoco;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.ErrorHandler;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;

/**
 * Parses a JaCoCo XML report into {@link JacocoModel.Report}.
 * <p>
 * Port of {@code parseToReport}/{@code convertObjToReport}/{@code getPackage}/{@code getCounter} in
 * {@code src/util.ts} of madrapps/jacoco-report v1.8.0. The original feeds the XML to {@code xml2js}
 * and then picks fields off the resulting object; the shape of what it picks is reproduced here
 * one-to-one, with these deliberate choices:
 * <ul>
 * <li>Only <em>direct</em> children are considered at every level, as {@code xml2js} nests children
 * under their parent. {@link org.w3c.dom.Element#getElementsByTagName(String)} would descend
 * recursively and, for instance, pull a group's packages into the report's own package list, or a
 * class' and method's counters into the package's counter list.</li>
 * <li>A {@code <group>} nested inside a {@code <group>} is <em>not</em> flattened into the report:
 * the original only reads {@code grp.group[].name} and {@code grp.group[].counter} and never looks
 * at its packages, so those packages contribute nothing. Only the groups directly under
 * {@code <report>} are returned.</li>
 * <li>{@code <class>}/{@code <method>}/{@code <sessioninfo>} elements are parsed by the original but
 * unused by everything downstream, and have no place in {@link JacocoModel}; they are skipped.</li>
 * <li>Collections are never {@code null}: an absent child element list becomes an empty list, where
 * the original leaves {@code undefined} and defaults it at every use site with {@code ?? []}.</li>
 * <li>Absent {@code mi}/{@code ci}/{@code mb}/{@code cb} on a {@code <line>} become {@code 0}. The
 * original leaves them {@code undefined} and applies {@code ?? 0} in {@code getFilesWithCoverage}.</li>
 * </ul>
 * <p>
 * JaCoCo reports carry a {@code <!DOCTYPE report PUBLIC "-//JACOCO//DTD Report 1.1//EN"
 * "report.dtd">} declaration. The DOCTYPE is accepted but never resolved: the external subset and
 * any external entity are neither fetched nor read from disk, so parsing works offline and the
 * report cannot mount an XXE attack against the runner.
 */
public final class JacocoXmlParser {

    private static final String LOAD_EXTERNAL_DTD = "http://apache.org/xml/features/nonvalidating/load-external-dtd";
    private static final String EXTERNAL_GENERAL_ENTITIES = "http://xml.org/sax/features/external-general-entities";
    private static final String EXTERNAL_PARAMETER_ENTITIES = "http://xml.org/sax/features/external-parameter-entities";

    private JacocoXmlParser() {
    }

    /**
     * Parses the JaCoCo XML report at {@code path}.
     *
     * @throws IOException if the file cannot be read, is not well formed, or its root element is not
     *         {@code <report>}
     */
    public static JacocoModel.Report parse(Path path) throws IOException {
        try (InputStream in = Files.newInputStream(path)) {
            return parse(in);
        }
    }

    /**
     * Parses the JaCoCo XML report read from {@code in}. The stream is not closed.
     *
     * @throws IOException if the stream cannot be read, is not well formed, or its root element is
     *         not {@code <report>}
     */
    public static JacocoModel.Report parse(InputStream in) throws IOException {
        Element report = readDocument(in).getDocumentElement();
        // The original looks for a 'report' key in the xml2js output, which is the root element,
        // and throws new Error('Invalid report') when it is missing.
        if (report == null || !"report".equals(report.getNodeName())) {
            throw new IOException("Invalid report");
        }
        return new JacocoModel.Report(attribute(report, "name"), groups(report), packages(report), counters(report));
    }

    private static List<JacocoModel.Group> groups(Element report) throws IOException {
        List<JacocoModel.Group> groups = new ArrayList<>();
        for (Element group : children(report, "group")) {
            // Deliberately not recursive: see the class javadoc.
            groups.add(new JacocoModel.Group(attribute(group, "name"), packages(group), counters(group)));
        }
        return groups;
    }

    private static List<JacocoModel.Package> packages(Element parent) throws IOException {
        List<JacocoModel.Package> packages = new ArrayList<>();
        for (Element pkg : children(parent, "package")) {
            packages.add(new JacocoModel.Package(attribute(pkg, "name"), sourceFiles(pkg), counters(pkg)));
        }
        return packages;
    }

    private static List<JacocoModel.SourceFile> sourceFiles(Element pkg) throws IOException {
        List<JacocoModel.SourceFile> sourceFiles = new ArrayList<>();
        for (Element sourceFile : children(pkg, "sourcefile")) {
            sourceFiles.add(new JacocoModel.SourceFile(attribute(sourceFile, "name"), lines(sourceFile),
                    counters(sourceFile)));
        }
        return sourceFiles;
    }

    private static List<JacocoModel.Line> lines(Element sourceFile) throws IOException {
        List<JacocoModel.Line> lines = new ArrayList<>();
        for (Element line : children(sourceFile, "line")) {
            lines.add(new JacocoModel.Line(intAttribute(line, "nr"), intAttribute(line, "mi"),
                    intAttribute(line, "ci"), intAttribute(line, "mb"), intAttribute(line, "cb")));
        }
        return lines;
    }

    private static List<JacocoModel.Counter> counters(Element parent) throws IOException {
        List<JacocoModel.Counter> counters = new ArrayList<>();
        for (Element counter : children(parent, "counter")) {
            // The type is kept verbatim, as the original does; it is lowercased further downstream.
            counters.add(new JacocoModel.Counter(attribute(counter, "type"), intAttribute(counter, "missed"),
                    intAttribute(counter, "covered")));
        }
        return counters;
    }

    /** The direct child elements of {@code parent} named {@code name}, in document order. */
    private static List<Element> children(Element parent, String name) {
        List<Element> children = new ArrayList<>();
        NodeList nodes = parent.getChildNodes();
        for (int i = 0; i < nodes.getLength(); i++) {
            Node node = nodes.item(i);
            if (node.getNodeType() == Node.ELEMENT_NODE && name.equals(node.getNodeName())) {
                children.add((Element) node);
            }
        }
        return children;
    }

    /** The value of {@code name}, or the empty string when the attribute is absent. */
    private static String attribute(Element element, String name) {
        return element.getAttribute(name);
    }

    /**
     * The value of {@code name} as an {@code int}, or {@code 0} when the attribute is absent or
     * empty. The original tests the raw attribute for truthiness, so an empty value is treated as
     * absent there too, while {@code "0"} is kept.
     */
    private static int intAttribute(Element element, String name) throws IOException {
        String value = element.getAttribute(name);
        if (value.isEmpty()) {
            return 0;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            // The original would silently produce NaN here and poison every percentage computed
            // from it; failing loudly is the only sane option for an int-typed model.
            throw new IOException("Invalid value for the '" + name + "' attribute of <" + element.getNodeName()
                    + ">: " + value, e);
        }
    }

    private static Document readDocument(InputStream in) throws IOException {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(false);
        factory.setValidating(false);
        factory.setExpandEntityReferences(false);
        try {
            factory.setXIncludeAware(false);
        } catch (UnsupportedOperationException e) {
            // Not XInclude aware to begin with.
        }
        // The DOCTYPE itself is allowed - every JaCoCo report has one - but nothing it points at is
        // ever fetched or read.
        setFeature(factory, XMLConstants.FEATURE_SECURE_PROCESSING, true);
        setFeature(factory, LOAD_EXTERNAL_DTD, false);
        setFeature(factory, EXTERNAL_GENERAL_ENTITIES, false);
        setFeature(factory, EXTERNAL_PARAMETER_ENTITIES, false);

        try {
            DocumentBuilder builder = factory.newDocumentBuilder();
            // Belt and braces: should a parser implementation ignore the features above, resolving
            // an external entity still yields nothing instead of hitting the network or the disk.
            builder.setEntityResolver((publicId, systemId) -> new InputSource(new StringReader("")));
            builder.setErrorHandler(STRICT_ERROR_HANDLER);
            return builder.parse(in);
        } catch (ParserConfigurationException | SAXException e) {
            throw new IOException("Unable to parse the JaCoCo report", e);
        }
    }

    private static void setFeature(DocumentBuilderFactory factory, String feature, boolean value) {
        try {
            factory.setFeature(feature, value);
        } catch (ParserConfigurationException e) {
            // Feature unknown to this parser implementation: the entity resolver above still keeps
            // the parse offline.
        }
    }

    /** Fails on errors instead of letting the default handler print them to {@code System.err}. */
    private static final ErrorHandler STRICT_ERROR_HANDLER = new ErrorHandler() {

        @Override
        public void warning(SAXParseException exception) {
            // Ignored, as a warning never invalidates the report.
        }

        @Override
        public void error(SAXParseException exception) throws SAXException {
            throw exception;
        }

        @Override
        public void fatalError(SAXParseException exception) throws SAXException {
            throw exception;
        }
    };
}
