package org.flowdigger.xir;

import org.junit.Test;

import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class Xir1ParserTest {
    private List<String> parse(String input) throws IOException {
        List<String> events = new ArrayList<>();
        new Xir1Parser().parse(new StringReader(input), receiver(events));
        return events;
    }

    private XirReceiver receiver(List<String> events) {
        return (XirReceiver) Proxy.newProxyInstance(XirReceiver.class.getClassLoader(),
            new Class<?>[] { XirReceiver.class }, (proxy, method, args) -> {
                events.add(method.getName() + (args == null ? "" : Arrays.toString(args)));
                return null;
            });
    }

    @Test
    public void parsesDocumentWithNamespacesAndMixedContent() throws Exception {
        List<String> events = parse("(?xir version=1) (! before) (p:root xmlns:p=urn:p id=A "
            + "\" \" (p:child hello) (?pi \"x=1 y=2\")) (! after)");
        assertTrue(events.contains("namespace[p, urn:p]"));
        assertTrue(events.contains("attribute[XirName[namespaceUri=, localName=id, prefix=], A]"));
        assertTrue(events.contains("text[ ]"));
        assertTrue(events.contains("processingInstruction[pi, x=1 y=2]"));
        assertEquals("startSequence", events.get(0));
        assertEquals("endSequence", events.get(events.size() - 1));
    }

    @Test
    public void parsesXdmMapsArraysAndExplicitDocuments() throws Exception {
        List<String> events = parse("(?xdm) {source=A targets=[B C]} (. (root))");
        assertTrue(events.contains("mapKey[source]"));
        assertTrue(events.contains("atomic[A]"));
        assertTrue(events.contains("startArray"));
        assertEquals(2, events.stream().filter("startArrayMember"::equals).count());
        assertTrue(events.contains("startDocument"));
    }

    @Test
    public void acceptsAdjacentDelimitedValues() throws Exception {
        List<String> events = parse("(?xdm) {a={}b=[]} [(element){}]");
        assertEquals(2, events.stream().filter("mapKey[a]"::equals).count()
            + events.stream().filter("mapKey[b]"::equals).count());
        assertEquals(2, events.stream().filter("startArrayMember"::equals).count());
    }

    @Test
    public void honorsLiteralEscapingAndDoesNotInterpretEntities() throws Exception {
        List<String> events = parse("(root a=Jurgen\\ Hildebrand b=https://x/y?a=1&b=2 "
            + "\"line\\n\" &amp;)");
        assertTrue(events.contains("attribute[XirName[namespaceUri=, localName=a, prefix=], Jurgen Hildebrand]"));
        assertTrue(events.contains("attribute[XirName[namespaceUri=, localName=b, prefix=], https://x/y?a=1&b=2]"));
        assertTrue(events.contains("text[linen]"));
        assertTrue(events.contains("text[&amp;]"));
    }

    @Test
    public void rejectsInvalidInputs() {
        for (String input : List.of("(root) (other)", "(p:root)", "(root a=1 a=2)",
            "(?xdm) {a=1 a=2}", "(root \"unterminated)", "(?xir version=2) (root)",
            "(root) (?xdm)", "(.)", "text", "(?xdm) {a=(?pi x)}",
            "(root xmlns:a=urn:x xmlns:b=urn:x a:id=1 b:id=2)",
            "(root xmlns:xml=urn:invalid)", "(?xir version=1 version=1) (root)")) {
            assertThrows(input, IOException.class, () -> parse(input));
        }
    }

    @Test
    public void preservesNamespaceShadowingAndLiteralCharacters() throws Exception {
        List<String> events = parse("(r xmlns=urn:one xmlns:p=urn:p "
            + "(p:c xmlns:p=urn:two a=\"line one\nline two\" path=a\\\\b))");
        assertTrue(events.contains("startElement[XirName[namespaceUri=urn:one, localName=r, prefix=]]"));
        assertTrue(events.contains("startElement[XirName[namespaceUri=urn:two, localName=c, prefix=p]]"));
        assertTrue(events.contains("attribute[XirName[namespaceUri=, localName=a, prefix=], line one\nline two]"));
        assertTrue(events.contains("attribute[XirName[namespaceUri=, localName=path, prefix=], a\\b]"));
    }

    @Test
    public void reportsSystemIdAndLocationForSyntaxErrors() {
        XirException error = assertThrows(XirException.class,
            () -> new Xir1Parser().parse(new StringReader("(root\n  (child"), receiver(new ArrayList<>()), "sample.xir"));
        assertEquals("sample.xir", error.location().systemId());
        assertEquals(2, error.location().line());
        assertTrue(error.location().column() > 0);
    }

    @Test
    public void emitsElementBeforeReadingWholeDocument() throws Exception {
        String text = "(root (child \"" + "x".repeat(10000) + "\"))";
        class CountingReader extends Reader {
            int position;
            @Override public int read(char[] buffer, int offset, int length) {
                if (position == text.length()) { return -1; }
                buffer[offset] = text.charAt(position++);
                return 1;
            }
            @Override public void close() { }
        }
        CountingReader input = new CountingReader();
        XirReceiver target = (XirReceiver) Proxy.newProxyInstance(XirReceiver.class.getClassLoader(),
            new Class<?>[] { XirReceiver.class }, (proxy, method, args) -> {
                if (method.getName().equals("startElement")) {
                    assertTrue(input.position < text.length());
                }
                return null;
            });
        new Xir1Parser().parse(input, target);
    }
}
