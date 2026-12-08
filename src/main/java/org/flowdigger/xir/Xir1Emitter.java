package org.flowdigger.xir;

import java.io.IOException;
import java.io.Writer;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Writes a validated XIR Events stream in XIR 1 syntax. The selected profile
 * determines the document boundary before any values are written.
 */
public final class Xir1Emitter implements XirReceiver {
    private final XirReceiver validator;

    /**
     * Creates an emitter. The caller retains ownership of the writer.
     * @param writer output destination
     * @param profile document or XDM sequence output
     */
    public Xir1Emitter(Writer writer, XirProfile profile) {
        this(writer, profile, false);
    }

    /**
     * Creates an emitter with optional indentation for readability.
     * @param writer output destination
     * @param profile document or XDM sequence output
     * @param beautified whether to put element content on indented lines
     */
    public Xir1Emitter(Writer writer, XirProfile profile, boolean beautified) {
        this(writer, profile, beautified, false);
    }

    /**
     * Creates an emitter with optional AST-oriented structural formatting.
     * AST formatting requires the corresponding parser mode to ignore indentation.
     * @param writer output destination
     * @param profile document or XDM sequence output
     * @param beautified whether to indent structural content
     * @param astFormatting whether to use AST-oriented formatting
     */
    public Xir1Emitter(Writer writer, XirProfile profile, boolean beautified, boolean astFormatting) {
        validator = new XirEventValidator(new Sink(
            Objects.requireNonNull(writer, "writer"), Objects.requireNonNull(profile, "profile"), beautified,
            astFormatting));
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
        private enum Kind { SEQUENCE, DOCUMENT, ELEMENT, MAP, MAP_VALUE, ARRAY, MEMBER }
        private record Attribute(XirName name, String value) { }
        private static final class Frame {
            private final Kind kind;
            private int count;
            private final Map<String, String> namespaces = new TreeMap<>();
            private final List<Attribute> attributes = new ArrayList<>();
            private final StringBuilder pendingText = new StringBuilder();
            private boolean startFlushed;
            private boolean contentStarted;
            private boolean pendingTextPresent;
            private Frame(Kind kind) { this.kind = kind; }
        }
        private final Writer writer;
        private final XirProfile profile;
        private final boolean beautified;
        private final boolean astFormatting;
        private final Deque<Frame> stack = new ArrayDeque<>();

        private Sink(Writer writer, XirProfile profile, boolean beautified, boolean astFormatting) {
            this.writer = writer;
            this.profile = profile;
            this.beautified = beautified;
            this.astFormatting = astFormatting;
        }

        private void item() throws IOException {
            Frame parent = stack.peek();
            if (parent == null) { throw new IOException("Missing sequence"); }
            if (parent.kind == Kind.ELEMENT) {
                flushStart(parent);
                flushText(parent, false);
                if (astFormatting && beautified) {
                    parent.contentStarted = true;
                    writer.write("\n" + "  ".repeat((int) stack.stream().filter(f -> f.kind == Kind.ELEMENT).count()));
                } else {
                    beginElementContent(parent);
                }
                parent.count++;
                return;
            }
            if (parent.kind == Kind.SEQUENCE) {
                if (profile == XirProfile.DOCUMENT) {
                    throw new IOException("Document profile requires a document node");
                }

                writer.write('\n');
            } else if (parent.kind == Kind.ELEMENT || parent.kind == Kind.DOCUMENT
                || parent.kind == Kind.ARRAY) {
                if (parent.kind != Kind.DOCUMENT || parent.count > 0) {
                    if (beautified && parent.kind != Kind.ARRAY) {
                        writer.write("\n" + "  ".repeat((int) stack.stream().filter(f -> f.kind == Kind.ELEMENT).count()));
                    } else {
                        writer.write(' ');
                    }
                }
            } else if (parent.kind == Kind.MAP_VALUE || parent.kind == Kind.MEMBER) {
                if (parent.count != 0) {
                    throw new IOException("XIR 1 requires exactly one value per map value or array member");
                }
            } else {
                throw new IOException("Unexpected item in " + parent.kind);
            }
            parent.count++;
        }

        private void beginElementContent(Frame frame) throws IOException {
            if (!frame.contentStarted) {
                writer.write(' ');
                frame.contentStarted = true;
            }
        }

        private void flushText(Frame frame, boolean leaf) throws IOException {
            if (!frame.pendingTextPresent) { return; }
            flushStart(frame);
            beginElementContent(frame);
            String value = frame.pendingText.toString();
            writer.write(astFormatting && leaf && frame.count == 0 && bareText(value) ? value : quoted(value));
            frame.pendingText.setLength(0);
            frame.pendingTextPresent = false;
        }

        private static boolean bareText(String value) {
            return !value.isEmpty() && value.chars().allMatch(ch -> !Character.isWhitespace(ch)
                && "(){}[]\"'\\=".indexOf(ch) < 0);
        }

        private void flushStart(Frame frame) throws IOException {
            if (frame.startFlushed) { return; }
            for (Map.Entry<String, String> binding : frame.namespaces.entrySet()) {
                writer.write(" xmlns" + (binding.getKey().isEmpty() ? "" : ":" + binding.getKey())
                    + "=" + scalar(binding.getValue()));
            }
            for (Attribute attribute : frame.attributes) {
                writer.write(" " + attribute.name().qualifiedName() + "=" + scalar(attribute.value()));
            }
            frame.startFlushed = true;
        }

        private static String scalar(String value) {
            if (!value.isEmpty() && value.charAt(0) != '\'' && value.chars().allMatch(ch -> !Character.isWhitespace(ch)
                && "(){}[]\"\\".indexOf(ch) < 0)) {
                return value;
            }
            return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
        }

        private static String quoted(String value) {
            return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
        }

        private static String nodeData(String value) {
            return value.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)");
        }

