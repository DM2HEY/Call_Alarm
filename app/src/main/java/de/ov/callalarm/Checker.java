package de.ov.callalarm;

import android.content.Context;
import java.net.UnknownHostException;
import java.util.*;
import org.json.JSONObject;

/** Fragt die Rufzeichen bei der Bundesnetzagentur ab und löst bei Freigabe den Alarm aus. */
public final class Checker {
    private Checker() { }

    /** Geplante Prüfung (Alarm oder Ersatz-Job): überspringt, wenn gerade erst geprüft wurde. */
    public static synchronized int runScheduled(Context ctx) {
        if (System.currentTimeMillis() - Store.prefs(ctx).getLong("lastRun", 0) < 20 * 60 * 1000L) return 0;
        return run(ctx, null);
    }

    /**
     * Prüft alle überwachten Rufzeichen (oder nur "only"). Ein leeres Ergebnis bedeutet: noch nicht freigegeben,
     * dann wird nur der Zeitpunkt gespeichert. Gibt die Zahl neu freigegebener Rufzeichen zurück.
     */
    public static synchronized int run(Context ctx, String only) {
        List<String> found = new ArrayList<>();
        boolean first = true;
        for (String call : Store.watching(ctx)) {
            if (only != null && !only.equals(call)) continue;
            if (!first) { try { Thread.sleep(1500); } catch (InterruptedException e) { break; } }
            first = false;
            final long now = System.currentTimeMillis();
            try {
                final Map<String, String> entry = Core.bnetzaCheck(Core.BNETZA, call);
                if (entry == null) {
                    Store.modify(ctx, call, o -> o.put("lastCheck", now).put("lastOk", now).put("error", ""));
                } else {
                    Store.modify(ctx, call, o -> o.put("state", "free").put("foundAt", now).put("lastCheck", now)
                        .put("lastOk", now).put("error", "").put("entry", new JSONObject(entry)));
                    found.add(call);
                }
            } catch (Exception e) {
                final String msg = e instanceof UnknownHostException ? "Keine Internetverbindung."
                    : e.getMessage() == null ? e.toString() : e.getMessage();
                try { Store.modify(ctx, call, o -> o.put("lastCheck", now).put("error", msg)); } catch (Exception ignored) { }
            }
        }
        if (only == null) Store.prefs(ctx).edit().putLong("lastRun", System.currentTimeMillis()).apply();
        long at = System.currentTimeMillis();
        for (String call : found) Alarm.notifyFound(ctx, call, at);
        MainActivity.notifyChanged();
        if (!found.isEmpty()) {
            Alarm.bringToFront(ctx);
            Alarm.play(ctx, found);
        }
        return found.size();
    }
}
