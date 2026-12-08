package org.flowdigger.xir.cli;

import org.flowdigger.xir.Xir1Emitter;
import org.flowdigger.xir.XirParser;
import org.flowdigger.xir.XirProfile;
import org.flowdigger.xir.XirReader;
import org.flowdigger.xir.XirSaxEmitter;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMResult;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.sax.SAXResult;
import javax.xml.transform.sax.SAXSource;
import javax.xml.transform.stream.StreamResult;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

final class DocumentConverter {
    private DocumentConverter() { }

    static void convert(XirCli.Options options) throws Exception {
        Path parent = options.output().getParent();
        if (parent == null) {
            throw new IllegalArgumentException("Output must be a file, not a filesystem root");
        }
        Path temporary = Files.createTempFile(parent, ".xir-sax-", ".tmp");
        try {
            TransformerFactory factory = transformerFactory();
            if (options.xmlInput()) {
                xmlToXir(options, temporary, factory);
            } else {
                xirToXml(options, temporary, factory);
            }
            Files.move(temporary, options.output(), StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static TransformerFactory transformerFactory() throws Exception {
        TransformerFactory factory = TransformerFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");
        return factory;
    }

    private static void xmlToXir(XirCli.Options options, Path output, TransformerFactory factory) throws Exception {
        DocumentBuilderFactory xml = DocumentBuilderFactory.newInstance();
        xml.setNamespaceAware(true);
        xml.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        xml.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        xml.setFeature("http://xml.org/sax/features/external-general-entities", false);
        xml.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        xml.setXIncludeAware(false);
        Document document = xml.newDocumentBuilder().parse(options.input().toFile());
        if (options.strip()) {
            removeIndentation(document.getDocumentElement(), false);
        }
        try (Writer writer = Files.newBufferedWriter(output, StandardCharsets.UTF_8)) {
            XirSaxEmitter handler = new XirSaxEmitter(
                new Xir1Emitter(writer, XirProfile.DOCUMENT, options.beautified(), options.ast()));
            SAXResult result = new SAXResult(handler);
            result.setLexicalHandler(handler);
            factory.newTransformer().transform(new DOMSource(document), result);
        }
    }

    private static void xirToXml(XirCli.Options options, Path output, TransformerFactory factory) throws Exception {
        DOMResult document = new DOMResult();
        try (Reader input = Files.newBufferedReader(options.input(), StandardCharsets.UTF_8)) {
            XirReader reader = new XirReader(XirParser.SyntaxMode.XIR1, options.ast());
            factory.newTransformer().transform(new SAXSource(reader, new InputSource(input)), document);
        }
        Document xml = (Document) document.getNode();
        if (options.beautified()) {
            indent(xml.getDocumentElement(), 0, false);
        }
        var transformer = factory.newTransformer();
        transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
        transformer.setOutputProperty(OutputKeys.INDENT, "no");
        try (Writer writer = Files.newBufferedWriter(output, StandardCharsets.UTF_8)) {
            transformer.transform(new DOMSource(xml), new StreamResult(writer));
        }
    }

    private static boolean preserve(Element element, boolean inherited) {
        String space = element.getAttributeNS(XMLConstants.XML_NS_URI, "space");
        return "preserve".equals(space) || (inherited && !"default".equals(space));
    }

    private static void removeIndentation(Element element, boolean inherited) {
        boolean keep = preserve(element, inherited);
        boolean hasElement = false;
        boolean hasText = false;
        for (Node node = element.getFirstChild(); node != null; node = node.getNextSibling()) {
            hasElement |= node.getNodeType() == Node.ELEMENT_NODE;
            hasText |= node.getNodeType() == Node.CDATA_SECTION_NODE
                || (node.getNodeType() == Node.TEXT_NODE && !xmlWhitespace(node.getNodeValue()));
        }
        for (Node node = element.getFirstChild(); node != null;) {
            Node next = node.getNextSibling();
            if (!keep && hasElement && !hasText && node.getNodeType() == Node.TEXT_NODE
                && xmlWhitespace(node.getNodeValue())) {
                element.removeChild(node);
            } else if (node instanceof Element child) {
                removeIndentation(child, keep);
            }
            node = next;
        }
    }

    private static boolean xmlWhitespace(String value) {
        return value.chars().allMatch(ch -> ch == ' ' || ch == '\t' || ch == '\r' || ch == '\n');
    }

    private static void indent(Element element, int depth, boolean inherited) {
        boolean keep = preserve(element, inherited);
        boolean hasStructure = false;
        boolean hasText = false;
        for (Node node = element.getFirstChild(); node != null; node = node.getNextSibling()) {
            hasStructure |= node.getNodeType() == Node.ELEMENT_NODE || node.getNodeType() == Node.COMMENT_NODE
                || node.getNodeType() == Node.PROCESSING_INSTRUCTION_NODE;
            hasText |= node.getNodeType() == Node.TEXT_NODE || node.getNodeType() == Node.CDATA_SECTION_NODE;
        }
        for (Node node = element.getFirstChild(); node != null;) {
            Node next = node.getNextSibling();
            if (node instanceof Element child) {
                indent(child, depth + 1, keep);
            }
            if (!keep && hasStructure && !hasText) {
                element.insertBefore(element.getOwnerDocument().createTextNode("\n" + "  ".repeat(depth + 1)), node);
            }
            node = next;
        }
        if (!keep && hasStructure && !hasText) {
            element.appendChild(element.getOwnerDocument().createTextNode("\n" + "  ".repeat(depth)));
        }
    }
}
