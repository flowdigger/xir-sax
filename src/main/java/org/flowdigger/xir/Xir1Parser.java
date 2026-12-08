package org.flowdigger.xir;

import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Incrementally parses the XIR 1 document and XDM sequence profiles.
 * The parser does not close the supplied reader.
 */
public final class Xir1Parser {
    private static final String XML_URI = "http://www.w3.org/XML/1998/namespace";
    private static final String XMLNS_URI = "http://www.w3.org/2000/xmlns/";

    private record Association(String name, String value) { }
    private record Head(String value, boolean association) { }

    private Cursor input;
    private XirReceiver out;
    private final boolean astFormatting;

    /** Creates an incremental XIR 1 parser. */
    public Xir1Parser() { this(false); }

    /**
     * Creates a parser with optional AST structural indentation handling.
     * @param astFormatting whether line breaks between structural items are formatting
     */
    public Xir1Parser(boolean astFormatting) { this.astFormatting = astFormatting; }

    /**
     * Parses a single serialization, delivering one outer sequence to the receiver.
     * Parser instances are not thread-safe.
     * @param reader source text
     * @param receiver destination for events
     * @throws IOException for malformed input or receiver failure
     */
    public void parse(Reader reader, XirReceiver receiver) throws IOException {
        parse(reader, receiver, null);
    }

    /**
     * Parses a serialization with an optional source identifier for diagnostics.
     * @param reader source text
     * @param receiver destination for events
     * @param systemId source identifier, or null
     * @throws IOException for malformed input or receiver failure
     */
    public void parse(Reader reader, XirReceiver receiver, String systemId) throws IOException {
        input = new Cursor(reader, systemId);
        out = new XirEventValidator(receiver);
        out.startSequence();
        input.skipSpace();
        String first = readTopHead();
        if ("?xir".equals(first)) {
            declaration();
            input.skipSpace();
            first = readTopHead();
        }
        boolean xdm = "?xdm".equals(first);
        if (xdm) {
            input.skipSpace();
            input.expect(')');
            input.skipSpace();
            first = readTopHead();
        } else {
            out.startDocument();
        }

        int elements = 0;
        Map<String, String> namespaces = new HashMap<>();
        namespaces.put("xml", XML_URI);
        while (first != null) {
            if (!xdm && !first.startsWith("?") && !"!".equals(first)) {
                if (".".equals(first) || first.isEmpty() || ++elements > 1) {
                    throw input.error("Document profile requires exactly one element");
                }
            }
            if (first.isEmpty()) {
                value(false, namespaces);
            } else {
                construct(first, namespaces, xdm);
            }
            input.skipSpace();
            first = readTopHead();
        }
        if (!xdm) {
            if (elements != 1) {
                throw input.error("Document profile requires exactly one element");
            }
            out.endDocument();
        }
        out.endSequence();
    }

    private String readTopHead() throws IOException {
        if (input.peek() == -1) {
            return null;
        }
        if (input.peek() != '(') {
            return "";
        }
        input.next();
        return input.constructHead();
    }

    private void declaration() throws IOException {
        Map<String, String> fields = new HashMap<>();
        input.requireSpace();
        while (true) {
            input.skipSpace();
            if (input.peek() == ')') {
                input.next();
                break;
            }
            String name = input.nameToken();
            input.expect('=');
            String value = input.scalar();
            if ((!name.equals("version") && !name.equals("encoding"))
                || fields.putIfAbsent(name, value) != null) {
                throw input.error("Invalid or duplicate XIR declaration attribute");
            }
            if (input.peek() != ')' && !input.skipSpace()) {
                throw input.error("Declaration attributes must be separated by whitespace");
            }
        }
        if (!"1".equals(fields.get("version"))) {
            throw input.error("XIR declaration requires version=1");
        }
        if (fields.containsKey("encoding") && !"UTF-8".equalsIgnoreCase(fields.get("encoding"))) {
            throw input.error("Only UTF-8 encoding is supported");
        }
    }

