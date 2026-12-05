package de.ov.callalarm;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;

/** Programmlogik ohne Android-Abhängigkeiten: Bundesnetzagentur-Abfrage und Updateprüfung (aus QRZ Viewer übernommen). */
public final class Core {
    public static final String VERSION = "0.2.7";
    /** GitHub-Repository für die Updateprüfung ("name/projekt"). */
    public static final String DEFAULT_REPO = "DM2HEY/Call_Alarm";
    public static final String VIEWER_REPO = "DM2HEY/QRZ_Viewer";
    public static final String AGENT = "CallAlarmAndroid" + VERSION;
    static final String BROWSER = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36 " + AGENT;

    // ---------- HTTP ----------
    static byte[] readAll(InputStream in, int limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n; (n = in.read(buf)) > 0; ) {
            if (out.size() + n > limit) throw new IOException("Antwort zu groß");
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    static byte[] http(String url, String post, String agent) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(25000);
        c.setRequestProperty("User-Agent", agent);
        c.setRequestProperty("Accept-Language", "de-DE,de;q=0.9");
        try {
            if (post != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                try (OutputStream o = c.getOutputStream()) { o.write(post.getBytes(StandardCharsets.UTF_8)); }
            }
            if (c.getResponseCode() != 200) throw new IOException("Server antwortet mit HTTP " + c.getResponseCode());
            try (InputStream in = c.getInputStream()) { return readAll(in, 12 << 20); }
        } finally {
            c.disconnect();
        }
    }

