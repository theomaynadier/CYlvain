package fr.cytech.chronocydera;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.provider.Settings;

import fr.cytech.chronocydera.data.Store;
import fr.cytech.chronocydera.data.Tracker;

import java.io.File;

/** Contient le Store et le Tracker uniques du processus (partagés par l'activité et le service). */
public class App extends Application {
    public static final String DEFAULT_DIR = "/storage/emulated/0/ChronoSemestre/CYlvain";
    private static App inst;
    private Store store;
    private Tracker tracker;
    /** Secondes récupérées d'un chrono interrompu au démarrage (affiché comme sur PC). */
    public int recovered;

    @Override public void onCreate() {
        super.onCreate();
        inst = this;
    }

    public static App get() { return inst; }

    public SharedPreferences prefs() { return getSharedPreferences("chrono", Context.MODE_PRIVATE); }

    public String dir() { return prefs().getString("dir", DEFAULT_DIR); }

    public String device() {
        String id = Settings.Secure.getString(getContentResolver(), Settings.Secure.ANDROID_ID);
        if (id == null) id = "00000000";
        return "phone-" + id.substring(0, Math.min(8, id.length())).toLowerCase();
    }

    /** À appeler une fois le droit d'accès accordé. Récupère un éventuel chrono interrompu (une seule fois). */
    public synchronized Tracker tracker() {
        String d = dir();
        if (tracker == null || !store.root.getPath().equals(d)) {
            if (tracker != null && tracker.running) return tracker; // pas de changement de dossier en cours de chrono
            store = new Store(new File(d), device());
            store.ensureDirs();
            tracker = new Tracker(store, SystemClock::elapsedRealtime);
            recovered = tracker.recover();
        }
        return tracker;
    }

    public Store store() { return tracker().store(); }
}
