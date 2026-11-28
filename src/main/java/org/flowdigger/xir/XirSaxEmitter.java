package org.flowdigger.xir;

import org.xml.sax.Attributes;
import org.xml.sax.SAXException;
import org.xml.sax.ext.DefaultHandler2;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Converts SAX document events into XIR Events without interpreting XML vocabularies. */
public final class XirSaxEmitter extends DefaultHandler2 {
    private record Namespace(String prefix, String uri) { }
    @FunctionalInterface private interface Action { void run() throws IOException; }

    private final XirReceiver out;
    private final List<Namespace> pendingNamespaces = new ArrayList<>();
    private int depth;

    /**
     * Creates an adapter that forwards one SAX document to the receiver.
     * @param receiver destination for events
     */
    public XirSaxEmitter(XirReceiver receiver) {
        out = Objects.requireNonNull(receiver, "receiver");
    }

    private void emit(Action action) throws SAXException {
        try { action.run(); } catch (IOException e) { throw new SAXException("XIR event failed", e); }
    }

    private XirName name(String uri, String localName, String qName) throws SAXException {
        String namespace = uri == null ? "" : uri;
        String lexical = qName == null ? "" : qName;
        String local = localName == null ? "" : localName;
        if (lexical.isEmpty()) {
            if (!namespace.isEmpty()) {
                throw new SAXException("A qualified name is required for namespaced SAX nodes");
            }
            lexical = local;
        }
        int colon = lexical.indexOf(':');
        String prefix = colon < 0 ? "" : lexical.substring(0, colon);
        if (local.isEmpty()) { local = colon < 0 ? lexical : lexical.substring(colon + 1); }
        return new XirName(namespace, local, prefix);
    }

    @Override public void startDocument() throws SAXException {
        depth = 0;
        pendingNamespaces.clear();
        emit(out::startSequence);
        emit(out::startDocument);
    }
    @Override public void endDocument() throws SAXException {
        emit(out::endDocument);
        emit(out::endSequence);
    }
    @Override public void startPrefixMapping(String prefix, String uri) {
        pendingNamespaces.add(new Namespace(prefix == null ? "" : prefix, uri == null ? "" : uri));
    }
    @Override public void startElement(String uri, String localName, String qName, Attributes attributes) throws SAXException {
        XirName element = name(uri, localName, qName);
        emit(() -> out.startElement(element));
        for (Namespace namespace : pendingNamespaces) {
            emit(() -> out.namespace(namespace.prefix(), namespace.uri()));
        }
        pendingNamespaces.clear();
        for (int i = 0; i < attributes.getLength(); i++) {
            if ("http://www.w3.org/2000/xmlns/".equals(attributes.getURI(i))) { continue; }
            XirName attr = name(attributes.getURI(i), attributes.getLocalName(i), attributes.getQName(i));
            String value = attributes.getValue(i);
            emit(() -> out.attribute(attr, value));
        }
        depth++;
    }
    @Override public void endElement(String uri, String localName, String qName) throws SAXException {
        emit(out::endElement);
        depth--;
    }
    @Override public void characters(char[] ch, int start, int length) throws SAXException {
        if (length == 0) { return; }
        String value = new String(ch, start, length);
        if (depth == 0) {
            if (!value.isBlank()) { throw new SAXException("Text outside document element"); }
            return;
        }
        emit(() -> out.text(value));
    }
    @Override public void ignorableWhitespace(char[] ch, int start, int length) throws SAXException {
        characters(ch, start, length);
    }
    @Override public void processingInstruction(String target, String data) throws SAXException {
        emit(() -> out.processingInstruction(target, data == null ? "" : data));
    }
    @Override public void comment(char[] ch, int start, int length) throws SAXException {
        String value = new String(ch, start, length);
        emit(() -> out.comment(value));
    }
    @Override public void skippedEntity(String name) throws SAXException {
        throw new SAXException("Skipped entity cannot be represented losslessly: " + name);
    }
}
