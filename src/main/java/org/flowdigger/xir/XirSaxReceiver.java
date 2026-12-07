package org.flowdigger.xir;

import org.xml.sax.ContentHandler;
import org.xml.sax.SAXException;
import org.xml.sax.ext.LexicalHandler;
import org.xml.sax.helpers.AttributesImpl;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;

/**
 * Projects a single document event sequence onto SAX without synthetic nodes.
 * Maps, arrays, atomics and other non-document shapes are rejected.
 */
public final class XirSaxReceiver implements XirReceiver {
    private final XirReceiver validator;

    /**
     * Creates a SAX adapter.
     * @param handler destination for document events
     * @param lexical optional destination for comments
     */
    public XirSaxReceiver(ContentHandler handler, LexicalHandler lexical) {
        validator = new XirEventValidator(new Sink(handler, lexical));
    }

    @Override public void startSequence() throws IOException { validator.startSequence(); }
    @Override public void endSequence() throws IOException { validator.endSequence(); }
    @Override public void startDocument() throws IOException { validator.startDocument(); }
    @Override public void endDocument() throws IOException { validator.endDocument(); }
    @Override public void startElement(XirName name) throws IOException { validator.startElement(name); }
    @Override public void namespace(String prefix, String uri) throws IOException { validator.namespace(prefix, uri); }
    @Override public void attribute(XirName name, String value) throws IOException { validator.attribute(name, value); }
    @Override public void text(String value) throws IOException { validator.text(value); }
    @Override public void endElement() throws IOException { validator.endElement(); }
    @Override public void comment(String value) throws IOException { validator.comment(value); }
    @Override public void processingInstruction(String target, String data) throws IOException {
        validator.processingInstruction(target, data);
    }
    @Override public void atomic(String value) throws IOException { validator.atomic(value); }
    @Override public void startMap() throws IOException { validator.startMap(); }
    @Override public void mapKey(String key) throws IOException { validator.mapKey(key); }
    @Override public void startMapValue() throws IOException { validator.startMapValue(); }
    @Override public void endMapValue() throws IOException { validator.endMapValue(); }
    @Override public void endMap() throws IOException { validator.endMap(); }
    @Override public void startArray() throws IOException { validator.startArray(); }
    @Override public void startArrayMember() throws IOException { validator.startArrayMember(); }
    @Override public void endArrayMember() throws IOException { validator.endArrayMember(); }
    @Override public void endArray() throws IOException { validator.endArray(); }

    private static final class Sink implements XirReceiver {
        private static final class Element {
            private final XirName name;
            private final AttributesImpl attributes = new AttributesImpl();
            private final List<String> prefixes = new ArrayList<>();
            private boolean started;
            private Element(XirName name) { this.name = name; }
        }

        @FunctionalInterface
        private interface SaxAction { void run() throws SAXException; }

        private final ContentHandler handler;
        private final LexicalHandler lexical;
        private final Deque<Element> elements = new ArrayDeque<>();
        private boolean document;
        private boolean sawDocument;

        private Sink(ContentHandler handler, LexicalHandler lexical) {
            this.handler = Objects.requireNonNull(handler, "handler");
            this.lexical = lexical;
        }

        private void call(SaxAction action) throws IOException {
            try { action.run(); } catch (SAXException e) { throw new IOException("SAX handler failed", e); }
        }

        private void flush() throws IOException {
            Element element = elements.peek();
            if (element != null && !element.started) {
                call(() -> handler.startElement(element.name.namespaceUri(), element.name.localName(),
                    element.name.qualifiedName(), element.attributes));
                element.started = true;
            }
        }

        private IOException unsupported() {
            return new IOException("XIR value cannot be represented losslessly as a SAX document");
        }

        @Override public void startSequence() { }
        @Override public void endSequence() throws IOException { if (!sawDocument || document) { throw unsupported(); } }
        @Override public void startDocument() throws IOException {
            if (sawDocument || document) { throw unsupported(); }
            sawDocument = true;
            document = true;
            call(handler::startDocument);
        }
        @Override public void endDocument() throws IOException {
            if (!document || !elements.isEmpty()) { throw unsupported(); }
            call(handler::endDocument);
            document = false;
        }
        @Override public void startElement(XirName name) throws IOException {
            if (!document) { throw unsupported(); }
            flush();
            elements.push(new Element(name));
        }
        @Override public void namespace(String prefix, String uri) throws IOException {
            Element element = elements.peek();
            if (element == null || element.started) { throw unsupported(); }
            element.prefixes.add(prefix);
            call(() -> handler.startPrefixMapping(prefix, uri));
        }
        @Override public void attribute(XirName name, String value) throws IOException {
            Element element = elements.peek();
            if (element == null || element.started) { throw unsupported(); }
            element.attributes.addAttribute(name.namespaceUri(), name.localName(), name.qualifiedName(), "CDATA", value);
        }
        @Override public void text(String value) throws IOException {
            if (!document || elements.isEmpty()) { throw unsupported(); }
            flush();
            char[] chars = value.toCharArray();
            call(() -> handler.characters(chars, 0, chars.length));
        }
        @Override public void endElement() throws IOException {
            flush();
            Element element = elements.pop();
            call(() -> handler.endElement(element.name.namespaceUri(), element.name.localName(), element.name.qualifiedName()));
            for (int i = element.prefixes.size() - 1; i >= 0; i--) {
                String prefix = element.prefixes.get(i);
                call(() -> handler.endPrefixMapping(prefix));
            }
        }
        @Override public void comment(String value) throws IOException {
            if (!document) { throw unsupported(); }
            if (value.contains("--") || value.endsWith("-") || !isXmlCharacterData(value)) {
                throw new IOException("Comment data cannot be represented in XML");
            }
            flush();
            if (lexical != null) {
                char[] chars = value.toCharArray();
                call(() -> lexical.comment(chars, 0, chars.length));
            }
        }
        @Override public void processingInstruction(String target, String data) throws IOException {
            if (!document) { throw unsupported(); }
            if (data.contains("?>") || !isXmlCharacterData(data)) {
                throw new IOException("Processing-instruction data cannot be represented in XML");
            }
            flush();
            call(() -> handler.processingInstruction(target, data));
        }
        private static boolean isXmlCharacterData(String value) {
            return value.codePoints().allMatch(ch -> ch == 0x9 || ch == 0xA || ch == 0xD
                || (ch >= 0x20 && ch <= 0xD7FF) || (ch >= 0xE000 && ch <= 0xFFFD)
                || (ch >= 0x10000 && ch <= 0x10FFFF));
        }
        @Override public void atomic(String value) throws IOException { throw unsupported(); }
        @Override public void startMap() throws IOException { throw unsupported(); }
        @Override public void mapKey(String key) throws IOException { throw unsupported(); }
        @Override public void startMapValue() throws IOException { throw unsupported(); }
        @Override public void endMapValue() throws IOException { throw unsupported(); }
        @Override public void endMap() throws IOException { throw unsupported(); }
        @Override public void startArray() throws IOException { throw unsupported(); }
        @Override public void startArrayMember() throws IOException { throw unsupported(); }
        @Override public void endArrayMember() throws IOException { throw unsupported(); }
        @Override public void endArray() throws IOException { throw unsupported(); }
    }
}
