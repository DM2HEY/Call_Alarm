package de.ov.callalarm;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.*;
import android.os.Build;
import android.os.SystemClock;

/**
 * Stündlicher Weckalarm. Anders als normale Hintergrundjobs wecken "AllowWhileIdle"-Alarme das Gerät
 * auch im Ruhezustand (Doze). Der Alarm startet einen kurzen Vordergrunddienst, der die Prüfung macht.
 */
public final class Scheduler {
    static final long INTERVAL = 60L * 60L * 1000L;

    private Scheduler() { }

    private static PendingIntent pending(Context c) {
        return PendingIntent.getBroadcast(c, 10, new Intent(c, CheckReceiver.class),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    public static void scheduleNext(Context c, long delayMs) {
        try {
            AlarmManager am = c.getSystemService(AlarmManager.class);
            long trigger = SystemClock.elapsedRealtime() + delayMs;
            boolean exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms();
            if (exact) {
                try {
                    am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, trigger, pending(c));
                } catch (SecurityException e) {
                    exact = false;
                    am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, trigger, pending(c));
                }
            } else {
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, trigger, pending(c));
            }
            Store.prefs(c).edit().putLong("nextAlarm", System.currentTimeMillis() + delayMs).putBoolean("exactAlarms", exact).apply();
        } catch (Exception e) {
            Store.prefs(c).edit().putString("jobError", "Weckalarm: " + e).apply();
        }
    }

    /** Einmalige Prüfung eines einzelnen Rufzeichens nach "delayMs". */
    public static void scheduleOnce(Context c, String call, long delayMs) {
        try {
            AlarmManager am = c.getSystemService(AlarmManager.class);
            PendingIntent pi = PendingIntent.getBroadcast(c, 100 + Math.abs(call.hashCode() % 100000),
                new Intent(c, CheckReceiver.class).putExtra("only", call), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            long trigger = SystemClock.elapsedRealtime() + delayMs;
            boolean exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms();
            try {
                if (exact) am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, trigger, pi);
                else am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, trigger, pi);
            } catch (SecurityException e) {
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, trigger, pi);
            }
        } catch (Exception e) {
            Store.prefs(c).edit().putString("jobError", "Weckalarm: " + e).apply();
        }
    }

    /** Beim Start der App: Alarm und Ersatz-Job sicherstellen. */
    public static void ensure(Context c) {
        long next = Store.prefs(c).getLong("nextAlarm", 0), now = System.currentTimeMillis();
        if (next == 0) scheduleNext(c, INTERVAL);
        else if (next < now - 5 * 60 * 1000L) scheduleNext(c, 60 * 1000L); // Alarm ist ausgefallen: bald prüfen
        CheckJob.schedule(c);
    }

    public static final class CheckReceiver extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            final Context app = c.getApplicationContext();
            final String only = i == null ? null : i.getStringExtra("only"); // Einmalprüfung eines neuen Rufzeichens
            if (only == null) scheduleNext(app, INTERVAL); // zuerst den nächsten Alarm setzen, damit die Kette nie abreißt
            if (Store.watching(app).isEmpty()) return;
            try {
                app.startForegroundService(new Intent(app, CheckService.class).putExtra("only", only));
            } catch (Exception e) {
                final PendingResult pr = goAsync();
                new Thread(() -> {
                    try { if (only != null) Checker.run(app, only); else Checker.runScheduled(app); }
                    catch (Exception ignored) { } finally { pr.finish(); }
                }).start();
            }
        }
    }
}
