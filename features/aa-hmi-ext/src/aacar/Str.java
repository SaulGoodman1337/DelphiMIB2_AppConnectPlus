package aacar;

/** String concatenation without StringBuilder (not in J9 Foundation 1.1). */
final class Str {
    private Str() {
    }

    static String c(Object a, Object b) {
        StringBuffer s = new StringBuffer(String.valueOf(a));
        s.append(String.valueOf(b));
        return s.toString();
    }

    static String c(Object a, Object b, Object c) {
        StringBuffer s = new StringBuffer(String.valueOf(a));
        s.append(String.valueOf(b));
        s.append(String.valueOf(c));
        return s.toString();
    }

    static String c(Object a, Object b, Object c, Object d) {
        StringBuffer s = new StringBuffer(String.valueOf(a));
        s.append(String.valueOf(b));
        s.append(String.valueOf(c));
        s.append(String.valueOf(d));
        return s.toString();
    }
}
