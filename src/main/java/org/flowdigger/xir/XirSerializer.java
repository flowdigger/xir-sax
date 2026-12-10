package org.flowdigger.xir;

import org.xml.sax.Attributes;
import org.xml.sax.ContentHandler;
import org.xml.sax.Locator;
import org.xml.sax.SAXException;
import org.xml.sax.ext.LexicalHandler;

import java.io.IOException;
import java.io.Writer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * SAX content handler that writes bracket-based S-expression representation.
 */
public final class XirSerializer implements ContentHandler, LexicalHandler {
    private static final String XPATH_FUNCTIONS_NS = "http://www.w3.org/2005/xpath-functions";
    private final Writer writer;
    private final Deque<NodeFrame> stack = new ArrayDeque<>();
    private final List<NamespaceDecl> pendingNamespaceDeclarations = new ArrayList<>();
    private final List<DocNode> documentNodes = new ArrayList<>();
    private final OutputFormat format;
    private final SyntaxMode syntaxMode;
    private final AutoTypingMode autoTypingMode;
    private final XirSaxEmitter xir1;

    /**
     * Rendering mode for serialized S-expression output.
     */
    public enum OutputFormat {
        /** Compact single-line output with minimal whitespace. */
        COMPACT,
        /** Indented multi-line output for readability. */
        BEAUTIFIED
    }

    /**
     * Syntax compatibility mode.
     */
    public enum SyntaxMode {
        /** Keep legacy syntax: comments as (# ...), PI as key="value" pairs, bracket blocks for attrs/namespaces. */
        LEGACY,
        /** Emit the former canonical XIR 0 syntax. */
        XIR0,
        /** Emit canonical XIR 1 document syntax. */
        CANONICAL
    }

    /**
     * Controls how XML fn:string values are rendered when converted to XIR tokens.
     */
    public enum AutoTypingMode {
        /** Preserve fn:string lexical booleans/numbers as quoted strings. */
        STRICT_STRING,
        /** Promote fn:string lexical booleans/numbers to unquoted typed-like tokens. */
        PROMOTE
    }

    /**
     * Creates serializer using {@link OutputFormat#COMPACT} mode.
     *
     * @param writer destination writer
     */
    public XirSerializer(Writer writer) {
        this(writer, OutputFormat.COMPACT, SyntaxMode.CANONICAL, AutoTypingMode.STRICT_STRING);
    }

    /**
     * Creates serializer with explicit output format.
     *
     * @param writer destination writer
     * @param format requested rendering mode; defaults to compact when {@code null}
     */
    public XirSerializer(Writer writer, OutputFormat format) {
        this(writer, format, SyntaxMode.CANONICAL, AutoTypingMode.STRICT_STRING);
    }

    /**
     * Creates serializer with explicit output and syntax mode.
     *
     * @param writer destination writer
     * @param format rendering mode
     * @param syntaxMode syntax compatibility mode
     */
    public XirSerializer(Writer writer, OutputFormat format, SyntaxMode syntaxMode) {
        this(writer, format, syntaxMode, AutoTypingMode.STRICT_STRING);
    }

    /**
     * Creates serializer with explicit output format, syntax, and autotyping mode.
     *
     * @param writer destination writer
     * @param format rendering mode
     * @param syntaxMode syntax compatibility mode
     * @param autoTypingMode autotyping mode for fn:string lexical values
     */
    public XirSerializer(Writer writer, OutputFormat format, SyntaxMode syntaxMode, AutoTypingMode autoTypingMode) {
        this(writer, format, syntaxMode, autoTypingMode, false);
    }

    /**
     * Creates a serializer with optional structural indentation.
     *
     * <p>Structural indentation adds whitespace to element content as seen by
     * a standard XIR reader. Use it only when the consumer can safely ignore
     * that whitespace.</p>
     *
     * @param writer destination writer
     * @param format rendering mode
     * @param syntaxMode syntax compatibility mode
     * @param autoTypingMode autotyping mode for fn:string lexical values
     * @param structuralIndentation whether to indent structural content in XIR 1
     */
    public XirSerializer(Writer writer, OutputFormat format, SyntaxMode syntaxMode,
                         AutoTypingMode autoTypingMode, boolean structuralIndentation) {
        this.writer = writer;
        this.format = format == null ? OutputFormat.COMPACT : format;
        this.syntaxMode = syntaxMode == null ? SyntaxMode.CANONICAL : syntaxMode;
        this.autoTypingMode = autoTypingMode == null ? AutoTypingMode.STRICT_STRING : autoTypingMode;
        if (this.syntaxMode == SyntaxMode.CANONICAL && this.autoTypingMode != AutoTypingMode.STRICT_STRING) {
            throw new IllegalArgumentException("XIR 1 does not support lexical auto-typing");
        }
        if (structuralIndentation && this.syntaxMode != SyntaxMode.CANONICAL) {
            throw new IllegalArgumentException("Structural indentation requires XIR 1");
        }
        this.xir1 = this.syntaxMode == SyntaxMode.CANONICAL
            ? new XirSaxEmitter(new Xir1Emitter(writer, XirProfile.DOCUMENT,
                this.format == OutputFormat.BEAUTIFIED, structuralIndentation)) : null;
    }

