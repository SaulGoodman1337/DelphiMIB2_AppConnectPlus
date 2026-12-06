package aanav;

/**
 * Options from <card>/mods/config/aanav.cfg (key=value, # comments). All optional.
 *   dir_cw=1          direction byte grows clockwise (0 = counter-clockwise)
 *   dir_offset=0      added to the direction byte (calibration)
 *   rht=1             right-hand traffic (roundabout symbols)
 *   bargraph=1        approach bar below bargraph_m
 *   bargraph_m=300
 *   arrived_m=30      DESTINATION within this distance shows ARRIVED
 *   stale_ms=600000   no nav.log line for this long ends AA guidance (phones send only on change)
 *   test=0            1 = cluster test: cycle TURN directions, nav.log ignored
 *   force_rg=1        while AA guides: send RG_Status "active" to the cluster even if the nav
 *                     operation state (733) says no map data (else the cluster stays on the compass)
 *   force_info=1      while AA guides: send InfoStates "no error" instead of no-data / phone-nav
 *   dest=1            fill distance and time to destination (AA 1.7 only)
 *   resend=1          while AA guides: push the current arrow, distances and RG state again every resend_ms
 *                     (also when nothing changed), so a lost or overwritten cluster update heals itself
 *   resend_ms=3000
 *   rb_guess=0        roundabout without angle (AA usually sends only the exit number): 0 = neutral
 *                     roundabout symbol (PREPARE_ROUNDABOUT) + exit number in the road line, 1 = old exit*90 guess
 *   rb_text=1         put "2. Ausf." in front of the road name when the exit direction is unknown
 *   predict=1         distance to the maneuver counted down between AA updates with the GPS speed (gps.log)
 *   predict_lead_ms=1000  extra time added to the countdown (AA reports the distance late)
 *   probe=1          log what NAVSD reads back and sends to the cluster (hmi-ext.log)
 *   log=nav.log       nav trace file name in <card>/mods/log (or an absolute path)
 */
public final class Config {
    public boolean dirCw = true, rightHandTraffic = true, bargraph = true, probe = true,
        forceRg = true, forceInfo = true, dest = true;
    public int dirOffset = 0, bargraphMeters = 300, arrivedMeters = 30, test = 0;
    public long staleMs = 600000;
    public boolean leave = true;
    public int leaveMs = 2000;
    public boolean resend = true, rbGuess = false, rbText = true, predict = true;
    public int predictLeadMs = 1000;
    public String gpsLog = "gps.log";
    public int resendMs = 3000;
    public String log = "nav.log";

    public static Config parse(String text) {
        Config c = new Config();
        if (text == null) return c;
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
            int h = v.indexOf('#');
            if (h >= 0) v = v.substring(0, h).trim();
            if (k.equals("dir_cw")) c.dirCw = !v.equals("0");
            else if (k.equals("dir_offset")) c.dirOffset = Guidance.toInt(v, 0);
            else if (k.equals("rht")) c.rightHandTraffic = !v.equals("0");
            else if (k.equals("bargraph")) c.bargraph = !v.equals("0");
            else if (k.equals("bargraph_m")) c.bargraphMeters = Guidance.toInt(v, 300);
            else if (k.equals("arrived_m")) c.arrivedMeters = Guidance.toInt(v, 30);
            else if (k.equals("stale_ms")) c.staleMs = Guidance.toInt(v, 600000);
            else if (k.equals("force_rg")) c.forceRg = !v.equals("0");
            else if (k.equals("force_info")) c.forceInfo = !v.equals("0");
            else if (k.equals("dest")) c.dest = !v.equals("0");
            else if (k.equals("probe")) c.probe = !v.equals("0");
            else if (k.equals("test")) c.test = Guidance.toInt(v, 0);
            else if (k.equals("leave")) c.leave = !v.equals("0");
            else if (k.equals("leave_ms")) c.leaveMs = Math.max(500, Math.min(10000, Guidance.toInt(v, 2000)));
            else if (k.equals("resend")) c.resend = !v.equals("0");
            else if (k.equals("resend_ms")) c.resendMs = Math.max(1000, Math.min(60000, Guidance.toInt(v, 3000)));
            else if (k.equals("rb_guess")) c.rbGuess = v.equals("1");
            else if (k.equals("rb_text")) c.rbText = !v.equals("0");
            else if (k.equals("predict")) c.predict = !v.equals("0");
            else if (k.equals("predict_lead_ms")) c.predictLeadMs = Math.max(0, Math.min(5000, Guidance.toInt(v, 1000)));
            else if (k.equals("gps_log") && v.length() > 0) c.gpsLog = v;
            else if (k.equals("log") && v.length() > 0) c.log = v;
        }
        return c;
    }
}
