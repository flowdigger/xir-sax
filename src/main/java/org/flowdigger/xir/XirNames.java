package org.flowdigger.xir;

/** Provisional ASCII name class used until the draft settles its Unicode grammar. */
final class XirNames {
    private XirNames() { }

    static boolean qualified(String name) {
        int colon = name.indexOf(':');
        return colon < 0 ? part(name) : name.indexOf(':', colon + 1) < 0
            && part(name.substring(0, colon)) && part(name.substring(colon + 1));
    }

    static boolean part(String name) {
        if (name.isEmpty() || !start(name.charAt(0))) { return false; }
        for (int i = 1; i < name.length(); i++) {
            char ch = name.charAt(i);
            if (!start(ch) && !(ch >= '0' && ch <= '9') && ch != '.' && ch != '-') {
                return false;
            }
        }
        return true;
    }

    private static boolean start(char ch) {
        return (ch >= 'A' && ch <= 'Z') || (ch >= 'a' && ch <= 'z') || ch == '_';
    }
}
