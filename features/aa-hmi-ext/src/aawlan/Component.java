package aawlan;

import aahmi.Log;
import de.vw.mib.asl.framework.api.dsiproxy.DSIProxy;
import de.vw.mib.asl.framework.api.dsiproxy.DSIProxyFactory;
import de.vw.mib.asl.framework.api.framework.ASLFrameworkFactory;
import de.vw.mib.asl.framework.internal.framework.dsi.util.Utils;
import de.vw.mib.genericevents.Target;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import org.dsi.ifc.base.DSIBase;
import org.dsi.ifc.networking.DSIWLAN;

/**
 * WLAN-Aushandlung ueber den Tunnel (Thread "Hotspot per App und WLAN ueber Tunnel
 * aushandeln", 07.12.2026).
 *
 * Ablauf: AppConnect+ startet auf dem Handy einen Local-Only-Hotspot (zufaellige
 * SSID/Passwort, kein Root) und schickt die Zugangsdaten als Textnachricht durch den
 * bestehenden Tunnel (WASM-Hook mib2link mit MITM oder aa-proxy-Patch plain_link):
 *
 *   wlanap=<id> <enc> <ssid hex> <passwort hex> [p]
 *
 * Ab 10.12.2026 (Stock-Pixel mit dauerhaftem Hotspot): optionales fuenftes Feld "p" =
 * fester Handy-Hotspot. Das Netz wird verbunden und bleibt in der Liste bekannter Netze
 * (PhoneServer verbindet es danach bei jedem Start selbst, auch ohne Tunnel); es wird nie
 * als altes App-Hotspot-Netz geloescht und nicht in wlanap.last gemerkt.
 *
 * link.c im AndroidAuto-RC (seit RC43, unveraendert) schreibt jeden unbekannten
 * Schluessel nach /ramdisk/sdmods/aalink/<key>.txt, hier also aalink/wlanap.txt.
 * Diese Komponente liest die Datei (1x pro Sekunde, nur bei neuer id) und ruft dann
 * denselben DSI-Aufruf auf, den das VW-WLAN-Menue beim "Netzwerk manuell hinzufuegen"
 * sendet (StateWLANMain.connectWLAN):
 *
 *   DSIWLAN.requestConnectNetwork(ssid, bssid "", passwort, CRYPTOMODELS)
 *
 * Beleg MIBHMI.jar: StateWLANMain bei Ereignis "verbinden mit eingegebenem Netz"
 * ruft connectWLAN(hotspotToConnectNetworkName, "", hotspotToConnectNetworkKey,
 * hotspotToConnectSecurityLevel), Vorgabe Sicherheitsstufe 7 = CM_WPA2_AES_CCMP.
 * Der Dienst kommt wie im OEM aus DSIProxy.getService(Target 7800 = HsmTargetWLAN
 * .getDefaultTargetId(), DSIWLAN.class); die Antworten (responseConnectNetwork,
 * updateConnectedNetwork) gehen damit an die OEM-Zustandsmaschine, das VW-Menue
 * zeigt das Netz danach als verbunden/bekannt. PhoneServer (DSIWLANImpl,
 * "wlan_connect. MAC: %s, SSID: %s ...", addTrustedNw) verbindet und nimmt das Netz
 * in die Liste der bekannten Netze (WlanTrustedNws, max. TRUSTED_NW_SIZE_MAX) auf.
 *
 * Damit die Liste nicht mit zufaelligen Hotspot-Namen voll laeuft (PhoneServer loescht
 * sonst das aelteste Netz, z. B. den festen Handy-Hotspot), loescht die Komponente
 * das zuletzt von ihr eingetragene Netz (requestDeleteTrustedNetwork), sobald ein
 * neues kommt. Gemerkt in <card>/mods/log/wlanap.last.
 *
 * Rolle: Steht das Radio-WLAN auf Hotspot (ROLE_AP=1), stellt es auf Client (2) um
 * (setRole(2), wie StateWLANMain.setRoleClient), nur mit role=1 in mods/config/aawlan.cfg
 * (Standard 1) und nur, wenn updateRole eindeutig erkannt wurde.
 *
 * Kein Eingriff in AP-geschuetzte Dateien, nur DSI-Aufrufe wie aus dem VW-Menue.
 * Schalter: mods/config/schalter/WLAN_AUTO (Standard an, GEM: AA Bluetooth / WLAN).
 * Log: <card>/mods/log/wlanap.log (Passwort nur als Laenge), Status fuer die App:
 * /ramdisk/sdmods/aaapp/wlanap.txt (die App liest ram/aaapp/wlanap.txt).
 * Nach erfolgreicher Verbindung legt sie /ramdisk/sdmods/aaapp/wlan.kick an:
 * wlan.sh (WLAN_DIREKT) prueft dann sofort aaappd und die Firewall-Regeln statt
 * erst nach 30 s.
 */
