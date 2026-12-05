package de.ov.callalarm;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.webkit.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

public class MainActivity extends Activity {
    private static final String HOST = "appassets.invalid", START = "https://" + HOST + "/index.html";
    private static final String VIEWER_PACKAGE = "de.ov.qrzviewer";
    private static final int REQ_SOUND = 1, REQ_NOTIF = 2;
    private static volatile MainActivity current;

    private WebView web;
    private SharedPreferences prefs;
    private final ExecutorService pool = Executors.newCachedThreadPool();

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        final Context app = getApplicationContext();
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                StringWriter w = new StringWriter();
                e.printStackTrace(new PrintWriter(w));
                Store.prefs(app).edit().putString("crash", new Date() + " (Version " + Core.VERSION + ")\n" + w).commit();
            } catch (Throwable ignored) { }
            if (prev != null) prev.uncaughtException(t, e);
        });
        current = this;
        prefs = Store.prefs(this);
        web = new WebView(this);
        web.setFitsSystemWindows(true);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        web.addJavascriptInterface(new Bridge(), "Android");
        web.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                return HOST.equals(u.getHost()) ? local(u.getPath()) : null;
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return leave(r.getUrl(), r.hasGesture());
            }
        });
        setContentView(web);
        web.loadUrl(START);
        Scheduler.ensure(this);
    }

    /** Links verlassen die App und öffnen sich im Browser. */
    private boolean leave(Uri u, boolean tapped) {
        if (HOST.equals(u.getHost())) return false;
        String scheme = u.getScheme();
        if (tapped && ("http".equals(scheme) || "https".equals(scheme))) {
            try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (ActivityNotFoundException ignored) { }
        }
        return true;
    }

    @Override protected void onResume() { super.onResume(); refresh(); }
    @Override protected void onDestroy() {
        if (current == this) current = null;
        pool.shutdownNow();
        web.destroy();
        super.onDestroy();
    }

    // ---------- lokale Dateien ----------
    private WebResourceResponse local(String path) {
        try {
            String name = path.substring(1);
            if (!name.matches("[a-z]+\\.(html|js|css|svg)")) return notFound();
            String type = name.endsWith("html") ? "text/html" : name.endsWith("js") ? "text/javascript"
                : name.endsWith("css") ? "text/css" : "image/svg+xml";
            return new WebResourceResponse(type, "utf-8", getAssets().open(name));
        } catch (Exception e) {
            return notFound();
        }
    }

    private static WebResourceResponse notFound() {
        return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", null, new ByteArrayInputStream(new byte[0]));
    }

    // ---------- Meldungen an die Oberfläche ----------
    private void js(String code) {
        runOnUiThread(() -> { if (!isDestroyed()) web.evaluateJavascript(code, null); });
    }

    private void publish(JSONObject o) { js("window.__event && __event(" + o + ")"); }
    static void notifyChanged() { MainActivity a = current; if (a != null) a.refresh(); }
    private void refresh() { js("window.__event && __event({\"type\":\"state\"})"); }

    static void info(String text, boolean error) {
        MainActivity a = current;
        if (a == null) return;
        try { a.publish(new JSONObject().put("type", "info").put("text", text).put("error", error)); } catch (JSONException ignored) { }
    }

    private static class Fail extends Exception {
        final int status;
        Fail(int status, String m) { super(m); this.status = status; }
    }

    private class Bridge {
        @JavascriptInterface public void request(int id, String method, String path, String body) {
            pool.execute(() -> {
                int status = 200;
                JSONObject out;
                try {
                    out = handle(Uri.parse("https://" + HOST + "/" + path), body == null || body.isEmpty() ? new JSONObject() : new JSONObject(body));
                } catch (Exception e) {
                    status = e instanceof Fail ? ((Fail) e).status : 502;
                    out = new JSONObject();
                    String m = e instanceof java.net.UnknownHostException ? "Keine Internetverbindung." : e.getMessage();
                    try { out.put("error", m == null ? e.toString() : m); } catch (JSONException ignored) { }
                }
                js("__reply(" + id + "," + status + "," + out + ")");
            });
        }
    }

    // ---------- Anfragen ----------
    private JSONObject handle(Uri u, JSONObject in) throws Exception {
        switch (u.getPath()) {
            case "/api/state": return state();
            case "/api/add": {
                String call = Store.normalize(in.optString("call"));
                Store.add(this, call);
                return state();
            }
            case "/api/remove": Store.remove(this, in.optString("call")); return state();
            case "/api/rearm": {
                String call = in.optString("call");
                Store.rearm(this, call);
                return state();
            }
            case "/api/check": {
                int n = Checker.run(this, null);
                return state().put("freed", n);
            }
            case "/api/settings": save(in); return state();
            case "/api/testalarm":
                pool.execute(() -> Alarm.play(this));
                return state();
            case "/api/notifperm": runOnUiThread(this::askNotifications); return state();
            case "/api/stopalarm": Alarm.stop(); return state();
            case "/api/setupdone": prefs.edit().putBoolean("setupDone", true).commit(); return state();
            case "/api/appsettings":
                runOnUiThread(() -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))));
                return state();
            case "/api/clearcrash": prefs.edit().remove("crash").commit(); return state();
            case "/api/picksound":
                runOnUiThread(() -> {
                    Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*");
                    try { startActivityForResult(i, REQ_SOUND); } catch (ActivityNotFoundException e) { info("Keine Dateiauswahl gefunden.", true); }
                });
                return state();
            case "/api/update": {
                Core.Update up = Core.checkUpdate(updateRepo(), Core.VERSION);
                return new JSONObject().put("current", Core.VERSION).put("latest", up.latest).put("newer", up.newer)
                    .put("url", up.url).put("hasApk", up.apkUrl != null).put("size", up.apkSize);
            }
            case "/api/update/install": return installUpdate(false);
            case "/api/viewer/open": {
                Intent i = getPackageManager().getLaunchIntentForPackage(VIEWER_PACKAGE);
                if (i == null) throw new Fail(404, "QRZ Viewer ist nicht installiert.");
                startActivity(i);
                return new JSONObject();
            }
            default: throw new Fail(404, "Unbekannte Anfrage");
        }
    }

    private String updateRepo() {
        String repo = prefs.getString("updateRepo", "");
        return repo.isEmpty() ? Core.DEFAULT_REPO : repo;
    }

    private JSONObject state() throws Exception {
        NotificationManager nm = getSystemService(NotificationManager.class);
        boolean viewer = getPackageManager().getLaunchIntentForPackage(VIEWER_PACKAGE) != null;
        return new JSONObject()
            .put("version", Core.VERSION).put("max", Store.MAX)
            .put("calls", Store.calls(this))
            .put("lastRun", prefs.getLong("lastRun", 0))
            .put("crash", prefs.getString("crash", ""))
            .put("nextAlarm", prefs.getLong("nextAlarm", 0))
            .put("exactAlarms", prefs.getBoolean("exactAlarms", false))
            .put("setupDone", prefs.getBoolean("setupDone", false))
            .put("jobError", prefs.getString("jobError", ""))
            .put("alarmActive", Alarm.isPlaying())
            .put("notifications", nm.areNotificationsEnabled())
            .put("viewerInstalled", viewer)
            .put("theme", prefs.getString("theme", "system"))
            .put("sound", prefs.getString("sound", "nebelhorn"))
            .put("customName", Alarm.customFile(this).exists() ? prefs.getString("customName", "Eigene Datei") : "")
            .put("repeats", prefs.getInt("repeats", 3))
            .put("updateRepo", updateRepo())
            .put("updateOnStart", prefs.getBoolean("updateOnStart", true));
    }

    private void save(JSONObject in) throws Exception {
        String theme = in.optString("theme", "system");
        if (!Arrays.asList("system", "light", "dark", "neono", "startrek", "gamer").contains(theme)) theme = "system";
        String sound = in.optString("sound", "nebelhorn");
        if (!Arrays.asList("nebelhorn", "schiffshorn", "sirene", "cw", "alarm", "custom").contains(sound)) sound = "nebelhorn";
        if ("custom".equals(sound) && !Alarm.customFile(this).exists()) sound = "nebelhorn";
        int repeats = in.optInt("repeats", 3);
        if (repeats != 1 && repeats != 3 && repeats != 5) repeats = 3;
        String repo = Core.cleanRepo(in.optString("updateRepo"));
        if (!repo.isEmpty() && !Core.validRepo(repo)) throw new Fail(400, "Das GitHub-Repository bitte in der Form name/projekt eintragen.");
        prefs.edit().putString("theme", theme).putString("sound", sound).putInt("repeats", repeats)
            .putString("updateRepo", repo).putBoolean("updateOnStart", in.optBoolean("updateOnStart")).commit();
    }

    // ---------- Berechtigungen ----------
    private void askNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && !prefs.getBoolean("askedNotif", false)) {
            prefs.edit().putBoolean("askedNotif", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
            return;
        }
        startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        refresh();
    }

    // ---------- eigener Alarmton ----------
    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code != REQ_SOUND || result != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        pool.execute(() -> {
            File target = Alarm.customFile(this), tmp = new File(target.getPath() + ".tmp");
            try {
                String name = "Eigene Datei";
                try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
                    if (c != null && c.moveToFirst()) {
                        int i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                        if (i >= 0 && c.getString(i) != null) name = c.getString(i);
                    }
                }
                long total = 0;
                try (InputStream in = getContentResolver().openInputStream(uri); OutputStream out = new FileOutputStream(tmp)) {
                    byte[] buf = new byte[16384];
                    for (int n; in != null && (n = in.read(buf)) > 0; ) {
                        total += n;
                        if (total > 8L << 20) throw new IOException("Die Datei ist größer als 8 MB.");
                        out.write(buf, 0, n);
                    }
                }
                MediaPlayer test = new MediaPlayer(); // abspielbar?
                try { test.setDataSource(tmp.getPath()); test.prepare(); } finally { test.release(); }
                if (!tmp.renameTo(target)) throw new IOException("Datei konnte nicht gespeichert werden.");
                prefs.edit().putString("customName", name).putString("sound", "custom").commit();
                info("Eigener Ton gewählt: " + name, false);
            } catch (Exception e) {
                tmp.delete();
                info("Diese Datei lässt sich nicht als Ton verwenden (" + e.getMessage() + ").", true);
            }
            refresh();
        });
    }

    // ---------- Update: herunterladen (die Installation startet der Nutzer selbst) ----------
    private JSONObject installUpdate(boolean unused) throws Exception {
        Core.Update up = Core.checkUpdate(updateRepo(), Core.VERSION);
        if (up.apkUrl == null) throw new Fail(404, "Die Veröffentlichung " + up.latest + " enthält keine APK-Datei.");
        if (!up.newer) throw new Fail(409, "Du nutzt bereits die aktuelle Version (" + Core.VERSION + ").");
        String name = up.apkName != null && up.apkName.matches("[A-Za-z0-9._-]{1,100}") ? up.apkName : "CallAlarm-update.apk";
        android.app.DownloadManager.Request rq = new android.app.DownloadManager.Request(Uri.parse(up.apkUrl));
        rq.setTitle(name);
        rq.setMimeType("application/vnd.android.package-archive");
        rq.setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            rq.setDestinationInExternalPublicDir(android.os.Environment.DIRECTORY_DOWNLOADS, name);
        } else {
            rq.setDestinationInExternalFilesDir(this, android.os.Environment.DIRECTORY_DOWNLOADS, name);
        }
        android.app.DownloadManager dm = (android.app.DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
        if (dm == null) throw new Fail(500, "Der Download-Dienst ist nicht verfügbar.");
        dm.enqueue(rq);
        return new JSONObject().put("started", true).put("version", up.latest).put("file", name);
    }
}
