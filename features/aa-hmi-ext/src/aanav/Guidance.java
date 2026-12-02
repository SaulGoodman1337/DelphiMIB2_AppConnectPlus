package aanav;

/**
 * Current Android Auto guidance as read from nav.log (RC10+ nav trace).
 * Fed line by line; pure Java 1.4, host-tested. Two sources:
 *  - AA protocol 1.3 (OEM libautoreceiver): "S n", "T side= ev= ang= num= ... road=hex", "D m= s= e3= u="
 *  - AA protocol 1.7 (RC21+ wrapper): "U type=8006|8007 len= hex=" protobuf
 * Times are in ms of the log's own clock ("s.ms" column), reset on each header.
 */
public final class Guidance {
    /** Source of the current maneuver. */
    public static final int SRC_NONE = 0, SRC_CLASSIC = 1, SRC_V17 = 2;

    public int status = -1;          // 0 unavailable, 1 active, 2 inactive
    public int source = SRC_NONE;
    // classic NextTurnEvent fields (side 1 left 2 right 3 unspecified, event 0..19)
    public int side = 0, event = -1, angle = 0, number = 0;
    // 1.7 maneuver type (Car App style, see Mapper), roundabout exit and angle
    public int type = -1, rbExit = 0, rbAngle = -1;
    public String road = "";
    public String cue = "";
    public int meters = -1, seconds = -1, unit = 0;
    public int destMeters = -1, destSeconds = -1;
    public String eta = "";
    /** Log time (ms) of the last line that changed or refreshed guidance. */
    public long lastMs = -1;
    /** Increments on every change, so the sink can skip identical writes. */
    public int version;
    public int sessions;

    /** Feeds one nav.log line. Returns true when something relevant changed. */
    public boolean feed(String line) {
        if (line == null) return false;
        line = line.trim();
        if (line.length() == 0) return false;
        if (line.charAt(0) == '#') {
            reset();
            sessions++;
            version++;
            return true;
        }
        int sp = line.indexOf(' ');
        if (sp <= 0 || sp + 1 >= line.length()) return false;
        long t = parseTime(line.substring(0, sp));
        String rest = line.substring(sp + 1);
        char k = rest.charAt(0);
        if (rest.length() > 1 && rest.charAt(1) != ' ') return false;
        String f = rest.length() > 2 ? rest.substring(2) : "";
        boolean ch;
        switch (k) {
        case 'S':
            int s = toInt(f.trim(), -1);
            ch = s != status;
            status = s;
            break;
        case 'T':
            ch = turn(f);
            break;
        case 'D':
            ch = distance(f);
            break;
        case 'U':
            ch = v17(f);
            break;
        case 'C':
            ch = status != -1 || source != SRC_NONE;
            reset();
            break;
        default:
            return false;
        }
        if (t >= 0 && (k == 'S' || k == 'T' || k == 'D' || k == 'U')) lastMs = t;
        if (ch) version++;
        return ch;
    }

    public void reset() {
        status = -1;
        source = SRC_NONE;
        side = 0; event = -1; angle = 0; number = 0;
        type = -1; rbExit = 0; rbAngle = -1;
        road = ""; cue = "";
        meters = -1; seconds = -1; unit = 0;
        destMeters = -1; destSeconds = -1; eta = "";
        lastMs = -1;
    }

    /** True when there is a maneuver worth showing. */
    public boolean hasManeuver() {
        return status == 1 && ((source == SRC_CLASSIC && event >= 0) || (source == SRC_V17 && type >= 0));
    }

    private boolean turn(String f) {
        int sd = toInt(field(f, "side"), 0), ev = toInt(field(f, "ev"), -1);
        int an = toInt(field(f, "ang"), 0), nu = toInt(field(f, "num"), 0);
        String r = utf8(hex(field(f, "road")));
        boolean ch = source != SRC_CLASSIC || sd != side || ev != event || an != angle || nu != number || !r.equals(road);
        source = SRC_CLASSIC;
        side = sd; event = ev; angle = an; number = nu; road = r;
        return ch;
    }