        @Override public void startSequence() throws IOException {
            stack.push(new Frame(Kind.SEQUENCE));
            if (profile == XirProfile.XDM) { writer.write("(?xdm)"); }
        }
        @Override public void endSequence() throws IOException {
            Frame frame = stack.pop();
            if (profile == XirProfile.DOCUMENT && frame.count != 1) {
                throw new IOException("Document profile requires one document node");
            }
            writer.flush();
        }
        @Override public void startDocument() throws IOException {
            Frame parent = stack.peek();
            if (profile == XirProfile.DOCUMENT) {
                if (parent.kind != Kind.SEQUENCE || parent.count++ != 0) {
                    throw new IOException("Document profile requires one document node");
                }
            } else {
                if (parent.kind != Kind.SEQUENCE) {
                    throw new IOException("XIR 1 document nodes are supported only as sequence items");
                }
                item();
                writer.write("(. ");
            }
            stack.push(new Frame(Kind.DOCUMENT));
        }
        @Override public void endDocument() throws IOException {
            stack.pop();
            if (profile == XirProfile.XDM) { writer.write(')'); }
        }
        @Override public void startElement(XirName name) throws IOException {
            item();
            writer.write("(" + name.qualifiedName());
            stack.push(new Frame(Kind.ELEMENT));
        }
        @Override public void namespace(String prefix, String uri) throws IOException {
            stack.peek().namespaces.put(prefix, uri);
        }
        @Override public void attribute(XirName name, String value) throws IOException {
            stack.peek().attributes.add(new Attribute(name, value));
        }
        @Override public void text(String value) throws IOException {
            stack.peek().pendingText.append(value);
            stack.peek().pendingTextPresent = true;
        }
        @Override public void endElement() throws IOException {
            Frame frame = stack.peek();
            flushText(frame, true);
            flushStart(frame);
            stack.pop();
            if (astFormatting && beautified && frame.count > 0) {
                writer.write("\n" + "  ".repeat((int) stack.stream().filter(f -> f.kind == Kind.ELEMENT).count()));
            }
            writer.write(')');
        }
        @Override public void comment(String value) throws IOException {
            rejectNodeValue();
            item();
            writer.write("(!" + (value.isEmpty() || !Character.isWhitespace(value.charAt(0)) ? "" : " ")
                + nodeData(value) + ")");
        }
        @Override public void processingInstruction(String target, String data) throws IOException {
            rejectNodeValue();
            item();
            writer.write("(?" + target + (data.isEmpty() ? "" : " " + nodeData(data)) + ")");
        }
        @Override public void atomic(String value) throws IOException { item(); writer.write(scalar(value)); }
        @Override public void startMap() throws IOException { item(); writer.write('{'); stack.push(new Frame(Kind.MAP)); }
        @Override public void mapKey(String key) throws IOException {
            if (!XirNames.qualified(key)) {
                throw new IOException("Map key cannot be represented in XIR 1: " + key);
            }
            Frame map = stack.peek();
            if (map.count++ > 0) { writer.write(' '); }
            writer.write(key + "=");
        }
        @Override public void startMapValue() { stack.push(new Frame(Kind.MAP_VALUE)); }
        @Override public void endMapValue() throws IOException {
            if (stack.pop().count != 1) { throw new IOException("XIR 1 map value requires one item"); }
        }
        @Override public void endMap() throws IOException { stack.pop(); writer.write('}'); }
        @Override public void startArray() throws IOException { item(); writer.write('['); stack.push(new Frame(Kind.ARRAY)); }
        @Override public void startArrayMember() throws IOException {
            Frame array = stack.peek();
            if (array.count++ > 0) { writer.write(' '); }
            stack.push(new Frame(Kind.MEMBER));
        }
        @Override public void endArrayMember() throws IOException {
            if (stack.pop().count != 1) { throw new IOException("XIR 1 array member requires one item"); }
        }
        @Override public void endArray() throws IOException { stack.pop(); writer.write(']'); }

        private void rejectNodeValue() throws IOException {
            Kind parent = stack.peek().kind;
            if (parent == Kind.MAP_VALUE || parent == Kind.MEMBER) {
                throw new IOException("XIR 1 map and array values cannot contain this node kind");
            }
        }
    }
}