    @Override
    public void setDocumentLocator(Locator locator) {
    }

    @Override
    public void startDocument() throws SAXException {
        if (xir1 != null) { xir1.startDocument(); return; }
        documentNodes.clear();
        stack.clear();
        pendingNamespaceDeclarations.clear();
    }

    @Override
    public void endDocument() throws SAXException {
        if (xir1 != null) { xir1.endDocument(); return; }
        try {
            if (syntaxMode == SyntaxMode.XIR0) {
                writer.write(renderCanonicalDocument());
            } else {
                for (int i = 0; i < documentNodes.size(); i++) {
                    writer.write(renderDocumentNode(documentNodes.get(i), 0));
                    if (i + 1 < documentNodes.size()) {
                        writer.write(System.lineSeparator());
                    }
                }
            }
            writer.write(System.lineSeparator());
            writer.flush();
        } catch (IOException e) {
            throw new SAXException("Failed to flush S-expression output", e);
        }
    }

    @Override
    public void startPrefixMapping(String prefix, String uri) throws SAXException {
        if (xir1 != null) { xir1.startPrefixMapping(prefix, uri); return; }
        pendingNamespaceDeclarations.add(new NamespaceDecl(prefix == null ? "" : prefix, uri == null ? "" : uri));
    }

    @Override
    public void endPrefixMapping(String prefix) {
    }

    @Override
    public void startElement(String uri, String localName, String qName, Attributes atts) throws SAXException {
        if (xir1 != null) { xir1.startElement(uri, localName, qName, atts); return; }
        NodeKind parentKind = stack.isEmpty() ? null : stack.peek().kind;
        String effectiveLocalName = normalizedLocalName(localName, qName);
        NodeKind kind = detectNodeKind(uri, localName, qName, atts, parentKind);
        NodeFrame frame = new NodeFrame(kind);

        if (kind == NodeKind.ELEMENT) {
            String name = (qName != null && !qName.isBlank()) ? qName : localName;
            frame.name = name;
            frame.namespaceDeclarations.addAll(pendingNamespaceDeclarations);
            for (int i = 0; i < atts.getLength(); i++) {
                String attrName = atts.getQName(i);
                if (attrName == null || attrName.isBlank()) {
                    attrName = atts.getLocalName(i);
                }
                frame.attributes.put(attrName, atts.getValue(i));
            }
        } else if (kind == NodeKind.ENTRY) {
            frame.entryKey = atts.getValue("", "key");
            if (frame.entryKey == null || frame.entryKey.isBlank()) {
                frame.entryKey = atts.getValue("key");
            }
            frame.valueType = fnValueType(uri, effectiveLocalName);
        } else if (kind == NodeKind.ITEM) {
            frame.valueType = fnValueType(uri, effectiveLocalName);
        } else if (kind == NodeKind.LITERAL) {
            frame.literalValue = firstAttribute(atts, "value");
            frame.literalQuoted = Boolean.parseBoolean(firstAttribute(atts, "quoted"));
        } else if (kind == NodeKind.TYPED_ATOMIC) {
            frame.atomicType = firstAttribute(atts, "type");
            frame.literalValue = firstAttribute(atts, "value");
            frame.literalQuoted = Boolean.parseBoolean(firstAttribute(atts, "quoted"));
        } else if (kind == NodeKind.XML_DECLARATION) {
            frame.xmlVersion = firstAttribute(atts, "version");
            frame.xmlEncoding = firstAttribute(atts, "encoding");
            frame.xmlStandalone = firstAttribute(atts, "standalone");
        }

        // Internal xdm:* helper nodes carry synthetic namespace events.
        stack.push(frame);
        pendingNamespaceDeclarations.clear();
    }

