package de.ov.callalarm;

import android.app.*;
import android.content.*;
import android.media.*;
import android.os.*;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;

/** Alarmton und Benachrichtigung, wenn ein Rufzeichen freigegeben wurde. */
public final class Alarm {
    static final String CHANNEL = "found";
    private static MediaPlayer current;
    private static CountDownLatch latch;

    private Alarm() { }

    public static File customFile(Context c) { return new File(c.getFilesDir(), "custom_sound"); }

    /** Spielt den gewählten Ton so oft wie eingestellt; kehrt erst nach dem Ende zurück. */
    public static void play(Context ctx) {
        SharedPreferences p = Store.prefs(ctx);
        String sound = p.getString("sound", "nebelhorn");
        final int repeats = Math.max(1, Math.min(5, p.getInt("repeats", 3)));
        vibrate(ctx);
        final CountDownLatch done = new CountDownLatch(1);
        MediaPlayer mp = new MediaPlayer();
        try {
            mp.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            source(ctx, mp, sound);
            final int[] count = {0};
            mp.setOnCompletionListener(m -> {
                synchronized (Alarm.class) {
                    if (current == m && ++count[0] < repeats) { m.start(); return; }
                }
                done.countDown();
            });
            mp.setOnErrorListener((m, what, extra) -> { done.countDown(); return true; });
            mp.prepare();
            synchronized (Alarm.class) {
                stop();
                current = mp;
                latch = done;
            }
            mp.start();
            done.await(75, TimeUnit.SECONDS);
        } catch (Exception ignored) {
            // kein Ton möglich: die Benachrichtigung bleibt
        } finally {
            synchronized (Alarm.class) { if (current == mp) { current = null; latch = null; } }
            try { mp.release(); } catch (Exception ignored) { }
        }
    }

    private static void source(Context ctx, MediaPlayer mp, String sound) throws Exception {
        if ("custom".equals(sound) && customFile(ctx).exists()) { mp.setDataSource(customFile(ctx).getPath()); return; }
        if ("alarm".equals(sound)) { mp.setDataSource(ctx, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)); return; }
        int id = "schiffshorn".equals(sound) ? R.raw.schiffshorn : "sirene".equals(sound) ? R.raw.sirene : R.raw.nebelhorn;
        try (android.content.res.AssetFileDescriptor afd = ctx.getResources().openRawResourceFd(id)) {
            mp.setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getLength());
        }
    }

    public static synchronized void stop() {
        if (current != null) {
            try { current.stop(); } catch (Exception ignored) { }
            current = null;
        }
        if (latch != null) { latch.countDown(); latch = null; }
    }

    @SuppressWarnings("deprecation")
    private static void vibrate(Context ctx) {
        try {
            Vibrator v = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
            if (v != null) v.vibrate(VibrationEffect.createWaveform(new long[]{0, 600, 300, 600, 300, 600}, -1));
        } catch (Exception ignored) { }
    }

    private static void ensureChannel(NotificationManager nm) {
        if (nm.getNotificationChannel(CHANNEL) != null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Rufzeichen freigegeben", NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription("Meldung, sobald ein überwachtes Rufzeichen bei der Bundesnetzagentur freigegeben wurde");
        ch.setSound(null, null); // der Ton wird von der App selbst abgespielt (Einstellungen)
        ch.enableVibration(false);
        nm.createNotificationChannel(ch);
    }

    @SuppressWarnings("deprecation")
    public static void notifyFound(Context ctx, String call, long when) {
        try {
            NotificationManager nm = ctx.getSystemService(NotificationManager.class);
            ensureChannel(nm);
            Intent open = new Intent(ctx, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pi = PendingIntent.getActivity(ctx, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            PendingIntent stop = PendingIntent.getBroadcast(ctx, 1, new Intent(ctx, StopReceiver.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            String date = new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMANY).format(new Date(when));
            String text = "Freigegeben am " + date + " – die Prüfung bei der Bundesnetzagentur war erfolgreich.";
            Notification n = new Notification.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_notify)
                .setContentTitle("Rufzeichen freigegeben: " + call)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(pi).setAutoCancel(true).setCategory(Notification.CATEGORY_ALARM)
                .setWhen(when).setShowWhen(true)
                .addAction(0, "Ton stoppen", stop)
                .build();
            nm.notify(Math.abs(call.hashCode()), n);
        } catch (Exception ignored) { }
    }

    /** "Ton stoppen" in der Benachrichtigung. */
    public static final class StopReceiver extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) { Alarm.stop(); }
    }
}
