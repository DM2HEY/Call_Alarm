package de.ov.callalarm;

import android.app.PendingIntent;
import android.content.*;
import android.content.pm.PackageInstaller;
import java.io.*;

/** Installiert eine heruntergeladene APK über den Paketinstaller von Android (mit Bestätigung durch den Nutzer). */
public final class Installer {
    static final String ACTION = "de.ov.callalarm.INSTALL_RESULT";

    private Installer() { }

    public static void install(Context ctx, File apk) throws IOException {
        PackageInstaller pi = ctx.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        int id = pi.createSession(sp);
        try (PackageInstaller.Session s = pi.openSession(id)) {
            try (InputStream in = new FileInputStream(apk); OutputStream out = s.openWrite("app.apk", 0, apk.length())) {
                byte[] buf = new byte[65536];
                for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                s.fsync(out);
            }
            Intent i = new Intent(ctx, Result.class).setAction(ACTION);
            PendingIntent pend = PendingIntent.getBroadcast(ctx, id, i, PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            s.commit(pend.getIntentSender());
        }
    }

    /** Antwort des Paketinstallers: Nachfrage anzeigen oder Fehler melden. */
    public static final class Result extends BroadcastReceiver {
        @SuppressWarnings("deprecation")
        @Override public void onReceive(Context ctx, Intent intent) {
            int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    try { ctx.startActivity(confirm); } catch (Exception e) { MainActivity.info("Installation konnte nicht gestartet werden: " + e.getMessage(), true); }
                }
            } else if (status == PackageInstaller.STATUS_SUCCESS) {
                MainActivity.info("Installation abgeschlossen.", false);
            } else {
                String m = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                String hint = status == PackageInstaller.STATUS_FAILURE_CONFLICT
                    ? " Die Signatur passt nicht zur installierten App: bitte einmal deinstallieren und neu installieren." : "";
                MainActivity.info("Installation nicht möglich" + (m == null ? "." : " (" + m + ").") + hint, true);
            }
        }
    }
}