    @Override
    public void endElement(String uri, String localName, String qName) throws SAXException {
        if (xir1 != null) { xir1.endElement(uri, localName, qName); return; }
        NodeFrame frame = stack.pop();
        if (stack.isEmpty()) {
            documentNodes.add(DocNode.node(frame));
            return;
        }
        stack.peek().children.add(Child.node(frame));
    }

    @Override
    public void characters(char[] ch, int start, int length) throws SAXException {
        if (xir1 != null) { xir1.characters(ch, start, length); return; }
        if (length == 0 || stack.isEmpty()) {
            return;
        }
        String text = new String(ch, start, length);
        if (text.isBlank()) {
            return;
        }
        stack.peek().children.add(Child.text(text));
    }

    @Override
    public void ignorableWhitespace(char[] ch, int start, int length) throws SAXException {
        if (xir1 != null) { xir1.ignorableWhitespace(ch, start, length); }
    }

    @Override
    public void processingInstruction(String target, String data) throws SAXException {
        if (xir1 != null) { xir1.processingInstruction(target, data); return; }
        PiNode piNode = new PiNode(target, parsePiTokens(data));
        if (stack.isEmpty()) {
            documentNodes.add(DocNode.pi(piNode));
            return;
        }
        stack.peek().children.add(Child.pi(piNode));
    }

    @Override
    public void skippedEntity(String name) throws SAXException {
        if (xir1 != null) { xir1.skippedEntity(name); }
    }

    @Override
    public void startDTD(String name, String publicId, String systemId) {
    }

    @Override
    public void endDTD() {
    }

    @Override
    public void startEntity(String name) {
    }

    @Override
    public void endEntity(String name) {
    }

    @Override
    public void startCDATA() {
    }

    @Override
    public void endCDATA() {
    }

    @Override
    public void comment(char[] ch, int start, int length) throws SAXException {
        if (xir1 != null) { xir1.comment(ch, start, length); return; }
        String text = new String(ch, start, length);
        if (stack.isEmpty()) {
            documentNodes.add(DocNode.comment(text));
            return;
        }
        stack.peek().children.add(Child.comment(text));
    }

    private String renderDocumentNode(DocNode node, int depth) {
        if (node.node != null) {
            return renderNode(node.node, depth);
        }
        if (node.comment != null) {
            return renderComment(node.comment);
        }
        return renderPi(node.pi);
    }

    private String renderNode(NodeFrame frame, int depth) {
        return switch (frame.kind) {
            case ELEMENT -> renderElement(frame, depth);
            case MAP -> renderMap(frame, depth);
            case ARRAY -> renderArray(frame, depth);
            case ITEM -> renderItem(frame, depth);
            case ENTRY -> renderEntry(frame, depth);
            case LITERAL -> renderLiteral(frame.literalValue, frame.literalQuoted);
            case TYPED_ATOMIC -> renderTypedAtomic(frame);
            case XML_DECLARATION -> renderXmlDeclaration(frame, depth);
        };
    }

    private String renderCanonicalDocument() {
        if (format == OutputFormat.BEAUTIFIED) {
            return renderCanonicalDocumentBeautified();
        }
        StringBuilder sb = new StringBuilder();
        sb.append("(.");
        for (DocNode node : documentNodes) {
            sb.append(' ').append(renderDocumentNode(node, 1));
        }
        sb.append(')');
        return sb.toString();
    }

    private String renderCanonicalDocumentBeautified() {
        StringBuilder sb = new StringBuilder();
        sb.append("(.");
        if (documentNodes.isEmpty()) {
            sb.append(')');
            return sb.toString();
        }
        for (DocNode node : documentNodes) {
            sb.append('\n').append(renderDocumentNode(node, 1));
        }
        sb.append(')');
        return sb.toString();
    }

    private String renderElement(NodeFrame frame, int depth) {
        return format == OutputFormat.BEAUTIFIED
            ? renderElementBeautified(frame, depth)
            : renderElementCompact(frame, depth);
    }

    private String renderElementCompact(NodeFrame frame, int depth) {
        StringBuilder sb = new StringBuilder();
        sb.append('(').append(frame.name);
        if (syntaxMode == SyntaxMode.XIR0) {
            Map<String, String> associative = buildAssociativeBlock(frame);
            if (!associative.isEmpty()) {
                sb.append(' ').append(renderAssociativeBlockCompact(associative));
            }
        } else {
            if (!frame.attributes.isEmpty()) {
                sb.append(' ').append(renderAttributeBlockCompact(frame.attributes));
            }
            if (!frame.namespaceDeclarations.isEmpty()) {
                sb.append(' ').append(renderNamespaceBlockCompact(frame.namespaceDeclarations));
            }
        }
        if (shouldEmitDisambiguationBlock(frame)) {
            sb.append(" {}");
        }
        for (Child child : frame.children) {
            sb.append(' ').append(renderChildCompact(child, depth + 1));
        }
        sb.append(')');
        return sb.toString();
    }

