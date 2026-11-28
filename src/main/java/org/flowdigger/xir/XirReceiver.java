package org.flowdigger.xir;

import java.io.IOException;

/**
 * Receives one serially delivered XIR Events stream. Calls may fail with an
 * {@link IOException}; receivers do not own the input or output streams.
 */
public interface XirReceiver {
    /**
     * Begins the outer sequence.
     * @throws IOException if the receiver fails
     */
    void startSequence() throws IOException;
    /**
     * Ends the outer sequence.
     * @throws IOException if the receiver fails
     */
    void endSequence() throws IOException;
    /**
     * Begins a document node.
     * @throws IOException if the receiver fails
     */
    void startDocument() throws IOException;
    /**
     * Ends a document node.
     * @throws IOException if the receiver fails
     */
    void endDocument() throws IOException;
    /**
     * Begins an element and its start region.
     * @param name expanded element name
     * @throws IOException if the receiver fails
     */
    void startElement(XirName name) throws IOException;
    /**
     * Declares a namespace in the current element start region.
     * @param prefix namespace prefix, empty for default
     * @param uri namespace URI
     * @throws IOException if the receiver fails
     */
    void namespace(String prefix, String uri) throws IOException;
    /**
     * Declares an attribute in the current element start region.
     * @param name expanded attribute name
     * @param value lexical value
     * @throws IOException if the receiver fails
     */
    void attribute(XirName name, String value) throws IOException;
    /**
     * Emits text within an element.
     * @param value character data
     * @throws IOException if the receiver fails
     */
    void text(String value) throws IOException;
    /**
     * Ends an element.
     * @throws IOException if the receiver fails
     */
    void endElement() throws IOException;
    /**
     * Emits a comment node.
     * @param value comment data
     * @throws IOException if the receiver fails
     */
    void comment(String value) throws IOException;
    /**
     * Emits a processing instruction node.
     * @param target instruction target
     * @param data instruction data
     * @throws IOException if the receiver fails
     */
    void processingInstruction(String target, String data) throws IOException;
    /**
     * Emits a string atomic value.
     * @param value lexical value
     * @throws IOException if the receiver fails
     */
    void atomic(String value) throws IOException;
    /**
     * Begins a map.
     * @throws IOException if the receiver fails
     */
    void startMap() throws IOException;
    /**
     * Emits a lexical string map key.
     * @param key map key
     * @throws IOException if the receiver fails
     */
    void mapKey(String key) throws IOException;
    /**
     * Begins the value associated with the previous map key.
     * @throws IOException if the receiver fails
     */
    void startMapValue() throws IOException;
    /**
     * Ends the current map value.
     * @throws IOException if the receiver fails
     */
    void endMapValue() throws IOException;
    /**
     * Ends a map.
     * @throws IOException if the receiver fails
     */
    void endMap() throws IOException;
    /**
     * Begins an array.
     * @throws IOException if the receiver fails
     */
    void startArray() throws IOException;
    /**
     * Begins an array member.
     * @throws IOException if the receiver fails
     */
    void startArrayMember() throws IOException;
    /**
     * Ends an array member.
     * @throws IOException if the receiver fails
     */
    void endArrayMember() throws IOException;
    /**
     * Ends an array.
     * @throws IOException if the receiver fails
     */
    void endArray() throws IOException;
}