    static String form(Map<String, String> m) throws IOException {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, String> e : m.entrySet()) {
            if (b.length() > 0) b.append('&');
            b.append(URLEncoder.encode(e.getKey(), "UTF-8")).append('=').append(URLEncoder.encode(e.getValue(), "UTF-8"));
        }
        return b.toString();
    }

    static Map<String, String> map(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }

    static String get(Map<String, String> m, String key) { // getOrDefault gibt es erst ab Android 7
        String v = m.get(key);
        return v == null ? "" : v;
    }

    // ---------- Bundesnetzagentur ----------
    public static final String BNETZA = "https://ans.bundesnetzagentur.de/Amateurfunk/Rufzeichen.aspx";
    static final Pattern INPUT = Pattern.compile("(?is)<input\\b[^>]*>");
    static final Pattern ATTR = Pattern.compile("(?is)\\s(type|name|value)\\s*=\\s*\"([^\"]*)\"");
    static final Pattern TABLE = Pattern.compile("(?is)<table\\b[^>]*\\sid\\s*=\\s*[\"']?DG_RZ\\b.*?</table>");
    static final Pattern CELL = Pattern.compile("(?is)<td\\b[^>]*>(.*?)</td>");

    public static String bnetzaForm(String url, String call) throws Exception {
        return bnetzaPost(bnetzaFields(url), call);
    }

    /** Eine Suche mit den (wiederverwendbaren) versteckten Formularfeldern. */
    public static String bnetzaPost(Map<String, String> base, String call) throws IOException {
        Map<String, String> fields = new LinkedHashMap<>(base);
        fields.put("Text1", call);
        fields.put("Bt_Suche", "Suche starten");
        return form(fields);
    }

    public static Map<String, String> bnetzaFields(String url) throws Exception {
        String page = new String(http(url, null, BROWSER), StandardCharsets.UTF_8);
        Map<String, String> fields = new LinkedHashMap<>();
        Matcher m = INPUT.matcher(page);
        while (m.find()) {
            Map<String, String> a = new HashMap<>();
            Matcher at = ATTR.matcher(m.group());
            while (at.find()) a.put(at.group(1).toLowerCase(Locale.ROOT), at.group(2));
            if ("hidden".equalsIgnoreCase(a.get("type")) && a.containsKey("name")) fields.put(a.get("name"), unescape(get(a, "value")));
        }
        if (!fields.containsKey("__VIEWSTATE")) throw new Exception("die Suchseite der Bundesnetzagentur hat sich geändert");
        return fields;
    }

    static final Pattern ENTITY = Pattern.compile("&(#\\d{1,6}|#[xX][0-9a-fA-F]{1,5}|[a-zA-Z]{2,6});");
    private static final Map<String, String> NAMED = map("amp", "&", "lt", "<", "gt", ">", "quot", "\"", "apos", "'",
        "nbsp", " ", "auml", "ä", "ouml", "ö", "uuml", "ü", "Auml", "Ä", "Ouml", "Ö", "Uuml", "Ü", "szlig", "ß",
        "eacute", "é", "egrave", "è");

    static String unescape(String s) {
        Matcher m = ENTITY.matcher(s);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            String e = m.group(1), r = NAMED.get(e);
            if (e.startsWith("#")) {
                boolean hex = e.charAt(1) == 'x' || e.charAt(1) == 'X';
                int n = Integer.parseInt(e.substring(hex ? 2 : 1), hex ? 16 : 10);
                if (Character.isValidCodePoint(n)) r = new String(Character.toChars(n));
            }
            m.appendReplacement(out, Matcher.quoteReplacement(r == null ? m.group() : r));
        }
        m.appendTail(out);
        return out.toString();
    }

    /** Macht aus dem HTML einer Zelle reinen Text. */
    static String cellText(String html) {
        String s = html.replaceAll("(?i)<br\\s*/?>", ", ").replaceAll("<[^>]*>", "");
        return unescape(s).replace('\u00a0', ' ').replaceAll("\\s+", " ").replaceAll("^[ ,;]+|[ ,;]+$", "");
    }

    /**
     * Eintrag zum Rufzeichen (class, personal, holder, location) oder null, wenn es
     * keinen gibt. Verglichen wird der Text der ersten Spalte; unklare Antworten sind ein Fehler.
     */
    public static Map<String, String> bnetzaResult(String page, String call) throws Exception {
        Matcher t = TABLE.matcher(page);
        if (t.find()) {
            for (String row : t.group().split("(?i)<tr\\b")) {
                String[] cells = {"", "", "", "", ""};
                Matcher c = CELL.matcher(row);
                for (int i = 0; i < cells.length && c.find(); i++) cells[i] = cellText(c.group(1));
                if (cells[0].equalsIgnoreCase(call))
                    return map("class", cells[1], "personal", cells[2], "holder", cells[3], "location", cells[4]);
            }
        }
        if (page.replaceAll("<[^>]*>", " ").replaceAll("\\s+", " ").contains("Kein Rufzeichen zu Ihrer Abfrage gefunden")) return null;
        throw new Exception("unerwartete Antwort der Bundesnetzagentur");
    }

    public static Map<String, String> bnetzaCheck(String url, String call) throws Exception {
        return bnetzaResult(new String(http(url, bnetzaForm(url, call), BROWSER), StandardCharsets.UTF_8), call);
    }

    // ---------- Updateprüfung über GitHub ----------
    static final String REPO = "[A-Za-z0-9-]{1,39}/[A-Za-z0-9._-]{1,100}";

    public static String cleanRepo(String s) {
        return s.trim().replaceFirst("^(https://)?(github\\.com/)?", "").replaceAll("^/+|/+$", "").replaceFirst("\\.git$", "");
    }

    public static boolean validRepo(String s) { return s.matches(REPO); }

    static List<Integer> versionParts(String v) {
        List<Integer> out = new ArrayList<>();
        for (String p : v.trim().replaceFirst("^[vV]+", "").split("\\.")) {
            Matcher m = Pattern.compile("^\\d{1,9}").matcher(p);
            if (!m.find()) break;
            out.add(Integer.parseInt(m.group()));
            if (m.end() < p.length()) break;
        }
        return out;
    }

    /** Vergleicht Zahl für Zahl: 0.10 ist neuer als 0.9. */
    public static boolean newerVersion(String latest, String current) {
        List<Integer> a = versionParts(latest), b = versionParts(current);
        for (int i = 0; i < a.size() || i < b.size(); i++) {
            int x = i < a.size() ? a.get(i) : 0, y = i < b.size() ? b.get(i) : 0;
            if (x != y) return x > y;
        }
        return false;
    }

    // ---------- Updateprüfung: neueste Veröffentlichung samt APK ----------
    public static final class Update {
        public String latest, url, apkUrl, apkName;
        public long apkSize;
        public boolean newer;
    }

    public static Update checkUpdate(String repo, String currentVersion) throws Exception {
        if (!validRepo(repo)) throw new Exception("Kein GitHub-Repository eingetragen (Form: name/projekt).");
        String body;
        try {
            HttpURLConnection c = (HttpURLConnection) new URL("https://api.github.com/repos/" + repo + "/releases/latest").openConnection();
            c.setConnectTimeout(12000);
            c.setReadTimeout(12000);
            c.setRequestProperty("User-Agent", AGENT);
            c.setRequestProperty("Accept", "application/vnd.github+json");
            try {
                int code = c.getResponseCode();
                if (code == 404) throw new Exception("Keine Veröffentlichung gefunden (Repository privat, falsch geschrieben oder ohne Release).");
                if (code == 403 || code == 429) throw new Exception("GitHub begrenzt gerade die Anfragen. Bitte später erneut versuchen.");
                if (code != 200) throw new Exception("GitHub antwortet mit HTTP " + code + ".");
                try (InputStream in = c.getInputStream()) { body = new String(readAll(in, 1 << 20), StandardCharsets.UTF_8); }
            } finally {
                c.disconnect();
            }
        } catch (IOException e) {
            throw new Exception("GitHub ist nicht erreichbar.");
        }
        Matcher tag = Pattern.compile("\"tag_name\"\\s*:\\s*\"([^\"\\\\]{1,60})\"").matcher(body);
        if (!tag.find() || versionParts(tag.group(1)).isEmpty()) throw new Exception("Die Antwort von GitHub enthält keine Versionsnummer.");
        Update u = new Update();
        u.latest = tag.group(1);
        u.newer = newerVersion(u.latest, currentVersion);
        u.url = "https://github.com/" + repo + "/releases/latest";
        // APK-Datei der Veröffentlichung: nur Adressen dieses Repositories werden akzeptiert.
        String prefix = ("https://github.com/" + repo + "/releases/download/").toLowerCase(Locale.ROOT);
        Matcher a = Pattern.compile("\"browser_download_url\"\\s*:\\s*\"([^\"\\\\]{1,400})\"").matcher(body);
        String best = null;
        while (a.find()) {
            String link = a.group(1);
            String low = link.toLowerCase(Locale.ROOT);
            if (!low.startsWith(prefix) || !low.endsWith(".apk")) continue;
            boolean old = low.contains("-old") || low.contains("_old");
            if (best == null || (!old && best.toLowerCase(Locale.ROOT).matches(".*[-_]old.*"))) best = link;
        }
        if (best != null) {
            u.apkUrl = best;
            u.apkName = best.substring(best.lastIndexOf('/') + 1);
            Matcher sz = Pattern.compile("\"size\"\\s*:\\s*(\\d{1,12})[^{}]*?\"browser_download_url\"\\s*:\\s*\"" + Pattern.quote(best) + "\"").matcher(body);
            if (sz.find()) u.apkSize = Long.parseLong(sz.group(1));
        }
        return u;
    }

    public interface Progress { void update(long done, long total); }

    /** Lädt eine APK von GitHub in eine Datei; GitHub leitet auf seinen Dateiserver weiter. */
    public static void download(String url, File target, long expected, Progress p) throws IOException {
        String low = url.toLowerCase(Locale.ROOT);
        if (!low.startsWith("https://github.com/") || !low.endsWith(".apk")) throw new IOException("Ungültige Download-Adresse.");
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", AGENT);
        try {
            if (c.getResponseCode() != 200) throw new IOException("Download fehlgeschlagen (HTTP " + c.getResponseCode() + ").");
            long total = c.getContentLengthLong() > 0 ? c.getContentLengthLong() : expected;
            if (total > 150L << 20) throw new IOException("Die Datei ist ungewöhnlich groß.");
            File tmp = new File(target.getPath() + ".part");
            long done = 0;
            try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[16384];
                for (int n; (n = in.read(buf)) > 0; ) {
                    out.write(buf, 0, n);
                    done += n;
                    if (done > 150L << 20) throw new IOException("Die Datei ist ungewöhnlich groß.");
                    if (p != null) p.update(done, total);
                }
            }
            if (done < 1000) { tmp.delete(); throw new IOException("Die heruntergeladene Datei ist unvollständig."); }
            if (!(tmp.renameTo(target))) throw new IOException("Datei konnte nicht gespeichert werden.");
        } finally {
            c.disconnect();
        }
    }
}
