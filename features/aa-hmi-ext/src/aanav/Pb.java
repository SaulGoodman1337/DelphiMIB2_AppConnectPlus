package aanav;

/** Minimal protobuf reader: first occurrence of a field, no allocation of a tree. */
final class Pb {
    private Pb() {
    }

    /** Returns {value, nextIndex}; throws on truncated input. */
    private static long[] var(byte[] b, int i) {
        long r = 0;
        int s = 0;
        for (;;) {
            if (i >= b.length || s > 63) throw new IllegalArgumentException("varint");
            int c = b[i++] & 0xff;
            r |= ((long) (c & 0x7f)) << s;
            s += 7;
            if (c < 0x80) return new long[] {r, i};
        }
    }

    /** Index of the payload of field f (wire type wt), or -1. out[0] receives the length for type 2. */
    private static int find(byte[] b, int f, int wt, int[] len) {
        if (b == null) return -1;
        int i = 0;
        while (i < b.length) {
            long[] k = var(b, i);
            i = (int) k[1];
            int fn = (int) (k[0] >>> 3), t = (int) (k[0] & 7);
            int start = i, n;
            switch (t) {
            case 0:
                n = (int) var(b, i)[1] - i;
                break;
            case 1:
                n = 8;
                break;
            case 2:
                long[] l = var(b, i);
                start = (int) l[1];
                n = (int) l[0];
                break;
            case 5:
                n = 4;
                break;
            default:
                throw new IllegalArgumentException("wire type");
            }
            if (n < 0 || start + n > b.length) throw new IllegalArgumentException("length");
            if (fn == f && t == wt) {
                if (len != null) len[0] = n;
                return start;
            }
            i = start + n;
        }
        return -1;
    }

    static long varint(byte[] b, int f, long def) {
        int at = find(b, f, 0, null);
        return at < 0 ? def : var(b, at)[0];
    }

    static byte[] bytes(byte[] b, int f) {
        int[] n = new int[1];
        int at = find(b, f, 2, n);
        if (at < 0) return null;
        byte[] r = new byte[n[0]];
        System.arraycopy(b, at, r, 0, n[0]);
        return r;
    }

    static String string(byte[] b, int f) {
        return Guidance.utf8(bytes(b, f));
    }
}
