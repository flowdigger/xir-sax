package org.flowdigger.xir;

import java.util.Objects;

/**
 * An expanded name together with the prefix used for its lexical form.
 *
 * @param namespaceUri namespace URI, or an empty string
 * @param localName local part of the name
 * @param prefix namespace prefix, or an empty string
 */
public record XirName(String namespaceUri, String localName, String prefix) {
    /** Validates the non-null name components. */
    public XirName {
        Objects.requireNonNull(namespaceUri, "namespaceUri");
        Objects.requireNonNull(localName, "localName");
        Objects.requireNonNull(prefix, "prefix");
        if (localName.isEmpty()) {
            throw new IllegalArgumentException("localName must not be empty");
        }
    }

    /**
     * Returns the qualified lexical name.
     *
     * @return prefix and local name, or the local name alone
     */
    public String qualifiedName() {
        return prefix.isEmpty() ? localName : prefix + ":" + localName;
    }
}
