package org.flowdigger.xir;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Validates event nesting while forwarding events to another receiver.
 * Instances validate exactly one outer sequence.
 */
public final class XirEventValidator implements XirReceiver {
    private static final String XML_URI = "http://www.w3.org/XML/1998/namespace";
    private static final String XMLNS_URI = "http://www.w3.org/2000/xmlns/";
    private enum Kind { SEQUENCE, DOCUMENT, ELEMENT, MAP, MAP_VALUE, ARRAY, MEMBER }

    private static final class Frame {
        private final Kind kind;
        private final Set<String> names = new HashSet<>();
        private final Set<String> namespaces = new HashSet<>();
        private final Map<String, String> scope = new HashMap<>();
        private final List<XirName> attributes = new ArrayList<>();
        private XirName name;
        private int items;
        private boolean contentStarted;
        private boolean awaitingValue;
        private boolean valueStarted;

        private Frame(Kind kind) {
            this.kind = kind;
        }
    }

    private final XirReceiver receiver;
    private final Deque<Frame> stack = new ArrayDeque<>();
    private boolean started;
    private boolean ended;

    /**
     * Wraps a receiver with structural event validation.
     * @param receiver destination for validated events
     */
    public XirEventValidator(XirReceiver receiver) {
        this.receiver = Objects.requireNonNull(receiver, "receiver");
    }

    private IOException error(String message) {
        return new IOException("Invalid XIR event stream: " + message);
    }

    private Frame current(Kind kind) throws IOException {
        Frame frame = stack.peek();
        if (frame == null || frame.kind != kind) {
            throw error("expected " + kind);
        }
        return frame;
    }

    private void item(Kind kind) throws IOException {
        Frame parent = stack.peek();
        if (parent == null) {
            throw error("item outside sequence");
        }
        switch (parent.kind) {
            case SEQUENCE, MAP_VALUE, MEMBER -> parent.items++;
            case DOCUMENT -> {
                if (kind != Kind.ELEMENT) {
                    throw error("document may only contain an element, comments and processing instructions");
                }
                if (++parent.items > 1) {
                    throw error("document has more than one element");
                }
            }
            case ELEMENT -> {
                closeStart(parent);
                parent.contentStarted = true;
                parent.items++;
            }
            default -> throw error("item not allowed directly inside " + parent.kind);
        }
    }

    private void closeStart(Frame frame) throws IOException {
        if (frame.contentStarted) { return; }
        checkName(frame.name, frame.scope, false);
        for (XirName name : frame.attributes) {
            checkName(name, frame.scope, true);
        }
    }

    private void checkName(XirName name, Map<String, String> scope, boolean attribute) throws IOException {
        if (!XirNames.part(name.localName())
            || (!name.prefix().isEmpty() && !XirNames.part(name.prefix()))
            || name.prefix().equals("xmlns")
            || (attribute && name.prefix().isEmpty() && name.localName().equals("xmlns"))) {
            throw error("invalid name " + name.qualifiedName());
        }
        String expected = attribute && name.prefix().isEmpty() ? "" : scope.getOrDefault(name.prefix(), "");
        if (!expected.equals(name.namespaceUri()) || (!name.prefix().isEmpty() && expected.isEmpty())) {
            throw error("unbound or inconsistent namespace for " + name.qualifiedName());
        }
    }

    private void misc() throws IOException {
        Frame parent = stack.peek();
        if (parent == null) {
            throw error("node outside sequence");
        }
        if (parent.kind == Kind.DOCUMENT) {
            return;
        }
        item(null);
    }

    @Override public void startSequence() throws IOException {
        if (started || ended || !stack.isEmpty()) {
            throw error("only one outer sequence is allowed");
        }
        started = true;
        stack.push(new Frame(Kind.SEQUENCE));
        receiver.startSequence();
    }

    @Override public void endSequence() throws IOException {
        current(Kind.SEQUENCE);
        stack.pop();
        ended = true;
        receiver.endSequence();
    }

    @Override public void startDocument() throws IOException {
        Frame parent = stack.peek();
        if (parent == null || (parent.kind != Kind.SEQUENCE && parent.kind != Kind.MAP_VALUE && parent.kind != Kind.MEMBER)) {
            throw error("document node not allowed here");
        }
        item(Kind.DOCUMENT);
        stack.push(new Frame(Kind.DOCUMENT));
        receiver.startDocument();
    }

    @Override public void endDocument() throws IOException {
        Frame frame = current(Kind.DOCUMENT);
        if (frame.items != 1) {
            throw error("document must contain exactly one element");
        }
        stack.pop();
        receiver.endDocument();
    }