    private void construct(String head, Map<String, String> scope, boolean xdm) throws IOException {
        if (head.equals("!")) {
            out.comment(input.commentData());
        } else if (head.startsWith("?")) {
            String target = head.substring(1);
            if (target.equals("xir") || target.equals("xdm") || !XirNames.xmlName(target)
                || target.equalsIgnoreCase("xml")) {
                throw input.error("Invalid or misplaced processing instruction");
            }
            out.processingInstruction(target, input.processingInstructionData());
        } else if (head.equals(".")) {
            if (!xdm) {
                throw input.error("Explicit document node requires XDM profile");
            }
            out.startDocument();
            int roots = 0;
            while (true) {
                input.skipSpace();
                if (input.peek() == ')') {
                    input.next();
                    break;
                }
                input.expect('(');
                String child = input.constructHead();
                if (!child.equals("!") && !child.startsWith("?")) {
                    if (child.equals(".") || ++roots > 1) {
                        throw input.error("Document node requires exactly one element");
                    }
                }
                construct(child, scope, false);
            }
            if (roots != 1) {
                throw input.error("Document node requires exactly one element");
            }
            out.endDocument();
        } else {
            element(head, scope);
        }
    }

    private void element(String name, Map<String, String> parentScope) throws IOException {
        if (!validName(name)) {
            throw input.error("Invalid element name: " + name);
        }
        String openingIndent = input.lastOpeningIndent();
        Map<String, String> scope = new HashMap<>(parentScope);
        List<Association> attributes = new ArrayList<>();
        List<Association> bindings = new ArrayList<>();
        Set<String> declared = new HashSet<>();
        boolean emitted = false;
        boolean contentStarted = false;
        boolean previousQuoted = false;
        while (true) {
            String whitespace = input.readWhitespace();
            boolean structuralWhitespace = astFormatting && (whitespace.indexOf('\n') >= 0
                || whitespace.indexOf('\r') >= 0);
            boolean startsAtLineStart = false;
            int next = input.peek();
            if (next == -1) {
                throw input.error("Unclosed element");
            }
            if (!contentStarted && next != ')' && !whitespace.isEmpty()
                    && input.elementAssociationAhead()) {
                Head token = input.elementToken();
                String field = token.value();
                if (!validName(field)) {
                    throw input.error("Invalid association name: " + field);
                }
                String value = input.scalar();
                if (field.equals("xmlns") || field.startsWith("xmlns:")) {
                    String prefix = field.equals("xmlns") ? "" : field.substring(6);
                    if (!declared.add(prefix) || prefix.equals("xmlns")
                        || (prefix.equals("xml") != value.equals(XML_URI))
                        || value.equals(XMLNS_URI) || (!prefix.isEmpty() && value.isEmpty())) {
                        throw input.error("Invalid namespace binding: " + field);
                    }
                    scope.put(prefix, value);
                    bindings.add(new Association(prefix, value));
                } else {
                    attributes.add(new Association(field, value));
                }
                continue;
            }

            if (!contentStarted && next == ')') {
                int separatorLength = headerSeparatorLength(whitespace);
                if (whitespace.length() > separatorLength) {
                    contentStarted = true;
                    startsAtLineStart = isLineBreak(whitespace.charAt(0));
                    whitespace = whitespace.substring(separatorLength);
                } else {
                    input.next();
                    if (!emitted) {
                        emitStart(name, scope, bindings, attributes);
                    }
                    out.endElement();
                    return;
                }
            } else if (!contentStarted) {
                if (whitespace.isEmpty()) {
                    throw input.error("Element parts must be separated by whitespace");
                }
                contentStarted = true;
                int separatorLength = headerSeparatorLength(whitespace);
                startsAtLineStart = isLineBreak(whitespace.charAt(0));
                whitespace = whitespace.substring(separatorLength);
            }

            if (structuralWhitespace && (next == ')' || next == '(' || next == '{' || next == '[')) {
                whitespace = "";
            }
            if (next == ')') {
                if (!emitted) {
                    emitStart(name, scope, bindings, attributes);
                    emitted = true;
                }
                if (!whitespace.isEmpty() && !previousQuoted) {
                    String text = input.dedent(whitespace, openingIndent, startsAtLineStart);
                    if (!text.isEmpty()) {
                        out.text(text);
                    }
                }
                input.next();
                out.endElement();
                return;
            }
            if (!emitted) {
                emitStart(name, scope, bindings, attributes);
                emitted = true;
            }
            if (next == '"' || next == '\'') {
                out.text(input.scalar());
                previousQuoted = true;
            } else if (next == '(' || next == '{' || next == '[') {
                if (!whitespace.isEmpty() && !previousQuoted) {
                    out.text(input.dedent(whitespace, openingIndent, startsAtLineStart));
                }
                value(true, scope);
                previousQuoted = false;
            } else {
                String text = previousQuoted ? ""
                    : input.dedent(whitespace, openingIndent, startsAtLineStart);
                text += input.elementText(openingIndent);
                if (!text.isEmpty()) {
                    out.text(text);
                }
                previousQuoted = false;
            }
        }
    }

