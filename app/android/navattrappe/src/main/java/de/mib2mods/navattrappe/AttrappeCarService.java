package de.mib2mods.navattrappe;

import android.content.Intent;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.car.app.CarAppService;
import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.Session;
import androidx.car.app.model.Pane;
import androidx.car.app.model.PaneTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;
import androidx.car.app.validation.HostValidator;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;

import java.util.List;

/**
 * Sichtbarer Teil der Attrappe in AA: zeigt dieselben Werte wie die Vorschlagskarte.
 * Nur noetig, damit AA die App als Navigations-App fuehrt (Kategorie NAVIGATION).
 */
public class AttrappeCarService extends CarAppService {
    @NonNull
    @Override
    public HostValidator createHostValidator() {
        return HostValidator.ALLOW_ALL_HOSTS_VALIDATOR;
    }

    @NonNull
    @Override
    public Session onCreateSession() {
        return new Session() {
            @NonNull
            @Override
            public Screen onCreateScreen(@NonNull Intent intent) {
                return new WerteScreen(getCarContext());
            }

            @Override
            public void onNewIntent(@NonNull Intent intent) {
                // Tipp auf die Vorschlagskarte: nichts zu navigieren
            }
        };
    }

    static final class WerteScreen extends Screen {
        private final Handler h = new Handler(Looper.getMainLooper());
        private final Runnable tick = new Runnable() {
            @Override
            public void run() {
                invalidate();
                h.postDelayed(this, 10000);
            }
        };

        WerteScreen(CarContext ctx) {
            super(ctx);
            getLifecycle().addObserver(new DefaultLifecycleObserver() {
                @Override
                public void onStart(@NonNull LifecycleOwner owner) {
                    h.postDelayed(tick, 10000);
                }

                @Override
                public void onStop(@NonNull LifecycleOwner owner) {
                    h.removeCallbacks(tick);
                }
            });
        }

        @NonNull
        @Override
        public Template onGetTemplate() {
            Pane.Builder pane = new Pane.Builder();
            List<String[]> rows = Werte.lesen(getCarContext());
            for (String[] r : rows) {
                pane.addRow(new Row.Builder().setTitle(r[0]).addText(r[1].isEmpty() ? "--" : r[1]).build());
            }
            return new PaneTemplate.Builder(pane.build())
                    .setTitle("AC+ Kartenwerte")
                    .build();
        }
    }
}