public final class Component implements Runnable {
    static final String REQ = "/ramdisk/sdmods/aalink/wlanap.txt";
    static final String STATE_DIR = "/ramdisk/sdmods/aaapp";
    static final int TARGET = 7800;
    static final int ROLE_CLIENT = 2;
    static final int ENC_DEFAULT = 7;

    private DSIProxy proxy;
    private Tap tap;
    private int typeIdx = -1;
    private boolean on, roleSwitch, installed;
    private String lastId = "";
    private long lastMod;
    private int fails;

    /* laufender Auftrag */
    private String jobId, jobSsid, jobPsk;
    private boolean jobFixed;
    private int jobEnc, tries, respSeen = -1;
    private long jobStart, nextTry;
    private boolean connected;
    private final long t0 = System.currentTimeMillis();
    private final int[] logged = new int[Tap.MAX];

    public void run() {
        Log.i("aawlan v1 running (WLAN-Aushandlung ueber Tunnel)");
        long lastCfg = -100000;
        for (;;) {
            try {
                Thread.sleep(1000);
                long now = System.currentTimeMillis();
                if (now - lastCfg >= 10000) {
                    config();
                    lastCfg = now;
                }
                if (!installed) {
                    install();   /* Tap immer (passiv), wie aaapp: Rolle/Netze kommen nur beim Start */
                    installed = true;
                }
                logTap();
                if (!on) continue;
                request(now);
                job(now);
            } catch (Throwable e) {
                if (fails++ < 20) Log.w("aawlan", e);
            }
        }
    }

    private void config() {
        String root = Log.cardRoot();
        on = root != null && new File(c(root, "/mods/config/schalter/WLAN_AUTO", "")).exists();
        String path = Log.configPath("aawlan.cfg");
        String cfg = path == null ? null : aamedia.Component.read(path);
        roleSwitch = aaapp.Component.flag(cfg, "role", true);
    }

    private void install() {
        for (int tries = 0; proxy == null && tries < 30; tries++) {
            try {
                proxy = DSIProxyFactory.getDSIProxyAPI().getDSIProxy();
            } catch (Throwable e) {
            }
            if (proxy == null) try { Thread.sleep(2000); } catch (Throwable e) { }
        }
        if (proxy == null) {
            note("FEHLER: kein DSIProxy");
            return;
        }
        try {
            Class k = Class.forName("org.dsi.ifc.networking.DSIWLANListener");
            tap = new Tap();
            proxy.addListenerInterceptor(k, tap);
            try { typeIdx = Utils.getTypeIndex(k); } catch (Throwable e) { }
            Log.i("aawlan tap on DSIWLANListener");
        } catch (Throwable e) {
            Log.w("aawlan tap", e);
        }
    }

    /** Name einer Listener-Methode (Index des Interceptors), oder "#<n>". */
    private String name(int m) {
        try {
            if (typeIdx < 0 && tap != null && tap.typeName != null)
                typeIdx = Utils.getTypeIndex(Class.forName(tap.typeName));
            if (typeIdx >= 0) {
                String r = Utils.getRuntimeListenerMethodName(typeIdx, m);
                if (r != null && !r.equals("unknown")) return r;
            }
        } catch (Throwable e) {
        }
        return c("#", String.valueOf(m), "");
    }

    /** Jede neue WLAN-Meldung der OEM-Seite einmal ins Log (Rohdaten fuer den Test). */
    private void logTap() {
        if (tap == null) return;
        for (int m = 0; m < Tap.MAX; m++) {
            int n = tap.count[m];
            if (n == 0 || n == logged[m]) continue;
            logged[m] = n;
            note(c("DSIWLANListener ", name(m), c(" (", String.valueOf(n), c("x): ", aaapp.Component.describeAll(tap.all[m]), ""))));
        }
    }

