package org.flowdigger.xir;

import org.junit.Test;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class Xir1EmitterTest {
    private List<String> events(String input) throws Exception {
        return events(input, false);
    }

    private List<String> events(String input, boolean astFormatting) throws Exception {
        List<String> events = new ArrayList<>();
        XirReceiver receiver = (XirReceiver) Proxy.newProxyInstance(XirReceiver.class.getClassLoader(),
            new Class<?>[] { XirReceiver.class }, (proxy, method, args) -> {
                events.add(method.getName() + (args == null ? "" : Arrays.toString(args)));
                return null;
            });
        new Xir1Parser(astFormatting).parse(new StringReader(input), receiver);
        return events;
    }

    @Test
    public void astFormattingRoundTripsStructuralAndSignificantText() throws Exception {
        List<String> inputs = List.of(
            "(ast (r name=parameter (t type=ID v_start)(t type=IN IN)))",
            "(root (empty \"\")(space \" \")(newline \"line1\nline2\")(cr \"a\rb\")"
                + "(equals \"a=b\")(paren \"(\")(quote \"\\\"\")(slash \"\\\\\")(unicode \"é\"))",
            "(root \"before \"(child text)\" after\")",
            "(root (child) {a=one} [A B] (! hi) (?p data))"
        );
        for (boolean beautified : List.of(false, true)) {
            for (String input : inputs) {
                StringWriter output = new StringWriter();
                new Xir1Parser().parse(new StringReader(input),
                    new Xir1Emitter(output, XirProfile.DOCUMENT, beautified, true));
                assertEquals(input, events(input), events(output.toString(), true));
                if (!beautified && !input.contains("\n") && !input.contains("\r")) {
                    assertFalse(output.toString().contains("\n"));
                }
            }
        }
        StringWriter output = new StringWriter();
        new Xir1Parser().parse(new StringReader(inputs.get(0)),
            new Xir1Emitter(output, XirProfile.DOCUMENT, true, true));
        assertEquals("(ast\n  (r name=parameter\n    (t type=ID v_start)\n    (t type=IN IN)\n  )\n)",
            output.toString());
        assertFalse(events(output.toString()).equals(events(output.toString(), true)));
    }

    @Test
    public void roundTripsDocumentAndXdmValues() throws Exception {
        for (String input : List.of("(root id=A \" \" (child x) (?pi \"x=1 y=2\"))",
            "(?xdm) {source=A targets=[B C]} (. (root))",
            "(?xdm) (?process)",
            "(?xdm) (!a--b) (! tail-) (?process ?>) (!  leading) (?process  leading) "
                + "(!a\\(b\\)c\\\\d) (?process x\\(y\\)z\\\\)")) {
            StringWriter output = new StringWriter();
            XirProfile profile = input.startsWith("(?xdm)") ? XirProfile.XDM : XirProfile.DOCUMENT;
            new Xir1Parser().parse(new StringReader(input), new Xir1Emitter(output, profile));
            assertEquals(events(input), events(output.toString()));
            if (profile == XirProfile.DOCUMENT) {
                assertFalse(output.toString().startsWith("(."));
            }
        }
    }

    @Test
    public void rejectsUnsupportedMemberSequences() throws Exception {
        XirReceiver out = new Xir1Emitter(new StringWriter(), XirProfile.XDM);
        out.startSequence();
        out.startArray();
        out.startArrayMember();
        out.atomic("A");
        assertThrows(IOException.class, () -> out.atomic("B"));
    }

    @Test
    public void emitsEmptyXdmSequence() throws Exception {
        StringWriter writer = new StringWriter();
        XirReceiver out = new Xir1Emitter(writer, XirProfile.XDM);
        out.startSequence();
        out.endSequence();
        assertEquals("(?xdm)", writer.toString());
        assertTrue(events(writer.toString()).contains("endSequence"));
    }

    @Test
    public void sortsNamespaceBindingsAndRejectsUnboundNames() throws Exception {
        StringWriter writer = new StringWriter();
        XirReceiver out = new Xir1Emitter(writer, XirProfile.DOCUMENT);
        out.startSequence();
        out.startDocument();
        out.startElement(new XirName("urn:z", "root", "z"));
        out.namespace("z", "urn:z");
        out.namespace("a", "urn:a");
        out.endElement();
        out.endDocument();
        out.endSequence();
        assertEquals("(z:root xmlns:a=urn:a xmlns:z=urn:z)", writer.toString());

        XirReceiver invalid = new Xir1Emitter(new StringWriter(), XirProfile.DOCUMENT);
        invalid.startSequence();
        invalid.startDocument();
        invalid.startElement(new XirName("urn:missing", "root", "p"));
        assertThrows(IOException.class, invalid::endElement);
    }

    @Test
    public void roundTripsTrickyStringValues() throws Exception {
        List<String> values = List.of("", " ", "a=b", "https://x/y?a=1&b=2", "\\n", "'leading", "don't",
            "a\\b", "a)b", "x[y]", "a\"b", "line1\nline2", "é", "a:b");
        for (String value : values) {
            StringWriter writer = new StringWriter();
            XirReceiver out = new Xir1Emitter(writer, XirProfile.DOCUMENT);
            out.startSequence();
            out.startDocument();
            out.startElement(new XirName("", "root", ""));
            out.attribute(new XirName("", "value", ""), value);
            out.text(value);
            out.endElement();
            out.endDocument();
            out.endSequence();
            List<String> parsed = events(writer.toString());
            assertTrue(value, parsed.contains("text[" + value + "]"));
            assertTrue(value, parsed.contains("attribute[XirName[namespaceUri=, localName=value, prefix=], " + value + "]"));
        }
    }

    @Test
    public void roundTripsWhitespacePreservingElementText() throws Exception {
        List<String> inputs = List.of(
            "(root two  spaces)",
            "(root end spaces  )",
            "(root  start space)",
            "(root one\ntwo\nthree)",
            "      (root one\n      two\n      three)",
            "      (root\n      one\n      two)",
            "      (root id=1\n      one)",
            "(root one (bold two) three)",
            "(root one\\(two\\)three)",
            "(root \"one \" (bold \"two\") \" three\")",
            "(root \"one \"(bold \"two\")\" three\")"
        );
        for (boolean beautified : List.of(false, true)) {
            for (String input : inputs) {
                StringWriter output = new StringWriter();
                new Xir1Parser().parse(new StringReader(input),
                    new Xir1Emitter(output, XirProfile.DOCUMENT, beautified));
                assertEquals(input, events(input), events(output.toString()));
                if (input.equals("(root one (bold two) three)")) {
                    assertEquals("(root \"one \"(bold \"two\")\" three\")", output.toString());
                }
            }
        }
    }

    @Test
    public void coalescesAdjacentTextCallbacksWithoutAddingSpaces() throws Exception {
        StringWriter writer = new StringWriter();
        XirReceiver out = new Xir1Emitter(writer, XirProfile.DOCUMENT);
        out.startSequence();
        out.startDocument();
        out.startElement(new XirName("", "root", ""));
        out.text("one");
        out.text("two");
        out.endElement();
        out.endDocument();
        out.endSequence();
        assertEquals("(root \"onetwo\")", writer.toString());
    }
}
