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
    private static AudioTrack track;
    private static CountDownLatch latch;

    // Morsealphabet A–Z und 0–9
    private static final String[] LETTERS = {".-", "-...", "-.-.", "-..", ".", "..-.", "--.", "....", "..", ".---", "-.-", ".-..", "--",
        "-.", "---", ".--.", "--.-", ".-.", "...", "-", "..-", "...-", ".--", "-..-", "-.--", "--.."};
    private static final String[] DIGITS = {"-----", ".----", "..---", "...--", "....-", ".....", "-....", "--...", "---..", "----."};
    private static final int CW_RATE = 16000, CW_WPM = 15, CW_PITCH = 650; // mittleres Tempo: 15 Wörter pro Minute

    private Alarm() { }

    public static synchronized boolean isPlaying() { return current != null || track != null; }

    /** Versucht, die App nach vorn zu holen. Android erlaubt das aus dem Hintergrund nicht immer; ohne Erfolg bleibt der Ton. */
    public static void bringToFront(Context ctx) {
        try {
            ctx.startActivity(new Intent(ctx, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        } catch (Exception ignored) { }
    }

    public static File customFile(Context c) { return new File(c.getFilesDir(), "custom_sound"); }

    public static void play(Context ctx) { play(ctx, null); }

    /** Spielt den gewählten Ton so oft wie eingestellt; kehrt erst nach dem Ende zurück. "calls" sind die freigegebenen Rufzeichen (für den CW-Ton). */
    public static void play(Context ctx, List<String> calls) {
        SharedPreferences p = Store.prefs(ctx);
        String sound = p.getString("sound", "nebelhorn");
        final int repeats = Math.max(1, Math.min(5, p.getInt("repeats", 3)));
        vibrate(ctx);
        if ("cw".equals(sound)) { playCw(ctx, calls, repeats); return; }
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
            MainActivity.notifyChanged();
            done.await(75, TimeUnit.SECONDS);
        } catch (Exception ignored) {
            // kein Ton möglich: die Benachrichtigung bleibt
        } finally {
            synchronized (Alarm.class) { if (current == mp) { current = null; latch = null; } }
            try { mp.release(); } catch (Exception ignored) { }
            MainActivity.notifyChanged();
        }
    }

    /** Das Rufzeichen als Morsetelegrafie (CW), "repeats" mal hintereinander. */
    private static void playCw(Context ctx, List<String> calls, int repeats) {
        List<String> list = new ArrayList<>();
        if (calls != null) list.addAll(calls);
        if (list.isEmpty()) list.addAll(Store.watching(ctx));
        if (list.isEmpty()) list.add("DL1ABC"); // Hörprobe ohne eingetragenes Rufzeichen
        short[] pcm = morse(list, repeats);
        final CountDownLatch done = new CountDownLatch(1);
        AudioTrack t = null;
        try {
            t = new AudioTrack(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
                new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(CW_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
                pcm.length * 2, AudioTrack.MODE_STATIC, AudioManager.AUDIO_SESSION_ID_GENERATE);
            t.write(pcm, 0, pcm.length);
            synchronized (Alarm.class) {
                stop();
                track = t;
                latch = done;
            }
            t.play();
            MainActivity.notifyChanged();
            done.await(pcm.length * 1000L / CW_RATE + 2000, TimeUnit.MILLISECONDS);
        } catch (Exception ignored) {
            // kein Ton möglich: die Benachrichtigung bleibt
        } finally {
            synchronized (Alarm.class) { if (track == t) { track = null; latch = null; } }
            if (t != null) { try { t.stop(); } catch (Exception ignored) { } try { t.release(); } catch (Exception ignored) { } }
            MainActivity.notifyChanged();
        }
    }

    /** Erzeugt den Morseton (16 Bit, mono). Punkt = 1 Einheit, Strich = 3, Zeichenpause = 3, Wortpause = 7. */
    static short[] morse(List<String> calls, int repeats) {
        final int unit = CW_RATE * 1200 / CW_WPM / 1000; // Abtastwerte pro Einheit
        final int ramp = CW_RATE / 200;                   // 5 ms weich ein- und ausblenden
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        for (int r = 0; r < repeats; r++) {
            for (int c = 0; c < calls.size(); c++) {
                String call = calls.get(c);
                for (int i = 0; i < call.length(); i++) {
                    char ch = call.charAt(i);
                    String code = ch >= 'A' && ch <= 'Z' ? LETTERS[ch - 'A'] : ch >= '0' && ch <= '9' ? DIGITS[ch - '0'] : null;
                    if (code == null) continue;
                    for (int k = 0; k < code.length(); k++) {
                        int n = (code.charAt(k) == '-' ? 3 : 1) * unit;
                        for (int j = 0; j < n; j++) {
                            double env = Math.min(1.0, Math.min(j, n - 1 - j) / (double) ramp);
                            short v = (short) (Math.sin(2 * Math.PI * CW_PITCH * j / CW_RATE) * 26000 * env);
                            out.write(v & 0xFF); out.write((v >> 8) & 0xFF);
                        }
                        silence(out, k < code.length() - 1 ? unit : 0);
                    }
                    silence(out, i < call.length() - 1 ? 3 * unit : 0);
                }
                silence(out, 7 * unit);
            }
            if (r < repeats - 1) silence(out, 7 * unit);
        }
        byte[] b = out.toByteArray();
        short[] pcm = new short[b.length / 2];
        for (int i = 0; i < pcm.length; i++) pcm[i] = (short) ((b[2 * i] & 0xFF) | (b[2 * i + 1] << 8));
        return pcm;
    }

    private static void silence(java.io.ByteArrayOutputStream out, int samples) {
        for (int i = 0; i < samples * 2; i++) out.write(0);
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
        if (track != null) {
            try { track.stop(); } catch (Exception ignored) { }
            track = null;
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
