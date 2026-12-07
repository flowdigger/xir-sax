package org.flowdigger.xir;

/** Provisional XIR QName and XML Name classes pending final Unicode rules. */
final class XirNames {
    private XirNames() { }

    static boolean qualified(String name) {
        int colon = name.indexOf(':');
        return colon < 0 ? part(name) : name.indexOf(':', colon + 1) < 0
            && part(name.substring(0, colon)) && part(name.substring(colon + 1));
    }

    static boolean xmlName(String name) {
        if (name.isEmpty()) { return false; }
        boolean start = true;
        for (int i = 0; i < name.length();) {
            int ch = name.codePointAt(i);
            i += Character.charCount(ch);
            if (start) {
                if (!Character.isLetter(ch) && ch != '_' && ch != ':') { return false; }
                start = false;
            } else {
                int type = Character.getType(ch);
                if (!Character.isLetterOrDigit(ch) && ch != '_' && ch != ':' && ch != '-' && ch != '.'
                    && ch != 0xB7 && ch != 0x203F && ch != 0x2040
                    && type != Character.NON_SPACING_MARK && type != Character.COMBINING_SPACING_MARK
                    && type != Character.ENCLOSING_MARK) {
                    return false;
                }
            }
        }
        return true;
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
