package fr.cytech.chronosemestre;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import fr.cytech.chronosemestre.data.Tracker;

/** Service au premier plan : garde le processus vivant écran éteint et checkpoint l'état toutes les 10 s. */
public class TimerService extends Service {
    static final String ACTION_START = "start", ACTION_PAUSE = "pause";
    private static final String CHANNEL = "chrono";
    private static final int ID = 1;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            Tracker t = App.get().tracker();
            if (!t.running) { finish(); return; }
            t.checkpoint();
            h.postDelayed(this, 10_000);
        }
    };

    static void startChrono(Context c) {
        Intent i = new Intent(c, TimerService.class).setAction(ACTION_START);
        c.startForegroundService(i);
    }

    static void pauseChrono(Context c) {
        App.get().tracker().stop();
        c.stopService(new Intent(c, TimerService.class));
    }

    /** Met à jour la notification (passage en mode discret / normal). */
    static void refresh(Context c) {
        if (App.get().tracker().running) startChrono(c);
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        Tracker t = App.get().tracker();
        String action = intent == null ? null : intent.getAction();
        if (ACTION_PAUSE.equals(action)) { t.stop(); finish(); return START_NOT_STICKY; }
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Chrono en cours", NotificationManager.IMPORTANCE_LOW));
        Notification n = build(t);
        if (Build.VERSION.SDK_INT >= 34) startForeground(ID, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(ID, n);
        if (!t.running) { finish(); return START_NOT_STICKY; }
        h.removeCallbacks(tick);
        h.postDelayed(tick, 10_000);
        return START_NOT_STICKY;
    }

    private void finish() {
        h.removeCallbacks(tick);
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private Notification build(Tracker t) {
        int fl = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), fl);
        PendingIntent pause = PendingIntent.getService(this, 1,
                new Intent(this, TimerService.class).setAction(ACTION_PAUSE), fl);
        Notification.Action a = new Notification.Action.Builder(
                Icon.createWithResource(this, R.drawable.ic_pause), "Pause", pause).build();
        boolean stealth = App.get().prefs().getBoolean("stealth", false);
        String subj = stealth ? "Terminal" : t.subject == null ? "Chrono" : t.subject;
        String part = stealth || t.part == null ? "" : " · " + t.part;
        String sem = t.semester == null ? "" : " · " + t.semester;
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_timer)
                .setColor(0xFFE95420)
                .setContentTitle(subj + part)
                .setContentText(stealth ? "~/Documents" : "Chrono en cours" + sem)
                .setUsesChronometer(true)
                .setShowWhen(true)
                .setWhen(t.running ? t.startWallMs : System.currentTimeMillis())
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_PROGRESS)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setContentIntent(open)
                .addAction(a)
                .build();
    }

    @Override public void onDestroy() {
        h.removeCallbacks(tick);
        super.onDestroy();
    }
}
