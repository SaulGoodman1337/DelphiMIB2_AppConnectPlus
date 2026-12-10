package aakeys;

/**
 * mods/config/aakeys.cfg. Lines "name=value", '#' starts a comment.
 *   log=0|1          key logger (mods/log/aakeys.log)
 *   remap=0|1        0 = only log, 1 = apply the rules
 *   voice_delay=ms   wait between taking the screen and starting the assistant
 *   long=0|1         1 (default): a long press (DSI KST_LONGPRESSED) of a mapped key
 *                    goes to VW with its original function; the rule then only
 *                    runs on a short press (on release). 0 = rules run on press.
 *   launch=0|1       1 (default): CAR/SETUP/SOUND key and the app has no AA session -> tap the AA
 *                    launcher button and the app icon (positions learned, see Launch.java)
 *   launch_home=0|1  1 (default): open the launcher with KEYCODE_HOME (Gearhead: HOME -> app launcher),
 *                    0: tap the learned launcher button
 *   launch_wait=ms   launcher -> icon (default 900); launch_screen_wait=ms extra when AA
 *                    was not on the screen (default 1200)
 *   launch_btn=x,y / launch_setup=x,y / launch_acp=x,y  fixed positions (instead of learned)
 *   key_method=n     DSI listener method index of updateKey2 (only if the
 *                    name lookup fails on the device, see log)
 *   <kbd>:<key> = <action>[+<action>...] [nocall]
 *                    kbd 1 = radio, 4 = steering wheel, x or * = any keyboard
 * Actions (up to 3 per rule, run in order on key press):
 *   screen       bring the phone to the front: CarPlay if CarPlay runs, else AA
 *   phone        AA: screen + call key (opens the AA phone app); CarPlay: phone UI
 *   voice        AA: screen + voice assistant (OEM speech path); with CarPlay the
 *                key stays with the OEM (Siri)
 *   aa:<code>    key code to the AA phone (down on press, up on release)
 *   radio        AA screen + VW tuner on (last AA station) via aaradio
 *                (/ramdisk/sdmods/aa_radio.req "play 0"), AA stays in front
 *   aus          swallow the key
 *   vw:<kbd>:<key> deliver as another VW key (only as the single action)
 *   aa_screen / aa_voice: old names for screen / voice
 * "nocall": the rule does not apply while a call rings or is active.
 */
final class Config {
    static final int A_NONE = 0, A_AA = 1, A_SCREEN = 2, A_VOICE = 3, A_OFF = 4, A_VW = 5, A_PHONE = 6, A_RADIO = 7, A_SOUND = 8, A_SETUP = 9, A_RSETUP = 10;
    static final int MAXR = 32, MAXA = 3, ANY = -1;

    boolean log = true;
    boolean remap = false;
    boolean longVw = true;
    int keyMethod = -1;
    int voiceDelay = 400;
    boolean launch = true, launchHome = true;
    int launchWait = 900, launchScreenWait = 1200;
    int lBtnX = -1, lBtnY = -1, lSetupX = -1, lSetupY = -1, lAcpX = -1, lAcpY = -1;
    int n;
    final int[] kbd = new int[MAXR];
    final int[] key = new int[MAXR];
    final int[][] act = new int[MAXR][MAXA];
    final int[][] p1 = new int[MAXR][MAXA];
    final int[] na = new int[MAXR];
    final int[] vwKbd = new int[MAXR];
    final int[] vwKey = new int[MAXR];
    final boolean[] noCall = new boolean[MAXR];
    String text = "";

    /** Index of the rule for kbd/key or -1 (exact keyboard first). DSI thread: no allocation. */
    int find(int k, int y) {
        int any = -1;
        for (int i = 0; i < n; i++) {
            if (key[i] != y) continue;
            if (kbd[i] == k) return i;
            if (kbd[i] == ANY && any < 0) any = i;
        }
        return any;
    }

    boolean has(int r, int a) {
        for (int i = 0; i < na[r]; i++) if (act[r][i] == a) return true;
        return false;
    }

