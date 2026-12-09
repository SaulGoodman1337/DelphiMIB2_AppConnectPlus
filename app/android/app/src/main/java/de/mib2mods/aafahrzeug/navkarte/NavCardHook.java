package de.mib2mods.aafahrzeug.navkarte;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * LSPosed-Modul (Scope: com.google.android.projection.gearhead).
 *
 * Android Auto 18.3 liest die Navi-Vorschlaege als
 * com.google.android.apps.auto.sdk.nav.suggestion.NavigationSuggestion aus einem
 * Bundle (Schluessel "name", "formatted_tta", "traffic", "icon", "lat", "lng",
 * "intent", ...; docs/analysis/aa-wetterkachel-flags.md). Klassenname und Schluessel
 * sind nicht verschleiert. Der Hook setzt sich vor jede Methode der Klasse mit
 * Signatur (Bundle)V und ersetzt beim Einlesen "name" und "formatted_tta" durch
 * Zeilen aus [NavCardProvider]. Beim Schreiben (leeres Bundle) passiert nichts.
 *
 * Mehrere Vorschlaege kommen kurz hintereinander; ein Zaehler, der nach
 * BATCH_GAP_MS Ruhe neu beginnt, ordnet sie den Zeilen 0, 1, 2 zu. Ohne Zeilen
 * (Schalter aus, keine Werte, App nicht erreichbar) bleibt alles wie von Maps.
 * Antippen fuehrt weiter zum Maps-Ziel (Intent unveraendert).
 */
public class NavCardHook implements IXposedHookLoadPackage {
    private static final String AA = "com.google.android.projection.gearhead";
    private static final String SUGGESTION = "com.google.android.apps.auto.sdk.nav.suggestion.NavigationSuggestion";
    private static final Uri SLOTS = Uri.parse("content://de.mib2mods.aafahrzeug.navkarte/slots");
    private static final long BATCH_GAP_MS = 1500;
    private static final long CACHE_MS = 1000;

    private static long lastSeen;
    private static int index;
    private static long cacheAt;
    private static List<String[]> cache = new ArrayList<>();

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        if (!AA.equals(lpparam.packageName)) return;
        Class<?> cls;
        try {
            cls = Class.forName(SUGGESTION, false, lpparam.classLoader);
        } catch (Throwable t) {
            XposedBridge.log("AppConnect+ Navikarte: " + SUGGESTION + " fehlt (" + t + ")");
            return;
        }
        int n = 0;
        for (Method m : cls.getDeclaredMethods()) {
            Class<?>[] p = m.getParameterTypes();
            if (p.length == 1 && p[0] == Bundle.class && m.getReturnType() == void.class && !Modifier.isStatic(m.getModifiers())) {
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        try {
                            rewrite((Bundle) param.args[0]);
                        } catch (Throwable t) {
                            XposedBridge.log("AppConnect+ Navikarte: " + t);
                        }
                    }
                });
                n++;
            }
        }
        XposedBridge.log("AppConnect+ Navikarte: " + n + " Methode(n) in " + lpparam.processName + " gehakt");
    }

    private static synchronized void rewrite(Bundle b) {
        if (b == null || !b.containsKey("name")) return;
        long now = SystemClock.elapsedRealtime();
        if (now - lastSeen > BATCH_GAP_MS) index = 0;
        lastSeen = now;
        List<String[]> rows = rows(now);
        int i = index++;
        if (i >= rows.size()) return;
        b.putCharSequence("name", rows.get(i)[0]);
        b.putCharSequence("formatted_tta", rows.get(i)[1]);
    }

    private static List<String[]> rows(long now) {
        if (now - cacheAt < CACHE_MS) return cache;
        cacheAt = now;
        List<String[]> out = new ArrayList<>();
        Context ctx = app();
        if (ctx != null) {
            try (Cursor c = ctx.getContentResolver().query(SLOTS, null, null, null, null)) {
                while (c != null && c.moveToNext()) out.add(new String[]{c.getString(0), c.getString(1)});
            } catch (Throwable t) {
                // App nicht installiert/erreichbar: Karte bleibt original
            }
        }
        cache = out;
        return out;
    }

    private static Context app() {
        try {
            return (Context) Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null);
        } catch (Throwable t) {
            return null;
        }
    }
}