    /** Index einer schon gesehenen Listener-Methode nach Namen, sonst -1. */
    private int idx(String method) {
        if (tap == null) return -1;
        for (int m = 0; m < Tap.MAX; m++)
            if (tap.count[m] > 0 && method.equals(name(m))) return m;
        return -1;
    }

    /** Letzte Argumente einer Listener-Methode nach Namen, sonst null. */
    private Object[] last(String method) {
        int m = idx(method);
        return m < 0 ? null : tap.all[m];
    }

    private void request(long now) {
        File f = new File(REQ);
        long mod = f.lastModified();
        if (mod == 0 || mod == lastMod) return;
        lastMod = mod;
        String t = aamedia.Component.read(REQ);
        if (t == null) return;
        String[] p = split(t.trim());
        if (p == null) {
            note(c("Auftrag unlesbar (", String.valueOf(t.trim().length()), " Zeichen), erwartet: <id> <enc> <ssid hex> <passwort hex>"));
            return;
        }
        if (p[0].equals(lastId)) return;   /* App wiederholt denselben Auftrag alle 20 s */
        String ssid = unhex(p[2]), psk = unhex(p[3]);
        int enc = ENC_DEFAULT;
        try { enc = Integer.parseInt(p[1]); } catch (Throwable e) { }
        if (ssid == null || ssid.length() == 0 || ssid.length() > 32 || psk == null || (psk.length() > 0 && (psk.length() < 8 || psk.length() > 63))) {
            note(c("Auftrag ", p[0], " abgelehnt: SSID/Passwort ungueltig"));
            status(p[0], "fehler", -1, "SSID/Passwort ungueltig");
            lastId = p[0];
            return;
        }
        lastId = p[0];
        jobId = p[0];
        jobSsid = ssid;
        jobPsk = psk;
        jobFixed = p.length > 4 && "p".equals(p[4]);
        jobEnc = psk.length() == 0 ? 1 : enc;
        tries = 0;
        int ri = idx("responseConnectNetwork");
        respSeen = ri < 0 ? 0 : tap.count[ri];
        connected = false;
        jobStart = now;
        nextTry = now;
        note(c("Auftrag ", jobId, jobFixed ? " = fester Handy-Hotspot" : " = App-Hotspot"));
        note(c("Auftrag ", jobId, c(": SSID '", ssid, c("' enc=", String.valueOf(jobEnc), c(" Passwort ", String.valueOf(psk.length()), " Zeichen")))));
        status(jobId, "empfangen", -1, ssid);
    }

    private void job(long now) {
        if (jobId == null) return;
        /* Erfolg: updateConnectedNetwork(ssid, mac, ..) mit unserer SSID */
        Object[] cn = last("updateConnectedNetwork");
        if (!connected && cn != null && cn.length > 0 && jobSsid.equals(cn[0])) {
            connected = true;
            note(c("VERBUNDEN mit '", jobSsid, c("' nach ", String.valueOf((now - jobStart) / 1000), " s")));
            status(jobId, "verbunden", 0, jobSsid);
            kick();
            if (jobFixed) {
                String old = recall();
                if (old != null && old.length() > 0 && !old.equals(jobSsid)) remember("");   /* altes App-Netz ist geloescht */
                note(c("fester Hotspot '", jobSsid, "' bleibt in den bekannten Netzen (Radio verbindet kuenftig selbst)"));
            } else remember(jobSsid);
            jobId = null;
            return;
        }
        int ri = idx("responseConnectNetwork");
        Object[] rsp = ri < 0 ? null : tap.all[ri];
        if (ri >= 0 && tap.count[ri] != respSeen && rsp != null && rsp.length >= 3 && jobSsid.equals(rsp[0]) && rsp[2] instanceof Integer) {
            respSeen = tap.count[ri];
            int r = ((Integer) rsp[2]).intValue();
            note(c("responseConnectNetwork '", jobSsid, c("' Ergebnis ", String.valueOf(r), c(" (", result(r), ")"))));
            status(jobId, r == 0 ? "antwort_ok" : "antwort_fehler", r, result(r));
            if (r == 0) kick();
        }
        if (now < nextTry) return;
        if (tries >= 4) {
            note(c("Auftrag ", jobId, " aufgegeben nach 4 Versuchen (siehe DSIWLANListener-Zeilen oben)"));
            status(jobId, "aufgegeben", -1, "keine Verbindung nach 4 Versuchen");
            jobId = null;
            return;
        }
        DSIWLAN w = service();
        if (w == null) {
            note("FEHLER: kein DSIWLAN-Dienst (Target 7800)");
            status(jobId, "fehler", -1, "kein DSIWLAN");
            nextTry = now + 10000;
            tries++;
            return;
        }
        if (tries == 0) {
            role(w);
            forgetOld(w, jobSsid);
        }
        tries++;
        nextTry = now + 15000;
        note(c("requestConnectNetwork '", jobSsid, c("' bssid='' enc=", String.valueOf(jobEnc), c(" Versuch ", String.valueOf(tries), ""))));
        status(jobId, "verbinde", -1, c("Versuch ", String.valueOf(tries), ""));
        w.requestConnectNetwork(jobSsid, "", jobPsk, jobEnc);
    }

