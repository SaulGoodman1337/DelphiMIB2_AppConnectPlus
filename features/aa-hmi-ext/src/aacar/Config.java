package aacar;

/**
 * Options from <card>/mods/config/aacar.cfg (key=value, # comments). All optional.
 *   log=1          logger: mods/log/aacar.log (raw DSI values, changes only)
 *   log_ms=10000   minimum time between two log lines of the same value
 *   show=0         MFA text: 0 off (log only), 1 always on the audio page,
 *                  2 alternating with the normal audio text
 *   alt_on=8       show=2: seconds with vehicle values
 *   alt_off=4      show=2: seconds with the normal audio text
 *   rotate=6       seconds per page when several pages are defined
 *   test=0         1 = ruler pattern to measure the visible MFA width,
 *                  2 = character test (umlauts, degree sign)
 *   page1..page4   up to 4 lines per page, separated by '|', with {placeholders}
 *   pi_type=72     BAP type of line 1 (72 title, as the OEM media text)
 *   rvc=1          steering angle every 40 ms (on change) to /ramdisk/sdmods/rvc for the
 *                  dynamic reversing lines (rvcdyn), plus HighFrequent rate in aacar.log
 *   feed=1         write /ramdisk/sdmods/aa_car every second (vehicle values
 *                  for the phone, read by AndroidAuto RC40+); 0 = off
 *   phone=0        1 = value list instead of the favourites in the cluster
 *                  phone menu (real favourites again during a call)
 *   phone_in=fav,calls,missed,dialed,received   phone menu lists that show
 *                  the values (calls = combined call list)
 *   phone_icon=0   icon in the combined call list: 0 none/other, 1 missed
 *                  (red), 2 received, 3 dialed
 *   phone_ms=0     minimum time between two list updates to the cluster
 *                  (0 = at most once per second when a value changes)
 *   phone_net=     phone home screen, line of the network provider: template
 *                  with {placeholders} (empty = provider name as usual)
 *   phone_dev=     phone home screen, phone name line (empty = as usual)
 *   phone_home=120 seconds after the last selection until a sub list
 *                  returns to list1 (0 = never)
 *   list1..list6   phone menu lists, entries separated by '|';
 *                  "&gt;N Label" opens listN (a sub list, "&lt; Zurueck" on top)
 */
public final class Config {
    static final String DEFAULT_PAGE1 = "Oel {oil}  Wasser {cool}|Getriebe {gbx}  {volt} V|Aussen {out}";

    static final String DEFAULT_LIST1 = "Oel {oil} C|Wasser {cool} C|Getriebe {gbx} C|Aussen {out} C|Batterie {volt} V|Bremse {brake} bar|Verbrauch {cons}|Tank {tank}|Reichweite {range}";

    boolean log = true, feed = true, rvc = true;
    int logMs = 10000, show = 0, altOn = 8, altOff = 4, rotate = 6, test = 0, piType = 72, phone = 0, phoneHome = 120, phoneIn = 2, phoneIcon = 0, phoneMs = 3000;
    String phoneNet, phoneDev;
    String[] pages = new String[] { DEFAULT_PAGE1, null, null, null };
    String[] lists = new String[] { DEFAULT_LIST1, null, null, null, null, null };

    static Config parse(String text) {
        Config c = new Config();
        if (text == null) return c;
        boolean pagesSet = false, listsSet = false;
        int i = 0, n = text.length();
        while (i < n) {
            int j = text.indexOf('\n', i);
            if (j < 0) j = n;
            String l = text.substring(i, j).trim();
            i = j + 1;
            if (l.length() == 0 || l.charAt(0) == '#') continue;
            int eq = l.indexOf('=');
            if (eq <= 0) continue;
            String k = l.substring(0, eq).trim(), v = l.substring(eq + 1).trim();
            if (!k.startsWith("page") && !k.startsWith("list") && !k.equals("phone_net") && !k.equals("phone_dev")) {        /* templates may contain '#' */
                int h = v.indexOf('#');
                if (h >= 0) v = v.substring(0, h).trim();
            }
            if (k.equals("log")) c.log = !v.equals("0");
            else if (k.equals("feed")) c.feed = !v.equals("0");
            else if (k.equals("rvc")) c.rvc = !v.equals("0");
            else if (k.equals("log_ms")) c.logMs = num(v, 10000, 200, 600000);
            else if (k.equals("show")) c.show = num(v, 0, 0, 2);
            else if (k.equals("alt_on")) c.altOn = num(v, 8, 1, 600);
            else if (k.equals("alt_off")) c.altOff = num(v, 4, 1, 600);
            else if (k.equals("rotate")) c.rotate = num(v, 6, 1, 600);
            else if (k.equals("test")) c.test = num(v, 0, 0, 2);
            else if (k.equals("pi_type")) c.piType = num(v, 72, 0, 255);
            else if (k.equals("phone")) c.phone = num(v, 0, 0, 1);
            else if (k.equals("phone_ms")) c.phoneMs = num(v, 3000, 0, 3600000);
            else if (k.equals("phone_icon")) c.phoneIcon = num(v, 0, 0, 3);
            else if (k.equals("phone_net")) c.phoneNet = v.length() > 0 ? v : null;
            else if (k.equals("phone_dev")) c.phoneDev = v.length() > 0 ? v : null;
            else if (k.equals("phone_in")) c.phoneIn = lists(v);
            else if (k.equals("phone_home")) c.phoneHome = num(v, 120, 0, 3600);
            else if (k.length() == 5 && k.startsWith("list") && k.charAt(4) >= '1' && k.charAt(4) <= '6') {
                if (!listsSet) {
                    c.lists = new String[6];
                    listsSet = true;
                }
                c.lists[k.charAt(4) - '1'] = v.length() > 0 ? v : null;
            }
            else if (k.length() == 5 && k.startsWith("page") && k.charAt(4) >= '1' && k.charAt(4) <= '4') {
                if (!pagesSet) {
                    c.pages = new String[4];
                    pagesSet = true;
                }
                c.pages[k.charAt(4) - '1'] = v.length() > 0 ? v : null;
            }
        }
        if (listsSet && c.lists[0] == null) c.lists[0] = DEFAULT_LIST1;
        return c;
    }

    /** Defined pages in order (never empty). */
    String[] activePages() {
        int m = 0;
        for (int i = 0; i < pages.length; i++) if (pages[i] != null) m++;
        if (m == 0) return new String[] { DEFAULT_PAGE1 };
        String[] r = new String[m];
        m = 0;
        for (int i = 0; i < pages.length; i++) if (pages[i] != null) r[m++] = pages[i];
        return r;
    }

    /** phone_in names -> PhoneServiceWrapper bit mask (unknown names ignored, empty -> all). */
    static int lists(String v) {
        String[] n = { "fav", "calls", "missed", "dialed", "received" };
        int m = 0;
        StringBuffer b = new StringBuffer(",");
        for (int i = 0; i < v.length(); i++) if (v.charAt(i) != ' ') b.append(Character.toLowerCase(v.charAt(i)));
        b.append(',');
        String t = b.toString();
        for (int i = 0; i < n.length; i++) if (t.indexOf(Str.c(",", n[i], ",")) >= 0) m |= 1 << i;
        return m == 0 ? 31 : m;
    }

    static int num(String v, int def, int min, int max) {
        try {
            int r = Integer.parseInt(v);
            return r < min || r > max ? def : r;
        } catch (Throwable e) {
            return def;
        }
    }
}