    private String renderElementBeautified(NodeFrame frame, int depth) {
        StringBuilder sb = new StringBuilder();
        String currentIndent = indent(depth);
        sb.append(currentIndent).append('(').append(frame.name);

        boolean hasChildren = !frame.children.isEmpty();
        boolean hasBlocks;
        if (syntaxMode == SyntaxMode.XIR0) {
            hasBlocks = !buildAssociativeBlock(frame).isEmpty();
        } else {
            hasBlocks = !frame.attributes.isEmpty() || !frame.namespaceDeclarations.isEmpty();
        }
        boolean hasStructuredChildren = frame.children.stream().anyMatch(child -> child.node != null || child.comment != null || child.pi != null);

        if (syntaxMode == SyntaxMode.XIR0) {
            Map<String, String> associative = buildAssociativeBlock(frame);
            if (!associative.isEmpty()) {
                sb.append('\n').append(renderAssociativeBlockBeautified(associative, depth + 1));
            }
        } else {
            if (!frame.attributes.isEmpty()) {
                sb.append('\n').append(renderAttributeBlockBeautified(frame.attributes, depth + 1));
            }
            if (!frame.namespaceDeclarations.isEmpty()) {
                sb.append('\n').append(renderNamespaceBlockBeautified(frame.namespaceDeclarations, depth + 1));
            }
        }
        if (shouldEmitDisambiguationBlock(frame)) {
            sb.append('\n').append(indent(depth + 1)).append("{}");
            hasBlocks = true;
        }

        if (!hasStructuredChildren && hasChildren) {
            for (Child child : frame.children) {
                sb.append(' ').append(quote(child.text));
            }
            sb.append(')');
            return sb.toString();
        }

        for (Child child : frame.children) {
            sb.append('\n').append(renderChildBeautified(child, depth + 1));
        }

        if (!hasChildren && !hasBlocks) {
            sb.append(')');
            return sb.toString();
        }

        sb.append(')');
        return sb.toString();
    }

    private String renderChildCompact(Child child, int depth) {
        if (child.node != null) {
            return renderNode(child.node, depth);
        }
        if (child.comment != null) {
            return renderComment(child.comment);
        }
        if (child.pi != null) {
            return renderPi(child.pi);
        }
        return quote(child.text);
    }

    private String renderChildBeautified(Child child, int depth) {
        if (child.node != null) {
            return renderNode(child.node, depth);
        }
        String leading = indent(depth);
        if (child.comment != null) {
            return leading + renderComment(child.comment);
        }
        if (child.pi != null) {
            return leading + renderPi(child.pi);
        }
        return leading + quote(child.text);
    }

    private String renderAttributeBlockCompact(Map<String, String> attributes) {
        StringBuilder sb = new StringBuilder("[");
        boolean first = true;
        for (Map.Entry<String, String> entry : attributes.entrySet()) {
            if (!first) {
                sb.append(' ');
            }
            sb.append(entry.getKey()).append(' ').append(quote(entry.getValue()));
            first = false;
        }
        sb.append(']');
        return sb.toString();
    }

    private String renderAttributeBlockBeautified(Map<String, String> attributes, int depth) {
        StringBuilder sb = new StringBuilder();
        String startIndent = indent(depth);
        String continuationIndent = startIndent + " ";
        int index = 0;

        for (Map.Entry<String, String> entry : attributes.entrySet()) {
            if (index == 0) {
                sb.append(startIndent).append('[');
            } else {
                sb.append('\n').append(continuationIndent);
            }
            sb.append(entry.getKey()).append(' ').append(quote(entry.getValue()));
            index++;
        }
        sb.append(']');
        return sb.toString();
    }

    private String renderNamespaceBlockCompact(List<NamespaceDecl> declarations) {
        StringBuilder sb = new StringBuilder("[ns");
        if (declarations.size() == 1 && declarations.get(0).prefix.isEmpty()) {
            sb.append(' ').append(quote(declarations.get(0).uri));
        } else {
            for (NamespaceDecl declaration : declarations) {
                sb.append(' ').append(quote(declaration.prefix)).append(' ').append(quote(declaration.uri));
            }
        }
        sb.append(']');
        return sb.toString();
    }