    /** ROLE_AP -> ROLE_CLIENT, nur mit role=1 und eindeutig erkannter Rolle. */
    private void role(DSIWLAN w) {
        Object[] r = last("updateRole");
        if (r == null || r.length == 0 || !(r[0] instanceof Integer)) {
            note("Rolle unbekannt (updateRole nicht gesehen), Rolle bleibt");
            return;
        }
        int v = ((Integer) r[0]).intValue();
        if (v == ROLE_CLIENT) return;
        if (!roleSwitch) {
            note(c("Rolle ist ", String.valueOf(v), " (nicht Client), role=0 in aawlan.cfg: bleibt"));
            return;
        }
        note(c("Rolle ", String.valueOf(v), " -> setRole(2) Client"));
        w.setRole(ROLE_CLIENT);
        try { Thread.sleep(3000); } catch (Throwable e) { }
    }

    /** Vorher von uns eingetragenes Hotspot-Netz aus der Liste bekannter Netze loeschen. */
    private void forgetOld(DSIWLAN w, String now) {
        String old = recall();
        if (old == null || old.length() == 0 || old.equals(now)) return;
        String mac = "";
        Object[] tn = last("updateTrustedNetworks");
        if (tn != null && tn.length >= 2 && tn[0] instanceof String[] && tn[1] instanceof String[]) {
            String[] n = (String[]) tn[0], a = (String[]) tn[1];
            boolean found = false;
            for (int i = 0; i < n.length && i < a.length; i++)
                if (old.equals(n[i])) { mac = a[i] == null ? "" : a[i]; found = true; }
            if (!found) {
                note(c("altes Hotspot-Netz '", old, "' nicht mehr in der Liste"));
                return;
            }
        }
        note(c("loesche altes Hotspot-Netz '", old, c("' (", mac, ")")));
        w.requestDeleteTrustedNetwork(old, mac);
    }

    private DSIWLAN service() {
        if (proxy == null) return null;
        Target t = null;
        try {
            t = ASLFrameworkFactory.getASLFrameworkAPI().getServices().getGenericEvents().getEventDispatcher().getTarget(TARGET);
        } catch (Throwable e) {
        }
        if (t == null) return null;
        try {
            DSIBase s = proxy.getService(t, DSIWLAN.class);
            if (s instanceof DSIWLAN) return (DSIWLAN) s;
        } catch (Throwable e) {
            Log.w("aawlan getService", e);
        }
        try {   /* Fallback: oeffentliches Feld HsmTargetWLAN.dsiWLANService */
            Field f = t.getClass().getField("dsiWLANService");
            Object o = f.get(t);
            if (o instanceof DSIWLAN) return (DSIWLAN) o;
        } catch (Throwable e) {
        }
        return null;
    }

