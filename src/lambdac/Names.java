package lambdac;

/** Turns source names into identifiers that are valid in both C and NASM. */
final class Names {
    private Names() { }

    static String sanitize(String name) {
        StringBuilder sb = new StringBuilder();
        for (char c : name.toCharArray()) {
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_') sb.append(c);
            else if (c == '\'') sb.append("_q");
            else sb.append('_');
        }
        return sb.length() == 0 ? "x" : sb.toString();
    }
}