    static Config parse(String s) {
        Config c = new Config();
        if (s == null) return c;
        c.text = s;
        int pos = 0, len = s.length();
        while (pos < len) {
            int e = s.indexOf('\n', pos);
            if (e < 0) e = len;
            String line = s.substring(pos, e);
            pos = e + 1;
            int h = line.indexOf('#');
            if (h >= 0) line = line.substring(0, h);
            line = line.trim();
            int eq = line.indexOf('=');
            if (eq <= 0) continue;
            String name = line.substring(0, eq).trim();
            String val = line.substring(eq + 1).trim();
            try {
                if (name.equals("log")) c.log = !val.equals("0");
                else if (name.equals("remap")) c.remap = val.equals("1");
                else if (name.equals("long")) c.longVw = !val.equals("0");
                else if (name.equals("key_method")) c.keyMethod = Integer.parseInt(val);
                else if (name.equals("voice_delay")) c.voiceDelay = Math.max(0, Math.min(3000, Integer.parseInt(val)));
                else if (name.equals("launch")) c.launch = !val.equals("0");
                else if (name.equals("launch_home")) c.launchHome = !val.equals("0");
                else if (name.equals("launch_wait")) c.launchWait = Math.max(200, Math.min(5000, Integer.parseInt(val)));
                else if (name.equals("launch_screen_wait")) c.launchScreenWait = Math.max(0, Math.min(5000, Integer.parseInt(val)));
                else if (name.equals("launch_btn")) { int[] v = xy(val); if (v != null) { c.lBtnX = v[0]; c.lBtnY = v[1]; } }
                else if (name.equals("launch_setup")) { int[] v = xy(val); if (v != null) { c.lSetupX = v[0]; c.lSetupY = v[1]; } }
                else if (name.equals("launch_acp")) { int[] v = xy(val); if (v != null) { c.lAcpX = v[0]; c.lAcpY = v[1]; } }
                else if (name.indexOf(':') > 0 && c.n < MAXR) c.rule(name, val);
            } catch (Throwable x) {
                /* bad line: ignored */
            }
        }
        return c;
    }

    /** "x,y" in screen pixels (0..2047) or null. */
    static int[] xy(String v) {
        try {
            int c = v.indexOf(',');
            if (c <= 0) return null;
            int x = Integer.parseInt(v.substring(0, c).trim()), y = Integer.parseInt(v.substring(c + 1).trim());
            if (x < 0 || y < 0 || x > 2047 || y > 2047) return null;
            return new int[] { x, y };
        } catch (Throwable e) {
            return null;
        }
    }

    private void rule(String name, String val) {
        int colon = name.indexOf(':');
        String ks = name.substring(0, colon).trim();
        int k = ks.equals("*") || ks.equals("x") ? ANY : Integer.parseInt(ks);
        int y = Integer.parseInt(name.substring(colon + 1).trim());
        boolean nc = false;
        if (val.endsWith("nocall")) {
            nc = true;
            val = val.substring(0, val.length() - 6).trim();
        }
        int cnt = 0;
        int pos = 0;
        while (pos <= val.length() && cnt < MAXA) {
            int plus = val.indexOf('+', pos);
            if (plus < 0) plus = val.length();
            String one = val.substring(pos, plus).trim();
            pos = plus + 1;
            if (one.length() == 0) continue;
            int a = A_NONE, x = 0;
            if (one.startsWith("aa:")) {
                a = A_AA;
                x = Integer.parseInt(one.substring(3).trim());
            } else if (one.equals("screen") || one.equals("aa_screen")) a = A_SCREEN;
            else if (one.equals("voice") || one.equals("aa_voice")) a = A_VOICE;
            else if (one.equals("phone")) a = A_PHONE;
            else if (one.equals("radio")) a = A_RADIO;
            else if (one.equals("sound")) a = A_SOUND;
            else if (one.equals("setup") || one.equals("car")) a = A_SETUP;
            else if (one.equals("radiosetup")) a = A_RSETUP;
            else if (one.equals("aus") || one.equals("off")) a = A_OFF;
            else if (one.startsWith("vw:") && cnt == 0 && val.indexOf('+') < 0) {
                String r = one.substring(3);
                int c2 = r.indexOf(':');
                vwKbd[n] = Integer.parseInt(r.substring(0, c2).trim());
                vwKey[n] = Integer.parseInt(r.substring(c2 + 1).trim());
                a = A_VW;
            }
            if (a == A_NONE) return;          /* unknown action: whole rule ignored */
            act[n][cnt] = a;
            p1[n][cnt] = x;
            cnt++;
        }
        if (cnt == 0) return;
        kbd[n] = k;
        key[n] = y;
        na[n] = cnt;
        noCall[n] = nc;
        n++;
    }
}
