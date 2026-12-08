package org.flowdigger.xir;

import org.junit.Test;
import org.xml.sax.InputSource;
import org.xml.sax.helpers.DefaultHandler;

import javax.xml.parsers.SAXParserFactory;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class Xir1SaxIntegrationTest {
    @Test
    public void defaultReaderUsesXir1AndRejectsLegacy() throws Exception {
        List<String> events = new ArrayList<>();
        XirReader reader = new XirReader();
        reader.setContentHandler(new DefaultHandler() {
            @Override public void startElement(String uri, String local, String qName, org.xml.sax.Attributes attrs) {
                events.add(qName + ":" + attrs.getValue("id"));
            }
        });
        reader.parse(new InputSource(new StringReader("(root id=A)")));
        assertEquals(List.of("root:A"), events);
        assertThrows(IOException.class, () -> reader.parse(new InputSource(new StringReader("(. (root))"))));
    }

    @Test
    public void readerCanOptIntoAstIndentation() throws Exception {
        List<String> text = new ArrayList<>();
        XirReader reader = new XirReader(XirParser.SyntaxMode.XIR1, true);
        reader.setContentHandler(new DefaultHandler() {
            @Override public void characters(char[] ch, int start, int length) {
                text.add(new String(ch, start, length));
            }
        });
        reader.parse(new InputSource(new StringReader("(root\n  (child \" \")\n)")));
        assertEquals(List.of(" "), text);
        assertThrows(IllegalArgumentException.class, () -> new XirReader(XirParser.SyntaxMode.XIR0, true));
    }

    @Test
    public void saxRoundTripPreservesWhitespaceAndPiData() throws Exception {
        String xml = "<?xml version=\"1.0\"?><r xmlns:p=\"urn:p\"> before <p:c id=\"A\"/> after <?pi a=\"b\"?></r>";
        SAXParserFactory factory = SAXParserFactory.newInstance();
        factory.setNamespaceAware(true);
        StringWriter writer = new StringWriter();
        XirSerializer serializer = new XirSerializer(writer);
        var sax = factory.newSAXParser().getXMLReader();
        sax.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        sax.setFeature("http://xml.org/sax/features/external-general-entities", false);
        sax.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        sax.setContentHandler(serializer);
        sax.setProperty("http://xml.org/sax/properties/lexical-handler", serializer);
        sax.parse(new InputSource(new StringReader(xml)));
        String xir = writer.toString();
        assertTrue(xir.startsWith("(r "));
        assertTrue(xir.contains("xmlns:p=urn:p"));
        assertTrue(xir.contains("\" before \""));
        assertTrue(xir.contains("\" after \""));
        List<String> events = new ArrayList<>();
        XirReader reader = new XirReader();
        reader.setContentHandler(new DefaultHandler() {
            @Override public void characters(char[] ch, int start, int length) {
                events.add(new String(ch, start, length));
            }
            @Override public void processingInstruction(String target, String data) {
                events.add(target + ":" + data);
            }
        });
        reader.parse(new InputSource(new StringReader(xir)));
        assertEquals(List.of(" before ", " after ", "pi:a=\"b\""), events);
    }

    @Test
    public void saxRejectsMapsAndSequences() {
        for (String input : List.of("(root {key=value})", "(?xdm) (a) (b)", "(?xdm) [A]")) {
            assertThrows(input, IOException.class,
                () -> new XirParser().parse(new StringReader(input), new DefaultHandler()));
        }
    }

    @Test
    public void directSaxReceiverRejectsMalformedEventOrder() throws Exception {
        XirReceiver out = new XirSaxReceiver(new DefaultHandler(), null);
        out.startSequence();
        out.startDocument();
        assertThrows(IOException.class, out::endElement);
    }

    @Test
    public void saxAdapterRejectsCommentAndPiDataForbiddenByXml() throws Exception {
        assertThrows(IOException.class, () -> emitDocumentNode(
            out -> out.comment("contains--double-hyphen")));
        assertThrows(IOException.class, () -> emitDocumentNode(out -> out.comment("ends-")));
        assertThrows(IOException.class, () -> emitDocumentNode(out -> out.comment("invalid\u0001")));
        assertThrows(IOException.class, () -> emitDocumentNode(
            out -> out.processingInstruction("process", "contains?>terminator")));
        assertThrows(IOException.class, () -> emitDocumentNode(
            out -> out.processingInstruction("process", "invalid\u0001")));
        emitDocumentNode(out -> out.comment("valid \uD83D\uDE00"));
    }

    private void emitDocumentNode(Event event) throws Exception {
        XirReceiver out = new XirSaxReceiver(new DefaultHandler(), null);
        out.startSequence();
        out.startDocument();
        event.emit(out);
    }

    @FunctionalInterface
    private interface Event {
        void emit(XirReceiver receiver) throws IOException;
    }

    @Test
    public void rejectsUnsupportedOrMalformedByteEncodings() {
        XirReader reader = new XirReader();
        InputSource unsupported = new InputSource(new ByteArrayInputStream(new byte[0]));
        unsupported.setEncoding("ISO-8859-1");
        assertThrows(IOException.class, () -> reader.parse(unsupported));
        InputSource invalid = new InputSource(new ByteArrayInputStream(new byte[] { (byte) 0xc3, 0x28 }));
        assertThrows(IOException.class, () -> reader.parse(invalid));
    }

    @Test
    public void preservesDocumentCommentsAndPrefixScopes() throws Exception {
        List<String> events = new ArrayList<>();
        class Handler extends org.xml.sax.ext.DefaultHandler2 {
            @Override public void startPrefixMapping(String prefix, String uri) { events.add("+" + prefix + "=" + uri); }
            @Override public void endPrefixMapping(String prefix) { events.add("-" + prefix); }
            @Override public void startElement(String uri, String local, String qName, org.xml.sax.Attributes attrs) {
                events.add("start:" + uri + ":" + qName);
            }
            @Override public void comment(char[] chars, int start, int length) {
                events.add("comment:" + new String(chars, start, length));
            }
        }
        Handler handler = new Handler();
        XirReader reader = new XirReader();
        reader.setContentHandler(handler);
        reader.setProperty("http://xml.org/sax/properties/lexical-handler", handler);
        reader.parse(new InputSource(new StringReader(
            "(! before) (p:root xmlns:p=urn:one (p:child xmlns:p=urn:two)) (! after)")));
        assertEquals(List.of("comment:before", "+p=urn:one", "start:urn:one:p:root",
            "+p=urn:two", "start:urn:two:p:child", "-p", "-p", "comment:after"), events);
    }
}
