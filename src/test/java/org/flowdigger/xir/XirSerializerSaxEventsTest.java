package org.flowdigger.xir;

import org.flowdigger.xir.XirSerializer;
import org.junit.Assert;
import org.junit.Test;
import org.xml.sax.helpers.AttributesImpl;
import org.xml.sax.helpers.DefaultHandler;

import java.io.StringReader;
import java.io.StringWriter;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class XirSerializerSaxEventsTest {

    @Test
    public void structuralIndentationIsExplicitAndVisibleToStandardReaders() throws Exception {
        StringWriter writer = new StringWriter();
        XirSerializer serializer = new XirSerializer(writer, XirSerializer.OutputFormat.BEAUTIFIED,
            XirSerializer.SyntaxMode.CANONICAL, XirSerializer.AutoTypingMode.STRICT_STRING, true);
        serializer.startDocument();
        serializer.startElement("", "root", "root", new AttributesImpl());
        serializer.startElement("", "child", "child", new AttributesImpl());
        serializer.characters("value".toCharArray(), 0, 5);
        serializer.endElement("", "child", "child");
        serializer.endElement("", "root", "root");
        serializer.endDocument();

        Assert.assertTrue(writer.toString(), writer.toString().contains("\n"));
        List<String> text = new ArrayList<>();
        new XirParser().parse(new StringReader(writer.toString()), new DefaultHandler() {
            @Override
            public void characters(char[] ch, int start, int length) {
                text.add(new String(ch, start, length));
            }
        });
        Assert.assertTrue(text.toString(), text.stream().anyMatch(String::isBlank));
        Assert.assertTrue(text.toString(), text.contains("value"));
    }

    @Test
    public void structuralIndentationNeedsAnAstAwareConsumerForMixedContent() throws Exception {
        String compact = mixedContent(false);
        String indented = mixedContent(true);
        Assert.assertEquals(events(compact, false), events(indented, true));
        Assert.assertNotEquals(events(compact, false), events(indented, false));
        Assert.assertTrue(indented, indented.contains("\n"));
    }

    private String mixedContent(boolean indent) throws Exception {
        StringWriter writer = new StringWriter();
        XirSerializer serializer = new XirSerializer(writer, XirSerializer.OutputFormat.BEAUTIFIED,
            XirSerializer.SyntaxMode.CANONICAL, XirSerializer.AutoTypingMode.STRICT_STRING, indent);
        serializer.startDocument();
        serializer.startPrefixMapping("n", "urn:test");
        AttributesImpl attrs = new AttributesImpl();
        attrs.addAttribute("http://www.w3.org/XML/1998/namespace", "space", "xml:space", "CDATA", "preserve");
        serializer.startElement("urn:test", "root", "n:root", attrs);
        serializer.characters("before ".toCharArray(), 0, 7);
        serializer.startElement("", "space", "space", new AttributesImpl());
        serializer.characters(" \n ".toCharArray(), 0, 3);
        serializer.endElement("", "space", "space");
        serializer.comment("comment".toCharArray(), 0, 7);
        serializer.processingInstruction("p", "data");
        serializer.characters(" after é".toCharArray(), 0, 8);
        serializer.endElement("urn:test", "root", "n:root");
        serializer.endDocument();
        return writer.toString();
    }

    private List<String> events(String input, boolean astFormatting) throws Exception {
        List<String> result = new ArrayList<>();
        XirReceiver receiver = (XirReceiver) Proxy.newProxyInstance(XirReceiver.class.getClassLoader(),
            new Class<?>[] { XirReceiver.class }, (proxy, method, args) -> {
                result.add(method.getName() + (args == null ? "" : Arrays.toString(args)));
                return null;
            });
        new Xir1Parser(astFormatting).parse(new StringReader(input), receiver);
        return result;
    }

    @Test
    public void serializesFromDirectSaxEventsAndCoversInternalKinds() throws Exception {
        StringWriter writer = new StringWriter();
        XirSerializer serializer = new XirSerializer(
            writer,
            XirSerializer.OutputFormat.BEAUTIFIED,
            XirSerializer.SyntaxMode.XIR0
        );

        serializer.setDocumentLocator(null);
        serializer.startDocument();
        serializer.ignorableWhitespace(new char[]{' '}, 0, 1);
        serializer.startDTD("d", null, null);
        serializer.endDTD();
        serializer.startEntity("e");
        serializer.endEntity("e");
        serializer.startCDATA();
        serializer.endCDATA();
        serializer.skippedEntity("x");

        // Internal XML declaration node through qName-based kind detection.
        AttributesImpl declAttrs = new AttributesImpl();
        declAttrs.addAttribute("", "version", "version", "CDATA", "1.0");
        declAttrs.addAttribute("", "encoding", "encoding", "CDATA", "UTF-8");
        declAttrs.addAttribute("", "standalone", "standalone", "CDATA", "yes");
        serializer.startElement("", "xml-decl", "xdm:xml-decl", declAttrs);
        serializer.endElement("", "xml-decl", "xdm:xml-decl");

        // Internal typed atomic without type attribute hits default xs:string.
        AttributesImpl typedAttrs = new AttributesImpl();
        typedAttrs.addAttribute("", "value", "value", "CDATA", "v");
        typedAttrs.addAttribute("", "quoted", "quoted", "CDATA", "true");
        serializer.startElement("", "typed-atomic", "xdm:typed-atomic", typedAttrs);
        serializer.endElement("", "typed-atomic", "xdm:typed-atomic");

        // Internal map with one entry/literal.
        serializer.startElement("", "map", "xdm:map", new AttributesImpl());
        AttributesImpl entryAttrs = new AttributesImpl();
        entryAttrs.addAttribute("", "key", "key", "CDATA", "k");
        serializer.startElement("", "entry", "xdm:entry", entryAttrs);
        AttributesImpl literalAttrs = new AttributesImpl();
        literalAttrs.addAttribute("", "value", "value", "CDATA", "42");
        literalAttrs.addAttribute("", "quoted", "quoted", "CDATA", "false");
        serializer.startElement("", "literal", "xdm:literal", literalAttrs);
        serializer.endElement("", "literal", "xdm:literal");
        serializer.endElement("", "entry", "xdm:entry");
        serializer.endElement("", "map", "xdm:map");

        // Internal array with one literal item.
        serializer.startElement("", "array", "xdm:array", new AttributesImpl());
        serializer.startElement("", "item", "xdm:item", new AttributesImpl());
        AttributesImpl arrayLiteralAttrs = new AttributesImpl();
        arrayLiteralAttrs.addAttribute("", "value", "value", "CDATA", "A");
        arrayLiteralAttrs.addAttribute("", "quoted", "quoted", "CDATA", "true");
        serializer.startElement("", "literal", "xdm:literal", arrayLiteralAttrs);
        serializer.endElement("", "literal", "xdm:literal");
        serializer.endElement("", "item", "xdm:item");
        serializer.endElement("", "array", "xdm:array");

        // Regular element with namespace mapping and mixed node kinds.
        serializer.startPrefixMapping("m", "urn:math");
        AttributesImpl attrs = new AttributesImpl();
        attrs.addAttribute("", "id", "id", "CDATA", "b1");
        serializer.startElement("urn:math", "book", "m:book", attrs);
        serializer.characters("".toCharArray(), 0, 0);
        serializer.characters("text".toCharArray(), 0, 4);
        serializer.comment("inside".toCharArray(), 0, 6);
        serializer.processingInstruction("p", "k=\"v\"");
        serializer.endElement("urn:math", "book", "m:book");

        serializer.comment("top".toCharArray(), 0, 3);
        serializer.processingInstruction("pi", "broken-data");

        serializer.endDocument();

        String out = writer.toString();
        Assert.assertTrue(out.contains("{version \"1.0\" encoding \"UTF-8\" standalone \"yes\"}"));
        Assert.assertTrue(out.contains("(xs:string v)"));
        Assert.assertTrue(out.contains("{"));
        Assert.assertTrue(out.contains("["));
        Assert.assertTrue(out.contains("(m:book"));
        Assert.assertTrue(out.contains("(! \"inside\")"));
        Assert.assertTrue(out.contains("(?p {k \"v\"})"));
        Assert.assertTrue(out.contains("(?pi {data \"broken-data\"})"));
    }
}
