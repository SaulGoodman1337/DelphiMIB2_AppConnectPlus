package aacar;

/**
 * Vehicle value lists for the cluster phone menu (pure, host-tested).
 * list1 is the main list; an item "&gt;N Label" opens listN, sub lists get a
 * "&lt; Zurueck" entry on top. Every entry carries a marker "number"
 * AAC + list letter + line letter (no digits, no * # +), so even a cluster
 * that strips letters can never turn it into a dialable number, and the
 * PhoneService wrapper swallows it before it reaches the phone.
 */
final class Menu {
    static final String MARK = "AAC", BACK = "< Zurueck";
    static final int LISTS = 6, MAX_ITEMS = 20;

    private int current;                 /* 0 = list1 */
    private final int[] stack = new int[LISTS];
    private int depth;
    private long lastSelect;

    /** Marker of an entry. */
    static String marker(int list, int line) {
        StringBuffer s = new StringBuffer(MARK);
        s.append((char) ('A' + list));
        s.append((char) ('A' + line));
        return s.toString();
    }

    /** True for every number that came from us, whatever the list state. */
    static boolean isMarker(String n) {
        if (n == null) return false;
        String t = n.trim();
        return t.length() >= 3 && t.substring(0, 3).toUpperCase().equals(MARK);
    }

    /** Current list as PresetElements. */
    synchronized Object[] build(Config c, Values v, long now) {
        if (depth > 0 && c.phoneHome > 0 && now - lastSelect > c.phoneHome * 1000L) {
            current = 0;
            depth = 0;
        }
        String[] items = items(c.lists[current]);
        if (items.length == 0 && current != 0) {
            current = 0;
            depth = 0;
            items = items(c.lists[0]);
        }
        boolean back = current != 0;
        int n = items.length + (back ? 1 : 0);
        Object[] out = new Object[n];
        int line = 0;
        if (back) {
            out[0] = new PresetElement(current * 32, BACK, marker(current, 0));
            line = 1;
        }
        for (int i = 0; i < items.length; i++, line++) {
            int target = target(items[i]);
            String name = target >= 0 ? Str.c(v.render(items[i].substring(2).trim()), " >") : v.render(items[i]);
            out[line] = new PresetElement(current * 32 + line, name, marker(current, line));
        }
        return out;
    }

    /** Cluster selected an entry. Returns a short text for the log. */
    synchronized String select(Config c, String number, long now) {
        lastSelect = now;
        String t = number.trim().toUpperCase();
        if (t.length() < 5) return "bad marker";
        int list = t.charAt(3) - 'A', line = t.charAt(4) - 'A';
        if (list != current) return "stale list";
        if (current != 0 && line == 0) {
            current = depth > 0 ? stack[--depth] : 0;
            return Str.c("back to list", String.valueOf(current + 1));
        }
        String[] items = items(c.lists[current]);
        int idx = line - (current != 0 ? 1 : 0);
        if (idx < 0 || idx >= items.length) return "no entry";
        int target = target(items[idx]);
        if (target < 0 || target == current || items(c.lists[target]).length == 0) return Str.c("value ", items[idx]);
        if (depth < stack.length) stack[depth++] = current;
        current = target;
        return Str.c("open list", String.valueOf(target + 1));
    }

    synchronized int current() {
        return current;
    }

    /** "&gt;N ..." -> N-1, otherwise -1. */
    static int target(String item) {
        if (item.length() >= 2 && item.charAt(0) == '>' && item.charAt(1) >= '1' && item.charAt(1) <= '0' + LISTS)
            return item.charAt(1) - '1';
        return -1;
    }

    static String[] items(String list) {
        if (list == null) return new String[0];
        String[] tmp = new String[MAX_ITEMS];
        int n = 0, from = 0;
        while (n < MAX_ITEMS) {
            int bar = list.indexOf('|', from);
            String part = (bar < 0 ? list.substring(from) : list.substring(from, bar)).trim();
            if (part.length() > 0) tmp[n++] = part;
            if (bar < 0) break;
            from = bar + 1;
        }
        String[] r = new String[n];
        System.arraycopy(tmp, 0, r, 0, n);
        return r;
    }
}
