package org.flowdigger.xir;

import org.junit.Test;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class XirEventValidatorTest {
    private final List<String> events = new ArrayList<>();
    private final XirReceiver target = (XirReceiver) Proxy.newProxyInstance(
        XirReceiver.class.getClassLoader(), new Class<?>[] { XirReceiver.class },
        (proxy, method, args) -> { events.add(method.getName()); return null; });

    @Test
    public void preservesRichArrayMemberBoundaries() throws Exception {
        XirReceiver receiver = new XirEventValidator(target);
        receiver.startSequence();
        receiver.startArray();
        receiver.startArrayMember();
        receiver.atomic("A");
        receiver.atomic("B");
        receiver.endArrayMember();
        receiver.endArray();
        receiver.endSequence();
        assertEquals(List.of("startSequence", "startArray", "startArrayMember",
            "atomic", "atomic", "endArrayMember", "endArray", "endSequence"), events);
    }

    @Test
    public void rejectsDuplicateExpandedAttributesAndLateNamespaces() throws Exception {
        XirReceiver receiver = new XirEventValidator(target);
        receiver.startSequence();
        receiver.startDocument();
        receiver.startElement(new XirName("", "root", ""));
        receiver.namespace("a", "urn:test");
        receiver.attribute(new XirName("urn:test", "id", "a"), "1");
        assertThrows(IOException.class,
            () -> receiver.attribute(new XirName("urn:test", "id", "b"), "2"));
        receiver.text(" ");
        assertThrows(IOException.class, () -> receiver.namespace("a", "urn:test"));
    }

    @Test
    public void rejectsMalformedDocumentsAndMaps() throws Exception {
        XirReceiver receiver = new XirEventValidator(target);
        receiver.startSequence();
        receiver.startDocument();
        assertThrows(IOException.class, receiver::endDocument);
        receiver.startElement(new XirName("", "root", ""));
        receiver.endElement();
        assertThrows(IOException.class, () -> receiver.startElement(new XirName("", "other", "")));

        XirReceiver maps = new XirEventValidator(target);
        maps.startSequence();
        maps.startMap();
        maps.mapKey("k");
        assertThrows(IOException.class, maps::endMap);
        maps.startMapValue();
        maps.atomic("v");
        maps.endMapValue();
        assertThrows(IOException.class, () -> maps.mapKey("k"));
    }
}