    static String result(int r) {
        switch (r) {
            case 0: return "OK";
            case 1: return "nicht unterstuetzt";
            case 2: return "ungueltiger Parameter";
            case 3: return "zu frueh (WLAN noch nicht bereit)";
            case 4: return "falsches Passwort";
            case 5: return "abgebrochen";
            case 6: return "allgemeiner Fehler";
            case 7: return "Passwort noetig";
            case 8: return "Zeitueberschreitung";
            case 9: return "Sicherheitsproblem";
            default: return "unbekannt";
        }
    }

    /** "<id> <enc> <hex> <hex> [p]" -> 4 oder 5 Teile, sonst null. */
    static String[] split(String t) {
        String[] p = new String[5];
        int pos = 0;
        for (int i = 0; i < 5; i++) {
            while (pos < t.length() && t.charAt(pos) == ' ') pos++;
            int e = t.indexOf(' ', pos);
            if (e < 0) e = t.length();
            p[i] = t.substring(pos, e);
            pos = e;
        }
        if (p[0].length() == 0 || p[2].length() == 0) return null;
        if (p[4].length() == 0) {
            String[] q = new String[4];
            System.arraycopy(p, 0, q, 0, 4);
            return q;
        }
        return p;
    }

    /** Hex (UTF-8-Bytes) -> Text; "-" oder leer = leer; null bei Fehler. */
    static String unhex(String h) {
        if (h == null) return null;
        if (h.length() == 0 || h.equals("-")) return "";
        if ((h.length() & 1) != 0) return null;
        byte[] b = new byte[h.length() / 2];
        for (int i = 0; i < b.length; i++) {
            int hi = Character.digit(h.charAt(2 * i), 16), lo = Character.digit(h.charAt(2 * i + 1), 16);
            if (hi < 0 || lo < 0) return null;
            b[i] = (byte) ((hi << 4) | lo);
        }
        try {
            return new String(b, "UTF-8");
        } catch (Throwable e) {
            return null;
        }
    }

    private void kick() {
        write(STATE_DIR, "wlan.kick", "1\n");
    }

    private void status(String id, String state, int res, String text) {
        StringBuffer s = new StringBuffer();
        s.append("id=").append(id).append('\n');
        s.append("state=").append(state).append('\n');
        s.append("res=").append(res).append('\n');
        s.append("text=").append(text == null ? "" : text.replace('\n', ' ')).append('\n');
        s.append("ts=").append((System.currentTimeMillis() - t0) / 1000).append('\n');
        write(STATE_DIR, "wlanap.txt", s.toString());
    }

    private String lastFile() {
        String r = Log.cardRoot();
        return r == null ? null : c(r, "/mods/log/wlanap.last", "");
    }

    private void remember(String ssid) {
        String p = lastFile();
        if (p == null) return;
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(p);
            out.write(c(ssid, "\n", "").getBytes("UTF-8"));
        } catch (Throwable e) {
        } finally {
            try { if (out != null) out.close(); } catch (Throwable e) { }
        }
    }

    private String recall() {
        String p = lastFile();
        String t = p == null ? null : aamedia.Component.read(p);
        return t == null ? null : t.trim();
    }

    /** Eine Zeile nach <card>/mods/log/wlanap.log und hmi-ext.log (selten, nur Ereignisse). */
    private void note(String msg) {
        Log.i2("aawlan ", msg);
        String r = Log.cardRoot();
        if (r == null) return;
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(c(r, "/mods/log/wlanap.log", ""), true);
            StringBuffer s = new StringBuffer();
            s.append((System.currentTimeMillis() - t0) / 1000).append(' ').append(msg).append('\n');
            out.write(s.toString().getBytes("UTF-8"));
        } catch (Throwable e) {
        } finally {
            try { if (out != null) out.close(); } catch (Throwable e) { }
        }
    }

    private static void write(String dir, String name, String text) {
        new File(dir).mkdirs();
        File tmp = new File(dir, c(name, ".tmp", ""));
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(tmp);
            out.write(text.getBytes("UTF-8"));
            out.close();
            out = null;
            File dst = new File(dir, name);
            dst.delete();
            tmp.renameTo(dst);
        } catch (Throwable e) {
        } finally {
            try { if (out != null) out.close(); } catch (Throwable e) { }
        }
    }

    static String c(String a, String b, String d) {
        StringBuffer s = new StringBuffer(a);
        s.append(b);
        s.append(d);
        return s.toString();
    }
}
