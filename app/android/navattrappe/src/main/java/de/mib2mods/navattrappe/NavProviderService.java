package de.mib2mods.navattrappe;

import android.app.Service;
import android.content.Intent;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.util.Log;

import java.util.Arrays;
import java.util.List;

/**
 * Navi-Anbieter fuer Android Auto 18.3 ohne Google-SDK: die Binder-Protokolle sind aus
 * dem AA-Bytecode nachgebaut (Proxys Lqnw/Lqoc, Stub Lqoa, Aufrufer Lnob/Lnnq).
 *
 * INavigationProvider:
 *   1 getProviderConfig -> NavigationProviderConfig {MIN_VERSION, MAX_VERSION}
 *     (AA verlangt MIN <= 1 und MAX > 0, Version = min(1, MAX))
 *   2 registerClient(NavigationClientConfig)        mit Antwort
 *   3 setClientMode(ClientMode)                     oneway
 *   4 stop()                                        mit Antwort
 *   5 getNavigationStateManager() -> Binder|null   (null = keine Zielfuehrung)
 *   6 getNavigationSuggestionManager() -> Binder
 * INavigationSuggestionManager (alle oneway):
 *   1 registerCallback(INavigationSuggestionCallback), 3 requestSuggestionUpdates,
 *   4 stopSuggestionUpdates, 2 unbenutzt
 * INavigationSuggestionCallback:
 *   1 onSuggestions(NavigationSuggestion[])  = writeTypedArray, jedes Element writeBundle
 * Bundleable-Format = Parcel.writeBundle(Bundle), Schluessel aus NavigationSuggestion.e().
 */
public class NavProviderService extends Service {
    static final String TAG = "NavAttrappe";
    static final String D_PROVIDER = "com.google.android.apps.auto.sdk.nav.INavigationProvider";
    static final String D_SUGG_MGR = "com.google.android.apps.auto.sdk.nav.suggestion.INavigationSuggestionManager";
    static final String D_SUGG_CB = "com.google.android.apps.auto.sdk.nav.suggestion.INavigationSuggestionCallback";
    static final long TAKT_MS = 5000;
    static final long MAX_STILL_MS = 60000;

    private HandlerThread thread;
    private Handler handler;
    private volatile IBinder callback;
    private volatile boolean aktiv;
    private List<String[]> zuletzt;
    private long zuletztMs;

    private final Binder suggestionManager = new Binder() {
        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            if (code == INTERFACE_TRANSACTION) {
                reply.writeString(D_SUGG_MGR);
                return true;
            }
            data.enforceInterface(D_SUGG_MGR);
            switch (code) {
                case 1:
                    callback = data.readStrongBinder();
                    Log.i(TAG, "registerCallback " + callback);
                    return true;
                case 3:
                    Log.i(TAG, "requestSuggestionUpdates");
                    aktiv = true;
                    zuletzt = null;
                    handler.removeCallbacks(takt);
                    handler.post(takt);
                    return true;
                case 4:
                    Log.i(TAG, "stopSuggestionUpdates");
                    aktiv = false;
                    handler.removeCallbacks(takt);
                    return true;
                default:
                    Log.i(TAG, "SuggestionManager code " + code + " ignoriert");
                    return true;
            }
        }
    };

    private final Binder provider = new Binder() {
        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            if (code == INTERFACE_TRANSACTION) {
                reply.writeString(D_PROVIDER);
                return true;
            }
            data.enforceInterface(D_PROVIDER);
            Log.i(TAG, "Provider code " + code);
            switch (code) {
                case 1: {
                    Bundle b = new Bundle();
                    b.putInt("MIN_VERSION", 1);
                    b.putInt("MAX_VERSION", 1);
                    reply.writeNoException();
                    reply.writeInt(1);
                    reply.writeBundle(b);
                    return true;
                }
                case 2:
                    if (reply != null) reply.writeNoException();
                    return true;
                case 3:
                    return true;
                case 4:
                    aktiv = false;
                    handler.removeCallbacks(takt);
                    if (reply != null) reply.writeNoException();
                    return true;
                case 5:
                    reply.writeNoException();
                    reply.writeStrongBinder(null);
                    return true;
                case 6:
                    reply.writeNoException();
                    reply.writeStrongBinder(suggestionManager);
                    return true;
                default:
                    return super.onTransact(code, data, reply, flags);
            }
        }
    };

    private final Runnable takt = new Runnable() {
        @Override
        public void run() {
            if (!aktiv) return;
            senden();
            handler.postDelayed(this, TAKT_MS);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        thread = new HandlerThread("navattrappe");
        thread.start();
        handler = new Handler(thread.getLooper());
    }

    @Override
    public IBinder onBind(Intent intent) {
        Log.i(TAG, "onBind " + intent);
        return provider;
    }

    @Override
    public boolean onUnbind(Intent intent) {
        aktiv = false;
        callback = null;
        handler.removeCallbacks(takt);
        return false;
    }

    @Override
    public void onDestroy() {
        aktiv = false;
        thread.quitSafely();
        super.onDestroy();
    }

    private void senden() {
        IBinder cb = callback;
        if (cb == null) return;
        List<String[]> rows = Werte.lesen(this);
        long now = System.currentTimeMillis();
        if (zuletzt != null && gleich(zuletzt, rows) && now - zuletztMs < MAX_STILL_MS) return;
        Parcel p = Parcel.obtain();
        try {
            p.writeInterfaceToken(D_SUGG_CB);
            p.writeInt(rows.size());
            for (String[] r : rows) {
                p.writeInt(1);
                p.writeBundle(vorschlag(r[0], r[1]));
            }
            cb.transact(1, p, null, IBinder.FLAG_ONEWAY);
            zuletzt = rows;
            zuletztMs = now;
        } catch (RemoteException | RuntimeException e) {
            Log.w(TAG, "onSuggestions fehlgeschlagen", e);
            callback = null;
        } finally {
            p.recycle();
        }
    }

    /** Ein NavigationSuggestion-Bundle wie NavigationSuggestion.e() es schreibt. */
    static Bundle vorschlag(String name, String tta) {
        Bundle b = new Bundle();
        b.putCharSequence("name", name);
        b.putCharSequence("route", null);
        b.putParcelable("intent", new Intent("androidx.car.app.action.NAVIGATE",
                Uri.parse("geo:0,0?q=AppConnect")).setPackage("com.locnall.KimGiSa"));
        b.putCharSequence("address", null);
        // Double.MAX_VALUE = "keine Koordinate" (Standardwert im AA-Konstruktor)
        b.putDouble("lat", Double.MAX_VALUE);
        b.putDouble("lng", Double.MAX_VALUE);
        b.putCharSequence("formatted_tta", tta);
        b.putInt("sec_to_dest", 0);
        b.putInt("traffic", 0);
        return b;
    }

    static boolean gleich(List<String[]> a, List<String[]> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) if (!Arrays.equals(a.get(i), b.get(i))) return false;
        return true;
    }
}