    private String renderNamespaceBlockBeautified(List<NamespaceDecl> declarations, int depth) {
        String compact = renderNamespaceBlockCompact(declarations);
        return indent(depth) + compact;
    }

    private Map<String, String> buildAssociativeBlock(NodeFrame frame) {
        Map<String, String> values = new LinkedHashMap<>();
        for (NamespaceDecl declaration : frame.namespaceDeclarations) {
            String key = declaration.prefix.isEmpty() ? "xmlns" : "xmlns:" + declaration.prefix;
            values.put(key, declaration.uri);
        }
        values.putAll(frame.attributes);
        return values;
    }

    private String renderAssociativeBlockCompact(Map<String, String> values) {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, String> entry : values.entrySet()) {
            if (!first) {
                sb.append(' ');
            }
            sb.append(entry.getKey()).append(' ').append(quote(entry.getValue()));
            first = false;
        }
        sb.append('}');
        return sb.toString();
    }

    private String renderAssociativeBlockBeautified(Map<String, String> values, int depth) {
        StringBuilder sb = new StringBuilder();
        String startIndent = indent(depth);
        String continuationIndent = startIndent + " ";
        int index = 0;
        for (Map.Entry<String, String> entry : values.entrySet()) {
            if (index == 0) {
                sb.append(startIndent).append('{');
            } else {
                sb.append('\n').append(continuationIndent);
            }
            sb.append(entry.getKey()).append(' ').append(quote(entry.getValue()));
            index++;
        }
        sb.append('}');
        return sb.toString();
    }

    private String renderMap(NodeFrame frame, int depth) {
        if (format == OutputFormat.BEAUTIFIED) {
            return renderMapPayloadBeautified(frame, depth);
        }
        return renderMapPayloadCompact(frame, depth);
    }

    private String renderMapPayloadCompact(NodeFrame frame, int depth) {
        StringBuilder sb = new StringBuilder();
        sb.append('{');
        boolean first = true;
        for (Child child : frame.children) {
            if (child.node == null || child.node.kind != NodeKind.ENTRY) {
                continue;
            }
            if (!first) {
                sb.append(' ');
            }
            sb.append(child.node.entryKey).append(' ').append(renderEntryValue(child.node, depth));
            first = false;
        }
        sb.append('}');
        return sb.toString();
    }

    private String renderMapPayloadBeautified(NodeFrame frame, int depth) {
        if (frame.children.isEmpty()) {
            return indent(depth) + "{}";
        }
        StringBuilder sb = new StringBuilder();
        sb.append(indent(depth)).append('{');
        for (Child child : frame.children) {
            if (child.node == null || child.node.kind != NodeKind.ENTRY) {
                continue;
            }
            sb.append('\n')
                .append(indent(depth + 1))
                .append(child.node.entryKey)
                .append(' ')
                .append(renderEntryValue(child.node, depth + 1));
        }
        sb.append('}');
        return sb.toString();
    }

    private String renderArray(NodeFrame frame, int depth) {
        if (format == OutputFormat.BEAUTIFIED) {
            return renderArrayPayloadBeautified(frame, depth);
        }
        return renderArrayPayloadCompact(frame, depth);
    }

    private String renderArrayPayloadCompact(NodeFrame frame, int depth) {
        StringBuilder sb = new StringBuilder();
        sb.append('[');
        boolean first = true;
        for (Child child : frame.children) {
            if (child.node == null || child.node.kind != NodeKind.ITEM) {
                continue;
            }
            if (!first) {
                sb.append(' ');
            }
            sb.append(renderItemValue(child.node, depth));
            first = false;
        }
        sb.append(']');
        return sb.toString();
    }

    private String renderArrayPayloadBeautified(NodeFrame frame, int depth) {
        if (frame.children.isEmpty()) {
            return indent(depth) + "[]";
        }
        StringBuilder sb = new StringBuilder();
        sb.append(indent(depth)).append('[');
        for (Child child : frame.children) {
            if (child.node == null || child.node.kind != NodeKind.ITEM) {
                continue;
            }
            sb.append('\n').append(indent(depth + 1)).append(renderItemValue(child.node, depth + 1));
        }
        sb.append(']');
        return sb.toString();
    }

    private String renderEntry(NodeFrame frame, int depth) {
        return frame.entryKey + ' ' + renderEntryValue(frame, depth);
    }

    private String renderEntryValue(NodeFrame entry, int depth) {
        if (entry.valueType != null) {
            return renderFnTypedValue(collectText(entry.children), entry.valueType);
        }
        for (Child child : entry.children) {
            if (child.node != null) {
                return renderNode(child.node, depth);
            }
        }
        return renderStringLiteral(collectText(entry.children), true);
    }

    private String renderItem(NodeFrame frame, int depth) {
        return renderItemValue(frame, depth);
    }

    private String renderItemValue(NodeFrame item, int depth) {
        if (item.valueType != null) {
            return renderFnTypedValue(collectText(item.children), item.valueType);
        }
        for (Child child : item.children) {
            if (child.node != null) {
                return renderNode(child.node, depth);
            }
        }
        return renderStringLiteral(collectText(item.children), true);
    }

    private String renderTypedAtomic(NodeFrame frame) {
        String type = frame.atomicType == null || frame.atomicType.isBlank() ? "xs:string" : frame.atomicType;
        return '(' + type + ' ' + renderLiteral(frame.literalValue, frame.literalQuoted) + ')';
    }

    private String renderLiteral(String value, boolean quoted) {
        String safe = value == null ? "" : value;
        if (!quoted) {
            return safe;
        }
        return renderStringLiteral(safe, true);
    }

    private String renderStringLiteral(String value, boolean fromStringDomain) {
        String safe = value == null ? "" : value;
        if (isSafeUnquotedToken(safe)) {
            if (!fromStringDomain) {
                return safe;
            }
            if (autoTypingMode == AutoTypingMode.PROMOTE) {
                return safe;
            }
            if (!isBooleanLexeme(safe) && !isNumericLexeme(safe)) {
                return safe;
            }
        }
        return quote(safe);
    }

    private String renderComment(String value) {
        String marker = syntaxMode == SyntaxMode.XIR0 ? "!" : "#";
        return "(" + marker + " " + quote(value) + ")";
    }

    private String renderPi(PiNode pi) {
        StringBuilder sb = new StringBuilder();
        sb.append("(?").append(pi.target);
        if (syntaxMode == SyntaxMode.XIR0) {
            if (!pi.tokens.isEmpty()) {
                sb.append(" {");
                for (int i = 0; i < pi.tokens.size(); i++) {
                    PiToken token = pi.tokens.get(i);
                    if (i > 0) {
                        sb.append(' ');
                    }
                    sb.append(token.key).append(' ').append(quote(token.value));
                }
                sb.append('}');
            }
        } else {
            for (PiToken token : pi.tokens) {
                sb.append(' ')
                    .append(token.key)
                    .append('=')
                    .append(quote(token.value));
            }
        }
        sb.append(')');
        return sb.toString();
    }

    private String renderXmlDeclaration(NodeFrame frame, int depth) {
        StringBuilder sb = new StringBuilder();
        if (format == OutputFormat.BEAUTIFIED) {
            sb.append(indent(depth));
        }
        sb.append('{');
        boolean first = true;
        if (frame.xmlVersion != null) {
            sb.append("version ").append(quote(frame.xmlVersion));
            first = false;
        }
        if (frame.xmlEncoding != null) {
            if (!first) {
                sb.append(' ');
            }
            sb.append("encoding ").append(quote(frame.xmlEncoding));
            first = false;
        }
        if (frame.xmlStandalone != null) {
            if (!first) {
                sb.append(' ');
            }
            sb.append("standalone ").append(quote(frame.xmlStandalone));
        }
        sb.append('}');
        return sb.toString();
    }

    private List<PiToken> parsePiTokens(String data) {
        List<PiToken> tokens = new ArrayList<>();
        if (data == null || data.isBlank()) {
            return tokens;
        }

        Cursor cursor = new Cursor(data);
        while (true) {
            cursor.skipWhitespace();
            if (cursor.isEof()) {
                return tokens;
            }

            String key = cursor.readKey();
            if (key.isEmpty()) {
                return List.of(new PiToken("data", data));
            }
            if (!cursor.consume('=')) {
                return List.of(new PiToken("data", data));
            }
            String value = cursor.readQuoted();
            if (value == null) {
                return List.of(new PiToken("data", data));
            }
            tokens.add(new PiToken(key, value));
        }
    }

    private String indent(int depth) {
        return "  ".repeat(Math.max(0, depth));
    }

    private String quote(String value) {
        String escaped = value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
            .replace("\t", "\\t");
        return '"' + escaped + '"';
    }

    private NodeKind detectNodeKind(String uri, String localName, String qName, Attributes atts, NodeKind parentKind) {
        String name = normalizedLocalName(localName, qName);
        String effectiveUri = uri == null ? "" : uri;
        if (XPATH_FUNCTIONS_NS.equals(effectiveUri)) {
            boolean keyed = hasKeyAttribute(atts);
            if ("map".equals(name)) {
                if (parentKind == NodeKind.MAP && keyed) {
                    return NodeKind.ENTRY;
                }
                if (parentKind == NodeKind.ARRAY) {
                    return NodeKind.ITEM;
                }
                return NodeKind.MAP;
            }
            if ("array".equals(name) || "list".equals(name)) {
                if (parentKind == NodeKind.MAP && keyed) {
                    return NodeKind.ENTRY;
                }
                if (parentKind == NodeKind.ARRAY) {
                    return NodeKind.ITEM;
                }
                return NodeKind.ARRAY;
            }
            if (isFnPrimitiveLocal(name)) {
                if (parentKind == NodeKind.MAP && keyed) {
                    return NodeKind.ENTRY;
                }
                if (parentKind == NodeKind.ARRAY) {
                    return NodeKind.ITEM;
                }
                return NodeKind.LITERAL;
            }
        }
        if (XirParser.INTERNAL_XDM_URI.equals(effectiveUri)) {
            return internalKindByLocal(name);
        }
        if (qName != null && qName.startsWith(XirParser.INTERNAL_XDM_PREFIX + ":")) {
            return internalKindByLocal(name);
        }
        return NodeKind.ELEMENT;
    }

    private NodeKind internalKindByLocal(String localName) {
        if ("map".equals(localName)) {
            return NodeKind.MAP;
        }
        if ("entry".equals(localName)) {
            return NodeKind.ENTRY;
        }
        if ("array".equals(localName)) {
            return NodeKind.ARRAY;
        }
        if ("item".equals(localName)) {
            return NodeKind.ITEM;
        }
        if ("literal".equals(localName)) {
            return NodeKind.LITERAL;
        }
        if ("typed-atomic".equals(localName)) {
            return NodeKind.TYPED_ATOMIC;
        }
        if ("xml-decl".equals(localName)) {
            return NodeKind.XML_DECLARATION;
        }
        return NodeKind.ELEMENT;
    }

    private String firstAttribute(Attributes atts, String key) {
        String byLocal = atts.getValue("", key);
        if (byLocal != null) {
            return byLocal;
        }
        return atts.getValue(key);
    }

    private String normalizedLocalName(String localName, String qName) {
        String name = localName;
        if (name == null || name.isBlank()) {
            name = qName;
            int colon = name == null ? -1 : name.indexOf(':');
            if (colon >= 0 && colon + 1 < name.length()) {
                name = name.substring(colon + 1);
            }
        }
        return name == null ? "" : name;
    }

    private boolean hasKeyAttribute(Attributes atts) {
        String key = atts.getValue("", "key");
        if (key == null) {
            key = atts.getValue("key");
        }
        return key != null && !key.isBlank();
    }

    private boolean isFnPrimitiveLocal(String localName) {
        return "string".equals(localName)
            || "number".equals(localName)
            || "boolean".equals(localName)
            || "null".equals(localName);
    }

    private String fnValueType(String uri, String localName) {
        if (!XPATH_FUNCTIONS_NS.equals(uri == null ? "" : uri)) {
            return null;
        }
        return switch (localName) {
            case "string" -> "string";
            case "number" -> "number";
            case "boolean" -> "boolean";
            case "null" -> "null";
            default -> null;
        };
    }

    private String collectText(List<Child> children) {
        StringBuilder sb = new StringBuilder();
        for (Child child : children) {
            if (child.text != null) {
                sb.append(child.text);
            }
        }
        return sb.toString();
    }

    private String renderFnTypedValue(String rawText, String valueType) {
        String value = rawText == null ? "" : rawText;
        return switch (valueType) {
            case "number" -> isNumericLexeme(value) ? value : quote(value);
            case "boolean" -> isBooleanLexeme(value) ? value : quote(value);
            case "null" -> "null";
            case "string" -> renderStringLiteral(value, true);
            default -> renderStringLiteral(value, true);
        };
    }

    private boolean shouldEmitDisambiguationBlock(NodeFrame frame) {
        if (syntaxMode != SyntaxMode.XIR0) {
            return false;
        }
        if (!frame.attributes.isEmpty() || !frame.namespaceDeclarations.isEmpty()) {
            return false;
        }
        if (frame.children.isEmpty()) {
            return false;
        }
        Child first = frame.children.getFirst();
        return first.node != null && first.node.kind == NodeKind.MAP;
    }

    private boolean isSafeUnquotedToken(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (Character.isWhitespace(ch)
                || ch == '('
                || ch == ')'
                || ch == '{'
                || ch == '}'
                || ch == '['
                || ch == ']'
                || ch == '"'
                || ch == ';'
                || ch == '\\'
                || ch == '=') {
                return false;
            }
        }
        return true;
    }

    private boolean isBooleanLexeme(String value) {
        return "true".equals(value) || "false".equals(value);
    }

    private boolean isNumericLexeme(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        try {
            Double.parseDouble(value);
            return true;
        } catch (NumberFormatException ignored) {
            return false;
        }
    }

    private enum NodeKind {
        ELEMENT,
        MAP,
        ENTRY,
        ARRAY,
        ITEM,
        LITERAL,
        TYPED_ATOMIC,
        XML_DECLARATION
    }

    private static final class NodeFrame {
        private final NodeKind kind;
        private String name;
        private String entryKey;
        private String valueType;
        private String literalValue;
        private boolean literalQuoted;
        private String atomicType;
        private String xmlVersion;
        private String xmlEncoding;
        private String xmlStandalone;
        private final Map<String, String> attributes = new LinkedHashMap<>();
        private final List<NamespaceDecl> namespaceDeclarations = new ArrayList<>();
        private final List<Child> children = new ArrayList<>();

        private NodeFrame(NodeKind kind) {
            this.kind = kind;
        }
    }

    private record NamespaceDecl(String prefix, String uri) {
    }

    private record PiToken(String key, String value) {
    }

    private record PiNode(String target, List<PiToken> tokens) {
    }

    private static final class Child {
        private final NodeFrame node;
        private final String text;
        private final String comment;
        private final PiNode pi;

        private Child(NodeFrame node, String text, String comment, PiNode pi) {
            this.node = node;
            this.text = text;
            this.comment = comment;
            this.pi = pi;
        }

        private static Child node(NodeFrame node) {
            return new Child(node, null, null, null);
        }

        private static Child text(String text) {
            return new Child(null, text, null, null);
        }

        private static Child comment(String comment) {
            return new Child(null, null, comment, null);
        }

        private static Child pi(PiNode pi) {
            return new Child(null, null, null, pi);
        }
    }

    private static final class DocNode {
        private final NodeFrame node;
        private final String comment;
        private final PiNode pi;

        private DocNode(NodeFrame node, String comment, PiNode pi) {
            this.node = node;
            this.comment = comment;
            this.pi = pi;
        }

        private static DocNode node(NodeFrame node) {
            return new DocNode(node, null, null);
        }

        private static DocNode comment(String comment) {
            return new DocNode(null, comment, null);
        }

        private static DocNode pi(PiNode pi) {
            return new DocNode(null, null, pi);
        }
    }

    private static final class Cursor {
        private final String source;
        private int index;

        private Cursor(String source) {
            this.source = source;
        }

        private boolean isEof() {
            return index >= source.length();
        }

        private void skipWhitespace() {
            while (!isEof() && Character.isWhitespace(source.charAt(index))) {
                index++;
            }
        }

        private String readKey() {
            int start = index;
            while (!isEof()) {
                char ch = source.charAt(index);
                if (Character.isWhitespace(ch) || ch == '=') {
                    break;
                }
                index++;
            }
            return source.substring(start, index);
        }

        private boolean consume(char expected) {
            if (isEof() || source.charAt(index) != expected) {
                return false;
            }
            index++;
            return true;
        }

        private String readQuoted() {
            if (isEof() || source.charAt(index) != '"') {
                return null;
            }
            index++;
            StringBuilder sb = new StringBuilder();
            while (!isEof()) {
                char ch = source.charAt(index++);
                if (ch == '"') {
                    return sb.toString();
                }
                if (ch == '\\') {
                    if (isEof()) {
                        return null;
                    }
                    char escaped = source.charAt(index++);
                    switch (escaped) {
                        case 'n' -> sb.append('\n');
                        case 'r' -> sb.append('\r');
                        case 't' -> sb.append('\t');
                        case '"' -> sb.append('"');
                        case '\\' -> sb.append('\\');
                        default -> sb.append(escaped);
                    }
                    continue;
                }
                sb.append(ch);
            }
            return null;
        }
    }
}
