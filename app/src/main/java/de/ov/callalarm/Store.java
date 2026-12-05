package de.ov.callalarm;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.*;
import org.json.*;

/** Speichert die überwachten Rufzeichen (bis zu 6) und die Einstellungen. */
public final class Store {
    public static final int MAX = 6;
    /** Wartezeit bis zur ersten Prüfung eines neuen Rufzeichens (Funktionstest). */
    private static final String CALL = "D[A-R]\\d{1,4}[A-Z]{1,7}";

    public interface Mod { void apply(JSONObject o) throws JSONException; }

    private Store() { }

    public static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("callalarm", Context.MODE_PRIVATE);
    }

    public static String normalize(String s) throws Exception {
        String c = s == null ? "" : s.trim().toUpperCase(Locale.ROOT).replace("Ø", "0");
        if (!c.matches(CALL))
            throw new Exception("Bitte ein deutsches Rufzeichen eingeben (DA bis DR, z. B. mit Ziffer und Buchstaben).");
        return c;
    }

    public static synchronized JSONArray calls(Context c) {
        try {
            return new JSONArray(prefs(c).getString("calls", "[]"));
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    private static void save(Context c, JSONArray a) {
        prefs(c).edit().putString("calls", a.toString()).commit();
    }

    public static synchronized void add(Context c, String call) throws Exception {
        JSONArray a = calls(c);
        for (int i = 0; i < a.length(); i++)
            if (a.getJSONObject(i).getString("call").equals(call)) throw new Exception(call + " steht schon in der Liste.");
        if (a.length() >= MAX) throw new Exception("Es können höchstens " + MAX + " Rufzeichen eingetragen werden.");
        a.put(new JSONObject().put("call", call).put("state", "watching").put("lastCheck", 0).put("lastOk", 0)
            .put("foundAt", 0).put("error", ""));
        save(c, a);
    }

    public static synchronized void remove(Context c, String call) throws JSONException {
        JSONArray a = calls(c), n = new JSONArray();
        for (int i = 0; i < a.length(); i++)
            if (!a.getJSONObject(i).getString("call").equals(call)) n.put(a.getJSONObject(i));
        save(c, n);
    }

    public static synchronized void modify(Context c, String call, Mod m) throws JSONException {
        JSONArray a = calls(c);
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            if (o.getString("call").equals(call)) { m.apply(o); save(c, a); return; }
        }
    }

    /** Überwachung eines freigegebenen Rufzeichens wieder aufnehmen. */
    public static void rearm(Context c, String call) throws JSONException {
        modify(c, call, o -> {
            o.put("state", "watching").put("foundAt", 0).put("lastCheck", 0).put("lastOk", 0).put("error", "");
            o.remove("entry");
        });
    }

    public static synchronized List<String> watching(Context c) {
        List<String> out = new ArrayList<>();
        JSONArray a = calls(c);
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && "watching".equals(o.optString("state"))) out.add(o.optString("call"));
        }
        return out;
    }
}
