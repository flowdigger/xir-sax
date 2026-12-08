package org.flowdigger.xir;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;

import javax.tools.ToolProvider;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMResult;
import javax.xml.transform.sax.SAXSource;
import java.io.StringReader;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class GradleExamplesTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void exampleProgramsProduceExpectedContentAndFormatting() throws Exception {
        for (String name : List.of("xml-to-compact-xir", "xml-to-beautified-xir",
                "xir-to-compact-xml", "xir-to-beautified-xml")) {
            Path project = Path.of("examples", name);
            boolean toXir = name.startsWith("xml-");
            Path output = temporary.newFolder(name).toPath().resolve(toXir ? "output.xir" : "output.xml");
            try (URLClassLoader loader = compile(project)) {
                convert(loader, project.resolve(toXir ? "input.xml" : "input.xir"), output);
                String result = Files.readString(output, StandardCharsets.UTF_8);
                String expected = Files.readString(project.resolve(toXir ? "expected.xir" : "expected.xml"),
                    StandardCharsets.UTF_8).stripTrailing();
                if (toXir) {
                    assertEquals(name, expected, result);
                } else {
                    assertEquals(name, signature(parseXml(expected)), signature(parseXml(result)));
                }
                Document doc = toXir ? parseXir(result) : parseXml(result);
                assertEquals("Café & XIR", doc.getElementsByTagNameNS("urn:books", "title").item(0).getTextContent());
                assertEquals(" ", doc.getElementsByTagNameNS("urn:books", "empty").item(0).getTextContent());
                assertEquals("Read this carefully.",
                    doc.getElementsByTagNameNS("urn:books", "description").item(0).getTextContent());
                assertTrue(result.contains("Example book"));
                assertTrue(result.contains("source curated"));
                if (name.contains("compact")) {
                    assertFalse(name, result.contains("\n"));
                } else {
                    assertTrue(name, result.contains("\n  "));
                }
                Path invalid = output.resolveSibling(toXir ? "bad.xml" : "bad.xir");
                Files.writeString(invalid, toXir ? "<root>" : "(root", StandardCharsets.UTF_8);
                assertThrows(InvocationTargetException.class, () -> convert(loader, invalid, output));
                if (toXir) {
                    Files.writeString(invalid, "<!DOCTYPE r [<!ENTITY x SYSTEM 'file:///etc/passwd'>]><r>&x;</r>",
                        StandardCharsets.UTF_8);
                    assertThrows(InvocationTargetException.class, () -> convert(loader, invalid, output));
                } else {
                    Files.writeString(invalid, "(?xdm) [A B]", StandardCharsets.UTF_8);
                    assertThrows(InvocationTargetException.class, () -> convert(loader, invalid, output));
                }
            }
        }
    }

    @Test
    public void exampleProgramsPreserveMixedContentAndXmlSpace() throws Exception {
        String xml = "<r><a> </a><x xml:space=\"preserve\"> \n <z/> \n </x>"
            + "<m>a <b/> c</m><unicode>\u2003<b/></unicode></r>";
        String xir = "(r (a \" \")(x xml:space=preserve \" \n \"(z)\" \n \")"
            + "(m \"a \"(b)\" c\")(unicode \"\u2003\"(b)))";
        for (String name : List.of("xml-to-compact-xir", "xml-to-beautified-xir",
                "xir-to-compact-xml", "xir-to-beautified-xml")) {
            boolean toXir = name.startsWith("xml-");
            Path dir = temporary.newFolder(name).toPath();
            Path input = dir.resolve("input");
            Path output = dir.resolve("output");
            Files.writeString(input, toXir ? xml : xir, StandardCharsets.UTF_8);
            try (URLClassLoader loader = compile(Path.of("examples", name))) {
                convert(loader, input, output);
                String result = Files.readString(output, StandardCharsets.UTF_8);
                Document doc = toXir ? parseXir(result) : parseXml(result);
                assertEquals(name, " ", doc.getElementsByTagName("a").item(0).getTextContent());
                assertEquals(name, " \n  \n ", doc.getElementsByTagName("x").item(0).getTextContent());
                assertEquals(name, "a  c", doc.getElementsByTagName("m").item(0).getTextContent());
                assertEquals(name, "\u2003", doc.getElementsByTagName("unicode").item(0).getTextContent());
            }
        }
    }

    private URLClassLoader compile(Path project) throws Exception {
        Path classes = temporary.newFolder().toPath();
        String library = Path.of(XirReader.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
        int result = ToolProvider.getSystemJavaCompiler().run(null, null, null, "-classpath", library,
            "-d", classes.toString(), project.resolve("src/main/java/example/Convert.java").toString());
        assertEquals("Failed to compile " + project, 0, result);
        return new URLClassLoader(new URL[] { classes.toUri().toURL() }, XirReader.class.getClassLoader());
    }

    private void convert(ClassLoader loader, Path input, Path output) throws Exception {
        loader.loadClass("example.Convert").getMethod("main", String[].class)
            .invoke(null, (Object) new String[] { input.toString(), output.toString() });
    }

    private Document parseXir(String input) throws Exception {
        DOMResult result = new DOMResult();
        TransformerFactory.newInstance().newTransformer().transform(
            new SAXSource(new XirReader(XirParser.SyntaxMode.XIR1, true), new InputSource(new StringReader(input))),
            result);
        return (Document) result.getNode();
    }

    private Document parseXml(String input) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        return factory.newDocumentBuilder().parse(new InputSource(new StringReader(input)));
    }

    private List<String> signature(Document document) {
        List<String> result = new ArrayList<>();
        appendSignature(document.getDocumentElement(), result);
        return result;
    }

    private void appendSignature(Node node, List<String> result) {
        if (node instanceof Element element) {
            TreeMap<String, String> attributes = new TreeMap<>();
            for (int i = 0; i < element.getAttributes().getLength(); i++) {
                Node attribute = element.getAttributes().item(i);
                if (!XMLConstants.XMLNS_ATTRIBUTE_NS_URI.equals(attribute.getNamespaceURI())) {
                    attributes.put(attribute.getNodeName(), attribute.getNodeValue());
                }
            }
            result.add("start:" + element.getNamespaceURI() + ":" + element.getLocalName() + attributes);
            boolean elementOnly = false;
            boolean meaningfulText = false;
            for (Node child = node.getFirstChild(); child != null; child = child.getNextSibling()) {
                elementOnly |= child.getNodeType() == Node.ELEMENT_NODE;
                meaningfulText |= child.getNodeType() == Node.TEXT_NODE && !child.getNodeValue().isBlank();
            }
            for (Node child = node.getFirstChild(); child != null; child = child.getNextSibling()) {
                if (elementOnly && !meaningfulText && child.getNodeType() == Node.TEXT_NODE
                    && child.getNodeValue().isBlank()) {
                    continue;
                }
                appendSignature(child, result);
            }
            result.add("end:" + element.getLocalName());
        } else if (node.getNodeType() == Node.TEXT_NODE || node.getNodeType() == Node.COMMENT_NODE
            || node.getNodeType() == Node.PROCESSING_INSTRUCTION_NODE) {
            result.add(node.getNodeType() + ":" + node.getNodeName() + ":" + node.getNodeValue());
        }
    }
}
