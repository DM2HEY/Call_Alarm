package de.ov.callalarm;

import android.app.*;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.*;

/** Kurzer Vordergrunddienst für die stündliche Prüfung; Android lässt ihn auch im Ruhezustand laufen. */
public class CheckService extends Service {
    static final String CHANNEL = "service";

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Prüfung läuft", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Kurze Anzeige, solange die stündliche Prüfung läuft");
            nm.createNotificationChannel(ch);
        }
        Notification n = new Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_notify)
            .setContentTitle("Call Alarm prüft Rufzeichen …").setOngoing(true).build();
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(2, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            else startForeground(2, n);
        } catch (Exception e) {
            stopSelf();
            return START_NOT_STICKY;
        }
        final String only = intent == null ? null : intent.getStringExtra("only");
        final PowerManager.WakeLock wl = ((PowerManager) getSystemService(POWER_SERVICE))
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "callalarm:check");
        wl.acquire(10 * 60 * 1000L);
        new Thread(() -> {
            try {
                if (only != null) Checker.run(getApplicationContext(), only); else Checker.runScheduled(getApplicationContext());
            } catch (Exception ignored) { }
            finally {
                if (wl.isHeld()) wl.release();
                stopForeground(true);
                stopSelf();
            }
        }).start();
        return START_NOT_STICKY;
    }
}
