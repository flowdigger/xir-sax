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
import static org.junit.Assert.assertFalse;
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

    private List<String> textValues(String input) throws IOException {
        return parse(input).stream().filter(event -> event.startsWith("text["))
            .map(event -> event.substring(5, event.length() - 1)).toList();
    }

    @Test
    public void parsesDocumentWithNamespacesAndMixedContent() throws Exception {
        List<String> events = parse("(?xir version=1) (! before) (p:root xmlns:p=urn:p id=A "
            + "\" \" (p:child hello) (?pi x=1 y=2)) (! after)");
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
    public void preservesElementTextWhitespaceAndQuotedBoundaries() throws Exception {
        assertEquals(List.of("text content data"), textValues("(root text content data)"));
        assertEquals(List.of("text content data"), textValues("(root \"text content data\")"));
        assertEquals("textcontentdata", String.join("", textValues("(root \"text\" \"content\" \"data\")")));
        assertEquals("onetwo", String.join("", textValues("(root one \"two\")")));
        assertEquals("onetwo", String.join("", textValues("(root \"one\" two)")));
        assertEquals(parse("(root bare=c double=\"c\" single='c' apostrophe=don't)"),
            parse("(root bare='c' double=c single=\"c\" apostrophe=don't)"));
        assertEquals(parse("(?xdm) c"), parse("(?xdm) \"c\""));
        assertEquals(parse("(?xdm) c"), parse("(?xdm) 'c'"));
        assertEquals(List.of("two  spaces"), textValues("(root two  spaces)"));
        assertEquals(List.of("end spaces  "), textValues("(root end spaces  )"));
        assertEquals(List.of("  "), textValues("(root   )"));
        assertEquals(List.of(" start space"), textValues("(root  start space)"));
        assertEquals(List.of("one\ntwo\nthree"), textValues("(root one\ntwo\nthree)"));
        assertEquals(List.of("one\ntwo\nthree"),
            textValues("      (root one\n      two\n      three)"));
        assertEquals(List.of("one\ntwo\n  three"),
            textValues("    (root one\n    two\n      three)"));
        assertEquals(List.of("one\ntwo"),
            textValues("      (root\n      one\n      two)"));
        assertTrue(textValues("      (root\n      )").isEmpty());
        assertEquals(List.of("one"),
            textValues("      (root id=1\n      one)"));
        assertEquals(List.of("one\r\ntwo"),
            textValues("      (root\r\n      one\r\n      two)"));
        assertEquals(List.of("line\n      spaces"),
            textValues("      (root \"line\n      spaces\")"));
        assertEquals(List.of("don't"), textValues("(root don't)"));
        assertEquals(List.of("one(two)three"), textValues("(root one\\(two\\)three)"));
        List<String> mixed = parse("(root one (bold two) three)");
        assertTrue(mixed.contains("text[one ]"));
        assertTrue(mixed.contains("text[ three]"));
        assertEquals(List.of("one ", "two", " three"),
            textValues("(root \"one \"(bold \"two\")\" three\")"));
        assertEquals(List.of("one ", "two", " three"),
            textValues("(root \"one \" (bold \"two\") \" three\")"));
    }

    @Test
    public void astModeIgnoresStructuralIndentationButPreservesQuotedWhitespace() throws Exception {
        String input = "(root\n  (child \" \")\n  (child \"line1\nline2\")\n)";
        List<String> events = new ArrayList<>();
        new Xir1Parser(true).parse(new StringReader(input), receiver(events));
        assertEquals(List.of("text[ ]", "text[line1\nline2]"),
            events.stream().filter(event -> event.startsWith("text[")).toList());
        assertFalse(parse(input).equals(events));
    }

    @Test
    public void astModeIgnoresCarriageReturnIndentation() throws Exception {
        List<String> events = new ArrayList<>();
        new Xir1Parser(true).parse(new StringReader("(root\r  (child \"value\")\r)"), receiver(events));
        assertEquals(List.of("text[value]"),
            events.stream().filter(event -> event.startsWith("text[")).toList());
    }

    @Test
    public void parsesOpaqueCommentAndProcessingInstructionBodies() throws Exception {
        List<String> events = parse("(?xdm) (!) (!this is a comment) (! this is a comment) "
            + "(!  leading) (!this is a \\(comment\\) ) (!this is a \"comment\") "
            + "(?process) (?process a=b) (?process ab) (?process \\(ab\\)) "
            + "(?process  leading) (?process \"quoted\" and spaces)");
        assertTrue(events.contains("comment[]"));
        assertTrue(events.contains("comment[this is a comment]"));
        assertTrue(events.contains("comment[ leading]"));
        assertTrue(events.contains("comment[this is a (comment) ]"));
        assertTrue(events.contains("comment[this is a \"comment\"]"));
        assertTrue(events.contains("processingInstruction[process, ]"));
        assertTrue(events.contains("processingInstruction[process, a=b]"));
        assertTrue(events.contains("processingInstruction[process, (ab)]"));
        assertTrue(events.contains("processingInstruction[process,  leading]"));
        assertTrue(events.contains("processingInstruction[process, \"quoted\" and spaces]"));
    }

    @Test
    public void acceptsXmlNameProcessingInstructionTargets() throws Exception {
        List<String> events = parse("(?xdm) (?:target) (?a:b:c)");
        assertTrue(events.contains("processingInstruction[:target, ]"));
        assertTrue(events.contains("processingInstruction[a:b:c, ]"));
        assertTrue(XirNames.xmlName("a\u0301"));
        assertTrue(XirNames.xmlName("a\u00B7b"));
        assertFalse(XirNames.xmlName(""));
        assertFalse(XirNames.xmlName("1target"));
        assertFalse(XirNames.xmlName("a!"));
    }

    @Test
    public void rejectsInvalidInputs() {
        for (String input : List.of("(root) (other)", "(p:root)", "(root a=1 a=2)",
            "(?xdm) {a=1 a=2}", "(root \"unterminated)", "(?xir version=2) (root)",
            "(root) (?xdm)", "(.)", "text", "(?xdm) {a=(?pi x)}",
            "(root xmlns:a=urn:x xmlns:b=urn:x a:id=1 b:id=2)",
            "(root xmlns:xml=urn:invalid)", "(?xir version=1 version=1) (root)",
            "(?xdm) (! unescaped ( parenthesis)", "(?xdm) (?process unescaped ( parenthesis)",
            "(?xdm) (! unclosed", "(?xdm) (?process unclosed",
            "(?xdm) (! trailing\\", "(?xdm) (?process trailing\\",
            "(root trailing\\", "(?xdm) (?xml forbidden)")) {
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
