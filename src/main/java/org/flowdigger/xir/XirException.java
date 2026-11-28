package org.flowdigger.xir;

import java.io.IOException;

/** Syntax error with a source position. */
public final class XirException extends IOException {
    /** Source position. */
    private final XirLocation location;

    /**
     * Creates a syntax error.
     * @param message error description
     * @param location source position
     */
    public XirException(String message, XirLocation location) {
        super(message + " at " + (location.systemId() == null ? "" : location.systemId() + ":")
            + location.line() + ":" + location.column());
        this.location = location;
    }

    /**
     * Returns the source position associated with this error.
     * @return source position
     */
    public XirLocation location() { return location; }
}