    private static int headerSeparatorLength(String whitespace) {
        return whitespace.startsWith("\r\n") ? 2 : 1;
    }

    private static boolean isLineBreak(char ch) {
        return ch == '\r' || ch == '\n';
    }

    private void emitStart(String name, Map<String, String> scope, List<Association> bindings,
                           List<Association> attributes) throws IOException {
        XirName expanded = expand(name, scope, false);
        List<XirName> names = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Association attr : attributes) {
            XirName attrName = expand(attr.name(), scope, true);
            if (!seen.add(attrName.namespaceUri() + "\u0000" + attrName.localName())) {
                throw input.error("Duplicate expanded attribute name");
            }
            names.add(attrName);
        }
        out.startElement(expanded);
        for (Association binding : bindings) {
            out.namespace(binding.name(), binding.value());
        }
        for (int i = 0; i < attributes.size(); i++) {
            out.attribute(names.get(i), attributes.get(i).value());
        }
    }

    private XirName expand(String name, Map<String, String> scope, boolean attribute) throws IOException {
        int colon = name.indexOf(':');
        String prefix = colon < 0 ? "" : name.substring(0, colon);
        String local = colon < 0 ? name : name.substring(colon + 1);
        String uri = prefix.isEmpty() && attribute ? "" : scope.getOrDefault(prefix, "");
        if (!prefix.isEmpty() && uri.isEmpty()) {
            throw input.error("Unbound namespace prefix: " + prefix);
        }
        return new XirName(uri, local, prefix);
    }

    private void value(boolean text, Map<String, String> scope) throws IOException {
        switch (input.peek()) {
            case '(' -> {
                input.next();
                String head = input.constructHead();
                if (!text && (head.startsWith("?") || head.equals("!") || head.equals("."))) {
                    throw input.error("Map and array values require an element, map, array or scalar");
                }
                construct(head, scope, false);
            }
            case '{' -> map(scope);
            case '[' -> array(scope);
            case -1 -> throw input.error("Expected value");
            default -> {
                String value = input.scalar();
                if (text) {
                    out.text(value);
                } else {
                    out.atomic(value);
                }
            }
        }
    }

    private void map(Map<String, String> scope) throws IOException {
        input.expect('{');
        out.startMap();
        Set<String> keys = new HashSet<>();
        while (true) {
            input.skipSpace();
            if (input.peek() == '}') {
                input.next();
                out.endMap();
                return;
            }
            String key = input.nameToken();
            if (!validName(key) || !keys.add(key)) {
                throw input.error("Invalid or duplicate map key");
            }
            input.expect('=');
            out.mapKey(key);
            out.startMapValue();
            value(false, scope);
            out.endMapValue();
        }
    }

    private void array(Map<String, String> scope) throws IOException {
        input.expect('[');
        out.startArray();
        while (true) {
            input.skipSpace();
            if (input.peek() == ']') {
                input.next();
                out.endArray();
                return;
            }
            out.startArrayMember();
            value(false, scope);
            out.endArrayMember();
        }
    }

    private static boolean validName(String name) {
        return XirNames.qualified(name);
    }

    private static final class Cursor {
        private final Reader reader;
        private final String systemId;
        private final List<Integer> lookahead = new ArrayList<>();
        private int lookaheadPosition;
        private int line = 1;
        private int column = 1;
        private boolean previousCarriageReturn;
        private final StringBuilder lineIndent = new StringBuilder();
        private boolean lineContainsOnlyWhitespace = true;
        private String lastOpeningIndent = "";

        private Cursor(Reader reader, String systemId) { this.reader = reader; this.systemId = systemId; }
        private int peek() throws IOException {
            return peek(0);
        }
        private int peek(int distance) throws IOException {
            int position = lookaheadPosition + distance;
            while (lookahead.size() <= position) {
                int next = lookahead.isEmpty() || lookahead.get(lookahead.size() - 1) != -1
                    ? reader.read() : -1;
                lookahead.add(next);
            }
            return lookahead.get(position);
        }
        private int next() throws IOException {
            int value = peek();
            lookaheadPosition++;
            if (lookaheadPosition == lookahead.size()) {
                lookahead.clear();
                lookaheadPosition = 0;
            } else if (lookaheadPosition >= 1024 && lookaheadPosition * 2 >= lookahead.size()) {
                lookahead.subList(0, lookaheadPosition).clear();
                lookaheadPosition = 0;
            }
            if (value == '(') {
                lastOpeningIndent = lineContainsOnlyWhitespace ? lineIndent.toString() : "";
            }
            if (value == '\r') {
                line++;
                column = 1;
                previousCarriageReturn = true;
                lineIndent.setLength(0);
                lineContainsOnlyWhitespace = true;
            } else if (value == '\n') {
                if (!previousCarriageReturn) { line++; }
                column = 1;
                previousCarriageReturn = false;
                lineIndent.setLength(0);
                lineContainsOnlyWhitespace = true;
            } else if (value != -1) {
                column++;
                previousCarriageReturn = false;
                if (lineContainsOnlyWhitespace && Character.isWhitespace(value)) {
                    lineIndent.append((char) value);
                } else {
                    lineContainsOnlyWhitespace = false;
                }
            }
            return value;
        }
        private String lastOpeningIndent() { return lastOpeningIndent; }
        private XirException error(String message) {
            return new XirException(message, new XirLocation(systemId, line, column));
        }
        private void expect(char value) throws IOException {
            if (peek() != value) { throw error("Expected '" + value + "'"); }
            next();
        }
        private boolean skipSpace() throws IOException {
            boolean seen = false;
            while (peek() != -1 && Character.isWhitespace(peek())) { seen = true; next(); }
            return seen;
        }
        private String readWhitespace() throws IOException {
            StringBuilder result = new StringBuilder();
            while (peek() != -1 && Character.isWhitespace(peek())) {
                result.append((char) next());
            }
            return result.toString();
        }
        private boolean elementAssociationAhead() throws IOException {
            StringBuilder name = new StringBuilder();
            for (int distance = 0; ; distance++) {
                int ch = peek(distance);
                if (ch == '=') { return validName(name.toString()); }
                if (ch == -1 || Character.isWhitespace(ch) || "(){}[]\"'".indexOf(ch) >= 0
                        || ch == '\\') {
                    return false;
                }
                name.append((char) ch);
            }
        }
        private String elementText(String openingIndent) throws IOException {
            StringBuilder value = new StringBuilder();
            while (true) {
                if (atLineStart() && !openingIndent.isEmpty() && startsWith(openingIndent)) {
                    for (int i = 0; i < openingIndent.length(); i++) { next(); }
                    continue;
                }
                int ch = peek();
                if (ch == -1 || ch == ')' || ch == '(' || ch == '{' || ch == '[') {
                    break;
                }
                if (ch == '"' || ch == '\'' && (value.isEmpty()
                        || Character.isWhitespace(value.charAt(value.length() - 1)))) {
                    while (!value.isEmpty() && Character.isWhitespace(value.charAt(value.length() - 1))) {
                        value.setLength(value.length() - 1);
                    }
                    break;
                }
                next();
                if (ch == '\\') {
                    if (peek() == -1) { throw error("Trailing escape"); }
                    value.append((char) next());
                } else {
                    value.append((char) ch);
                }
            }
            return value.toString();
        }
        private boolean atLineStart() {
            return lineContainsOnlyWhitespace && lineIndent.isEmpty();
        }
        private boolean startsWith(String value) throws IOException {
            for (int i = 0; i < value.length(); i++) {
                if (peek(i) != value.charAt(i)) { return false; }
            }
            return true;
        }
        private String dedent(String value, String openingIndent, boolean startsAtLineStart) {
            if (openingIndent.isEmpty()) { return value; }
            StringBuilder result = new StringBuilder(value.length());
            boolean lineStart = startsAtLineStart;
            for (int i = 0; i < value.length();) {
                if (lineStart && value.startsWith(openingIndent, i)) {
                    i += openingIndent.length();
                }
                if (i == value.length()) { break; }
                char ch = value.charAt(i++);
                result.append(ch);
                lineStart = ch == '\r' || ch == '\n';
            }
            return result.toString();
        }
        private void requireSpace() throws IOException {
            if (!skipSpace()) { throw error("Expected whitespace"); }
        }
        private String constructHead() throws IOException {
            if (peek() == '!') {
                next();
                return "!";
            }
            return head();
        }
        private String head() throws IOException {
            StringBuilder result = new StringBuilder();
            while (peek() != -1 && !Character.isWhitespace(peek()) && peek() != ')') {
                result.append((char) next());
            }
            if (result.isEmpty()) { throw error("Expected construct head"); }
            return result.toString();
        }
        private String nameToken() throws IOException {
            StringBuilder result = new StringBuilder();
            while (peek() != -1 && peek() != '=' && !Character.isWhitespace(peek())
                && "(){}[]\"".indexOf(peek()) < 0) {
                result.append((char) next());
            }
            if (result.isEmpty()) { throw error("Expected name"); }
            return result.toString();
        }
        private Head elementToken() throws IOException {
            StringBuilder value = new StringBuilder();
            boolean escaped = false;
            while (peek() != -1 && !Character.isWhitespace(peek()) && "(){}[]\"".indexOf(peek()) < 0) {
                int ch = next();
                if (ch == '\\') {
                    if (peek() == -1) { throw error("Trailing escape"); }
                    escaped = true;
                    value.append((char) next());
                } else if (ch == '=' && !escaped && validName(value.toString())) {
                    return new Head(value.toString(), true);
                } else {
                    value.append((char) ch);
                }
            }
            if (value.isEmpty()) { throw error("Expected scalar"); }
            return new Head(value.toString(), false);
        }
        private String scalar() throws IOException {
            StringBuilder value = new StringBuilder();
            int quote = peek();
            if (quote == '"' || quote == '\'') {
                next();
                while (peek() != quote) {
                    if (peek() == -1) { throw error("Unterminated quoted string"); }
                    int ch = next();
                    if (ch == '\\') {
                        if (peek() == -1) { throw error("Trailing escape"); }
                        ch = next();
                    }
                    value.append((char) ch);
                }
                next();
                return value.toString();
            }
            while (peek() != -1 && !Character.isWhitespace(peek()) && "(){}[]\"".indexOf(peek()) < 0) {
                int ch = next();
                if (ch == '\\') {
                    if (peek() == -1) { throw error("Trailing escape"); }
                    ch = next();
                }
                value.append((char) ch);
            }
            if (value.isEmpty()) { throw error("Expected scalar"); }
            return value.toString();
        }
        private String commentData() throws IOException {
            if (peek() == ')') {
                next();
                return "";
            }
            if (Character.isWhitespace(peek())) { next(); }
            return characterData("comment");
        }
        private String processingInstructionData() throws IOException {
            if (peek() == ')') {
                next();
                return "";
            }
            if (!Character.isWhitespace(peek())) { throw error("Expected whitespace before PI data"); }
            next();
            return characterData("processing instruction");
        }
        private String characterData(String kind) throws IOException {
            StringBuilder value = new StringBuilder();
            while (true) {
                int ch = peek();
                if (ch == -1) { throw error("Unclosed " + kind); }
                if (ch == ')') {
                    next();
                    return value.toString();
                }
                if (ch == '(') { throw error("Unescaped '(' in " + kind + " data"); }
                next();
                if (ch == '\\') {
                    if (peek() == -1) { throw error("Trailing escape in " + kind + " data"); }
                    ch = next();
                }
                value.append((char) ch);
            }
        }
    }
}
