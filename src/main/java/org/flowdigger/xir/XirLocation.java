package org.flowdigger.xir;

/**
 * Source position, using one-based line and column numbers.
 * @param systemId source identifier, or null when unavailable
 * @param line line number
 * @param column column number
 */
public record XirLocation(String systemId, int line, int column) { }
