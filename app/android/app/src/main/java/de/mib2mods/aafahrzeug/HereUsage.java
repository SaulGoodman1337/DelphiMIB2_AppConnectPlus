package de.mib2mods.aafahrzeug;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Monthly HERE usage read from the HERE account (Daniel 05.12.: "nicht zaehlen, sondern aus dem
 * Account extrahieren"), so the app stops using HERE before the free quota is exceeded. HERE itself
 * cannot enforce a hard transaction limit in the Base Plan.
 *
 * 1. OAuth 2.0 token: POST https://account.api.here.com/oauth2/token, grant_type=client_credentials,
 *    request signed OAuth-1.0-style with HMAC-SHA256 using the Access Key ID / Secret from the
 *    HERE "credentials.properties" (entered in the app, stored only on the phone, never logged).
 * 2. Usage API v2: GET https://usage.bam.api.here.com/v2/usage/realms/{orgId}?startDate=..&endDate=..
 *    (first of the month 00:00:00 UTC until now), Bearer token. Sum of usageValue over the items whose
 *    valueDriver is transactions (fallback: all LocationServices items).
 * Refreshed at most every 30 min while the speed-limit service runs; the value is kept in Prefs.
 */
public final class HereUsage {
    public static volatile String status = "";
    private static volatile boolean busy;
    private static volatile long lastTry;

    private HereUsage() {
    }

    static boolean configured() {
        de.mib2mods.aafahrzeug.core.Prefs p = de.mib2mods.aafahrzeug.core.Prefs.INSTANCE;
        return !p.getHereKeyId().isEmpty() && !p.getHereKeySecret().isEmpty() && !p.getHereOrg().isEmpty();
    }

    /** Applies the stored value to HereGate (call at service start and after settings change). */
    public static void apply() {
        de.mib2mods.aafahrzeug.core.Prefs p = de.mib2mods.aafahrzeug.core.Prefs.INSTANCE;
        HereGate.usage(p.getHereUsed(), p.getHereUsedMonth(), p.getHereLimit());
    }

    /** Text for the app, e.g. "HERE-Verbrauch Dezember: 1234 von 30000 frei (Grenze 25000), Stand 21:40". */
    public static String describe() {
        de.mib2mods.aafahrzeug.core.Prefs p = de.mib2mods.aafahrzeug.core.Prefs.INSTANCE;
        if (!configured()) return "Verbrauch: kein Kontozugang eingetragen, Monatsgrenze wird nicht ueberwacht";
        long u = p.getHereUsed();
        String m = p.getHereUsedMonth();
        String s = u < 0 || !m.equals(HereGate.month(System.currentTimeMillis())) ? "Verbrauch diesen Monat: noch nicht abgerufen"
            : String.format(Locale.GERMANY, "Verbrauch diesen Monat laut HERE-Konto: %d (Grenze %d), Stand %tR", u, p.getHereLimit(), p.getHereUsedAt());
        return s + (status.isEmpty() ? "" : " - " + status);
    }

    /** Starts a refresh on the executor if configured and the last try is older than 30 min (or force). */
    public static void maybeRefresh(java.util.concurrent.Executor ex, boolean force) {
        long now = System.currentTimeMillis();
        if (busy || !configured() || (!force && now - lastTry < 30 * 60_000L)) return;
        busy = true;
        lastTry = now;
        try {
            ex.execute(HereUsage::refresh);
        } catch (Exception e) {
            busy = false;
        }
    }

    private static void refresh() {
        de.mib2mods.aafahrzeug.core.Prefs p = de.mib2mods.aafahrzeug.core.Prefs.INSTANCE;
        try {
            String token = token(p.getHereKeyId(), p.getHereKeySecret());
            long now = System.currentTimeMillis();
            String month = HereGate.month(now);
            long sum = usage(token, p.getHereOrg(), month + "-01T00:00:00", fmt(now));
            p.setHereUsed(sum);
            p.setHereUsedMonth(month);
            p.setHereUsedAt(now);
            apply();
            status = HereGate.capped(now) ? "Grenze erreicht, HERE bis Monatsende aus" : "";
            de.mib2mods.aafahrzeug.core.AppLog.log("HERE-Verbrauch " + month + ": " + sum + " (Grenze " + p.getHereLimit() + ")");
        } catch (Exception e) {
            status = "Abruf fehlgeschlagen: " + scrub(String.valueOf(e.getMessage()));
            de.mib2mods.aafahrzeug.core.AppLog.log("HERE-Verbrauch: " + status);
        } finally {
            busy = false;
        }
    }

    static String fmt(long t) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT);
        f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        return f.format(new java.util.Date(t));
    }

    static String scrub(String m) {
        de.mib2mods.aafahrzeug.core.Prefs p = de.mib2mods.aafahrzeug.core.Prefs.INSTANCE;
        for (String k : new String[] { p.getHereKeySecret(), p.getHereKeyId(), p.getHereKey() })
            if (!k.isEmpty() && m != null) m = m.replace(k, "***");
        return m;
    }

    // ---- OAuth (pure parts are host-tested) ----

    static final String TOKEN_URL = "https://account.api.here.com/oauth2/token";

    static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8").replace("+", "%20").replace("*", "%2A").replace("%7E", "~");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** OAuth 1.0 signature base string: METHOD&enc(url)&enc(sorted k=v joined by &). */
    static String baseString(String method, String url, Map<String, String> params) {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, String> e : new TreeMap<>(params).entrySet()) {
            if (b.length() > 0) b.append('&');
            b.append(enc(e.getKey())).append('=').append(enc(e.getValue()));
        }
        return method + "&" + enc(url) + "&" + enc(b.toString());
    }

    static String sign(String base, String secret) throws Exception {
        javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
        mac.init(new javax.crypto.spec.SecretKeySpec((enc(secret) + "&").getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return java.util.Base64.getEncoder().encodeToString(mac.doFinal(base.getBytes(StandardCharsets.UTF_8)));
    }

    /** Authorization header for the token request. */
    static String authHeader(String keyId, String secret, String nonce, long ts) throws Exception {
        Map<String, String> o = new TreeMap<>();
        o.put("oauth_consumer_key", keyId);
        o.put("oauth_nonce", nonce);
        o.put("oauth_signature_method", "HMAC-SHA256");
        o.put("oauth_timestamp", String.valueOf(ts));
        o.put("oauth_version", "1.0");
        Map<String, String> all = new TreeMap<>(o);
        all.put("grant_type", "client_credentials");
        String sig = sign(baseString("POST", TOKEN_URL, all), secret);
        StringBuilder h = new StringBuilder("OAuth ");
        for (Map.Entry<String, String> e : o.entrySet()) h.append(e.getKey()).append("=\"").append(enc(e.getValue())).append("\",");
        h.append("oauth_signature=\"").append(enc(sig)).append('"');
        return h.toString();
    }

    private static String token(String keyId, String secret) throws Exception {
        byte[] r = new byte[12];
        new SecureRandom().nextBytes(r);
        StringBuilder nonce = new StringBuilder();
        for (byte x : r) nonce.append(String.format("%02x", x));
        HttpURLConnection c = de.mib2mods.aafahrzeug.core.Net.open(TOKEN_URL);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setConnectTimeout(8000);
        c.setReadTimeout(15000);
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        c.setRequestProperty("Authorization", authHeader(keyId, secret, nonce.toString(), System.currentTimeMillis() / 1000));
        try (OutputStream o = c.getOutputStream()) {
            o.write("grant_type=client_credentials".getBytes(StandardCharsets.UTF_8));
        }
        int code = c.getResponseCode();
        if (code != 200) throw new java.io.IOException(code == 401 ? "Kontozugang abgelehnt (HTTP 401, Access Key ID/Secret pruefen)" : "Token HTTP " + code);
        return new org.json.JSONObject(read(c.getInputStream())).getString("access_token");
    }

    private static long usage(String token, String org, String start, String end) throws Exception {
        double sum = 0, loc = 0;
        boolean any = false;
        int offset = 0;
        for (int page = 0; page < 20; page++) {
            String url = "https://usage.bam.api.here.com/v2/usage/realms/" + enc(org) + "?startDate=" + enc(start) + "&endDate=" + enc(end)
                + "&limit=100&offset=" + offset;
            HttpURLConnection c = de.mib2mods.aafahrzeug.core.Net.open(url);
            c.setConnectTimeout(8000);
            c.setReadTimeout(20000);
            c.setRequestProperty("Authorization", "Bearer " + token);
            c.setRequestProperty("X-Correlation-ID", "acp-" + System.currentTimeMillis());
            int code = c.getResponseCode();
            if (code != 200) throw new java.io.IOException(code == 403 ? "keine Berechtigung fuer Verbrauchsdaten (HTTP 403, Org-ID/Rolle pruefen)"
                : code == 404 ? "Org-ID unbekannt (HTTP 404)" : "Usage HTTP " + code);
            org.json.JSONObject j = new org.json.JSONObject(read(c.getInputStream()));
            org.json.JSONArray items = j.optJSONArray("items");
            if (items != null) for (int i = 0; i < items.length(); i++) {
                org.json.JSONObject it = items.getJSONObject(i);
                double v = it.optDouble("usageValue", 0);
                if (it.optString("valueDriver", "").toLowerCase(Locale.ROOT).startsWith("transaction")) {
                    sum += v;
                    any = true;
                }
                if ("LocationServices".equalsIgnoreCase(it.optString("category", ""))) loc += v;
            }
            int next = j.optInt("nextOffset", 0), last = j.optInt("lastOffset", 0);
            if (items == null || next <= offset || offset >= last) break;
            offset = next;
        }
        return Math.round(any ? sum : loc);
    }

    private static String read(InputStream in) throws Exception {
        try (InputStream i = in) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = i.read(buf)) > 0) b.write(buf, 0, n);
            return b.toString("UTF-8");
        }
    }
}