    private boolean distance(String f) {
        int m = toInt(field(f, "m"), -1), s = toInt(field(f, "s"), -1), u = toInt(field(f, "u"), 0);
        boolean ch = m != meters || s != seconds || u != unit;
        meters = m; seconds = s; unit = u;
        return ch;
    }

    private boolean v17(String f) {
        String ty = field(f, "type");
        byte[] b = hex(field(f, "hex"));
        if (b == null) return false;
        try {
            if ("8006".equals(ty)) return navState(b);
            if ("8007".equals(ty)) return position(b);
        } catch (RuntimeException e) {
            return false;   // truncated or unknown message: ignore
        }
        return false;
    }

    /** 0x8006 NavigationState: 1 step* {1 maneuver{1 type,2 exit,3 angle}, 2 road{1 name}, 4 cue{1 text}}. */
    private boolean navState(byte[] b) {
        byte[] step = Pb.bytes(b, 1);
        if (step == null) return false;
        byte[] man = Pb.bytes(step, 1);
        int ty = man == null ? 0 : (int) Pb.varint(man, 1, 0);
        int ex = man == null ? 0 : (int) Pb.varint(man, 2, 0);
        int an = man == null ? -1 : (int) Pb.varint(man, 3, -1);
        String r = Pb.string(Pb.bytes(step, 2), 1);
        String c = Pb.string(Pb.bytes(step, 4), 1);
        boolean ch = source != SRC_V17 || ty != type || ex != rbExit || an != rbAngle || !r.equals(road) || !c.equals(cue);
        source = SRC_V17;
        type = ty; rbExit = ex; rbAngle = an; road = r; cue = c;
        if (status < 0) status = 1;   // 1.7 phones may omit the status message
        return ch;
    }

    /** 0x8007: 1 step_distance{1 distance{1 m,2 text,3 unit},2 s}, 2 dest*{1 distance,2 eta,3 s}. */
    private boolean position(byte[] b) {
        byte[] sd = Pb.bytes(b, 1);
        byte[] d = Pb.bytes(sd, 1);
        int m = d == null ? -1 : (int) Pb.varint(d, 1, 0);
        int u = d == null ? 0 : (int) Pb.varint(d, 3, 0);
        int s = sd == null ? -1 : (int) Pb.varint(sd, 2, -1);
        byte[] dest = Pb.bytes(b, 2);
        int dm = -1, ds = -1;
        String e = "";
        if (dest != null) {
            byte[] dd = Pb.bytes(dest, 1);
            dm = dd == null ? -1 : (int) Pb.varint(dd, 1, -1);
            ds = (int) Pb.varint(dest, 3, -1);
            e = Pb.string(dest, 2);
        }
        boolean ch = m != meters || u != unit || s != seconds || dm != destMeters || ds != destSeconds || !e.equals(eta);
        meters = m; unit = u; seconds = s; destMeters = dm; destSeconds = ds; eta = e;
        return ch;
    }

    // ---- helpers (no java.util.regex on Foundation 1.1) ----

    static String field(String f, String key) {
        int i = 0, n = f.length(), kl = key.length();
        while (i < n) {
            int j = f.indexOf(' ', i);
            if (j < 0) j = n;
            if (j - i > kl && f.charAt(i + kl) == '=' && f.regionMatches(i, key, 0, kl)) return f.substring(i + kl + 1, j);
            i = j + 1;
        }
        return null;
    }

    static int toInt(String s, int def) {
        if (s == null || s.length() == 0) return def;
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    static long parseTime(String s) {
        int dot = s.indexOf('.');
        try {
            if (dot < 0) return Long.parseLong(s) * 1000L;
            return Long.parseLong(s.substring(0, dot)) * 1000L + Integer.parseInt(s.substring(dot + 1));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    static byte[] hex(String s) {
        if (s == null || (s.length() & 1) != 0) return null;
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) {
            int hi = Character.digit(s.charAt(2 * i), 16), lo = Character.digit(s.charAt(2 * i + 1), 16);
            if (hi < 0 || lo < 0) return null;
            b[i] = (byte) ((hi << 4) | lo);
        }
        return b;
    }

    static String utf8(byte[] b) {
        if (b == null) return "";
        try {
            return new String(b, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            return "";
        }
    }
}
