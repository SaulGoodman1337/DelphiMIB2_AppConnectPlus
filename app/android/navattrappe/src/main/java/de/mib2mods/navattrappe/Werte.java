package de.mib2mods.navattrappe;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;

import java.util.ArrayList;
import java.util.List;

/** Liest die Kartenzeilen aus AppConnect+ (NavCardProvider, Spalten name/tta). */
final class Werte {
    static final Uri URI = Uri.parse("content://de.mib2mods.aafahrzeug.navkarte/slots");

    private Werte() {}

    /** Nie leer: ohne AppConnect+ bzw. ohne Werte kommt eine Hinweiszeile. */
    static List<String[]> lesen(Context ctx) {
        List<String[]> out = new ArrayList<>();
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(URI, null, null, null, null);
            if (c == null) {
                out.add(new String[] {"AppConnect+ fehlt", "--"});
                return out;
            }
            int iName = c.getColumnIndex("name");
            int iTta = c.getColumnIndex("tta");
            while (c.moveToNext() && out.size() < 3) {
                String n = iName >= 0 ? c.getString(iName) : null;
                String t = iTta >= 0 ? c.getString(iTta) : null;
                if (n != null) out.add(new String[] {n, t == null ? "" : t});
            }
        } catch (RuntimeException e) {
            out.clear();
            out.add(new String[] {"AppConnect+ Fehler", "--"});
            return out;
        } finally {
            if (c != null) c.close();
        }
        if (out.isEmpty()) out.add(new String[] {"Keine Fahrzeugwerte", "--"});
        return out;
    }
}
