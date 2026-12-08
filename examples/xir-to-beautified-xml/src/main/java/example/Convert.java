package example;

import org.flowdigger.xir.XirParser;
import org.flowdigger.xir.XirReader;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;

import javax.xml.XMLConstants;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMResult;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.sax.SAXSource;
import javax.xml.transform.stream.StreamResult;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public final class Convert {
    public static void main(String[] args) throws Exception {
        Path input = Path.of(args[0]);
        Path output = Path.of(args[1]);
        Files.createDirectories(output.toAbsolutePath().getParent());
        TransformerFactory factory = TransformerFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");
        DOMResult document = new DOMResult();
        try (Reader in = Files.newBufferedReader(input, StandardCharsets.UTF_8)) {
            XirReader reader = new XirReader(XirParser.SyntaxMode.XIR1, true);
            factory.newTransformer().transform(new SAXSource(reader, new InputSource(in)), document);
        }
        org.w3c.dom.Document root = (org.w3c.dom.Document) document.getNode();
        indent(root.getDocumentElement(), 0, false);
        var transformer = factory.newTransformer();
        transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
        transformer.setOutputProperty(OutputKeys.INDENT, "no");
        try (Writer out = Files.newBufferedWriter(output, StandardCharsets.UTF_8)) {
            transformer.transform(new DOMSource(root), new StreamResult(out));
        }
    }

    private static void indent(Element element, int depth, boolean preserve) {
        String space = element.getAttributeNS(XMLConstants.XML_NS_URI, "space");
        boolean keep = "preserve".equals(space) || (preserve && !"default".equals(space));
        boolean hasStructure = false;
        boolean hasText = false;
        for (Node node = element.getFirstChild(); node != null; node = node.getNextSibling()) {
            hasStructure |= node.getNodeType() == Node.ELEMENT_NODE
                    || node.getNodeType() == Node.COMMENT_NODE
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
