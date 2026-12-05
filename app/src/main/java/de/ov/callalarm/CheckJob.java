package de.ov.callalarm;

import android.app.job.*;
import android.content.*;

/** Stündliche Prüfung im Hintergrund (überlebt Neustart und App-Update). */
public class CheckJob extends JobService {
    static final int ID = 1;

    @Override public boolean onStartJob(JobParameters params) {
        final Context app = getApplicationContext();
        new Thread(() -> {
            try { Checker.runScheduled(app); } catch (Exception ignored) { }
            jobFinished(params, false);
        }).start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) { return true; }

    public static void schedule(Context c) {
        try {
            JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null || js.getPendingJob(ID) != null) return;
            js.schedule(new JobInfo.Builder(ID, new ComponentName(c, CheckJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(60L * 60L * 1000L)
                .setPersisted(true)
                .build());
        } catch (Exception e) {
            Store.prefs(c).edit().putString("jobError", String.valueOf(e)).apply();
        }
    }

    /** Plant die Prüfung nach Neustart und nach einem App-Update neu. */
    public static final class BootReceiver extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            Scheduler.scheduleNext(c, 60 * 1000L); // nach Neustart/Update sind Alarme gelöscht
            schedule(c);
        }
    }
}