    @Override public void startElement(XirName name) throws IOException {
        Objects.requireNonNull(name, "name");
        item(Kind.ELEMENT);
        Frame frame = new Frame(Kind.ELEMENT);
        frame.name = name;
        for (Frame ancestor : stack) {
            if (ancestor.kind == Kind.ELEMENT) {
                frame.scope.putAll(ancestor.scope);
                break;
            }
        }
        frame.scope.putIfAbsent("xml", XML_URI);
        stack.push(frame);
        receiver.startElement(name);
    }

    @Override public void namespace(String prefix, String uri) throws IOException {
        Objects.requireNonNull(prefix, "prefix");
        Objects.requireNonNull(uri, "uri");
        Frame frame = current(Kind.ELEMENT);
        if (frame.contentStarted || !frame.namespaces.add(prefix)) {
            throw error("namespace after content or duplicate namespace prefix");
        }
        if ((!prefix.isEmpty() && !XirNames.part(prefix))
            || prefix.equals("xmlns") || (prefix.equals("xml") != uri.equals(XML_URI))
            || uri.equals(XMLNS_URI) || (!prefix.isEmpty() && uri.isEmpty())) {
            throw error("invalid namespace binding");
        }
        frame.scope.put(prefix, uri);
        receiver.namespace(prefix, uri);
    }

    @Override public void attribute(XirName name, String value) throws IOException {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(value, "value");
        Frame frame = current(Kind.ELEMENT);
        if (frame.contentStarted || !frame.names.add(name.namespaceUri() + "\u0000" + name.localName())) {
            throw error("attribute after content or duplicate expanded attribute name");
        }
        frame.attributes.add(name);
        receiver.attribute(name, value);
    }

    @Override public void text(String value) throws IOException {
        Objects.requireNonNull(value, "value");
        Frame frame = current(Kind.ELEMENT);
        closeStart(frame);
        frame.contentStarted = true;
        receiver.text(value);
    }

    @Override public void endElement() throws IOException {
        closeStart(current(Kind.ELEMENT));
        stack.pop();
        receiver.endElement();
    }

    @Override public void comment(String value) throws IOException {
        Objects.requireNonNull(value, "value");
        misc();
        receiver.comment(value);
    }

    @Override public void processingInstruction(String target, String data) throws IOException {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(data, "data");
        if (!XirNames.qualified(target) || target.equalsIgnoreCase("xml")
            || target.equals("xir") || target.equals("xdm")) {
            throw error("invalid or reserved processing instruction target");
        }
        misc();
        receiver.processingInstruction(target, data);
    }

    @Override public void atomic(String value) throws IOException {
        Objects.requireNonNull(value, "value");
        Frame parent = stack.peek();
        if (parent != null && (parent.kind == Kind.ELEMENT || parent.kind == Kind.DOCUMENT)) {
            throw error("atomic value not allowed as XML node content");
        }
        item(null);
        receiver.atomic(value);
    }

    @Override public void startMap() throws IOException {
        item(Kind.MAP);
        stack.push(new Frame(Kind.MAP));
        receiver.startMap();
    }

    @Override public void mapKey(String key) throws IOException {
        Objects.requireNonNull(key, "key");
        Frame frame = current(Kind.MAP);
        if (frame.awaitingValue || !frame.names.add(key)) {
            throw error("duplicate map key or missing map value");
        }
        frame.awaitingValue = true;
        frame.valueStarted = false;
        receiver.mapKey(key);
    }

    @Override public void startMapValue() throws IOException {
        Frame frame = current(Kind.MAP);
        if (!frame.awaitingValue || frame.valueStarted) {
            throw error("map value requires exactly one preceding key");
        }
        frame.valueStarted = true;
        stack.push(new Frame(Kind.MAP_VALUE));
        receiver.startMapValue();
    }

    @Override public void endMapValue() throws IOException {
        current(Kind.MAP_VALUE);
        stack.pop();
        Frame map = current(Kind.MAP);
        map.awaitingValue = false;
        receiver.endMapValue();
    }

    @Override public void endMap() throws IOException {
        Frame frame = current(Kind.MAP);
        if (frame.awaitingValue) {
            throw error("map key has no value");
        }
        stack.pop();
        receiver.endMap();
    }

    @Override public void startArray() throws IOException {
        item(Kind.ARRAY);
        stack.push(new Frame(Kind.ARRAY));
        receiver.startArray();
    }

    @Override public void startArrayMember() throws IOException {
        current(Kind.ARRAY);
        stack.push(new Frame(Kind.MEMBER));
        receiver.startArrayMember();
    }

    @Override public void endArrayMember() throws IOException {
        current(Kind.MEMBER);
        stack.pop();
        receiver.endArrayMember();
    }

    @Override public void endArray() throws IOException {
        current(Kind.ARRAY);
        stack.pop();
        receiver.endArray();
    }
}
