package lab.emillion.job;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Calendar;

/**
 * Every morning: reads the sources for the profiles that ask for it and notifies when something new fits.
 * Android decides the exact minute. It needs no open app and never opens a site in the browser.
 */
public class DailyCheck extends JobService {
    private static final int JOB = 700;
    private static final String CHANNEL = "new_jobs";
    static final String PROFILE = "profile";
    private volatile boolean stopped;

    static void plan(Context c, boolean on) {
        JobScheduler jobs = c.getSystemService(JobScheduler.class);
        if (!on) { jobs.cancel(JOB); return; }
        if (jobs.getPendingJob(JOB) == null) schedule(c, jobs);
    }

    private static void schedule(Context c, JobScheduler jobs) {
        Calendar next = Calendar.getInstance();
        next.set(Calendar.HOUR_OF_DAY, 6); next.set(Calendar.MINUTE, 40); next.set(Calendar.SECOND, 0);
        while (next.getTimeInMillis() < System.currentTimeMillis() + 60_000) next.add(Calendar.DAY_OF_MONTH, 1);
        jobs.schedule(new JobInfo.Builder(JOB, new ComponentName(c, DailyCheck.class))
            .setMinimumLatency(next.getTimeInMillis() - System.currentTimeMillis())
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).build());
    }

    @Override public boolean onStartJob(JobParameters task) {
        stopped = false;
        T.load(this);
        new Thread(() -> {
            boolean again = false;
            try { again = !check(); }
            catch (Exception e) { android.util.Log.w("JOBAgent", "daily check failed", e); }
            if (stopped) return;                       // onStopJob already asked for another try
            jobFinished(task, again);
            if (!again) schedule(this, getSystemService(JobScheduler.class));
        }).start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters task) { stopped = true; return true; }

    private boolean check() throws Exception {
        if (!Found.WORKING.compareAndSet(false, true)) return false;
        try {
            SharedPreferences prefs = getSharedPreferences("MainActivity", MODE_PRIVATE);
            String feeds = null;
            for (Profile p : Profile.parse(prefs.getString(MainActivity.PROFILES, "[]"))) {
                if (!p.daily || Profile.lines(p.words).isEmpty()) continue;
                if (feeds == null) feeds = Found.feeds(this);
                QuickSearch search = new QuickSearch(getFilesDir(), p);
                QuickSearch.Progress progress = new QuickSearch.Progress() {
                    @Override public void say(String m) { }
                    @Override public boolean stopped() { return stopped; }
                };
                int fresh = search.run(feeds, progress);
                android.util.Log.i("JOBAgent", "daily check: new " + fresh);
                if (stopped) return false;
                if (search.load().optInt("seen") == 0) return false;      // no working network: try later
                int good = 0;
                if (p.judge && fresh > 0) try { good = search.judgeBest(QuickSearch.JUDGE_AT_ONCE, progress); } catch (Exception e) { android.util.Log.w("JOBAgent", "daily AI", e); }
                if (fresh > 0) tell(p, fresh, good, search.load().optJSONArray("jobs"));
            }
            return true;
        } finally { Found.WORKING.set(false); }
    }

    private void tell(Profile p, int fresh, int good, JSONArray jobs) {
        NotificationManager n = getSystemService(NotificationManager.class);
        n.createNotificationChannel(new NotificationChannel(CHANNEL, T.t("Нови обяви"), NotificationManager.IMPORTANCE_DEFAULT));
        StringBuilder lines = new StringBuilder();
        int shown = 0;
        for (int round = 0; round < 2; round++) for (int i = 0; jobs != null && i < jobs.length() && shown < 5; i++) {
            JSONObject o = jobs.optJSONObject(i), ai = o.optJSONObject("ai");
            boolean yes = ai != null && ai.optString("verdict").equals("yes"), no = ai != null && !yes && !ai.optString("verdict").equals("maybe");
            if (!o.optBoolean("fresh") || no || yes != (round == 0)) continue;
            lines.append(yes ? "✅ " : "• ").append(o.optString("title")).append(o.optString("company").isEmpty() ? "" : ", " + o.optString("company")).append('\n');
            shown++;
        }
        Intent open = new Intent(this, MainActivity.class).putExtra(PROFILE, p.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent tap = PendingIntent.getActivity(this, p.id.hashCode(), open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String text = lines.toString().trim();
        n.notify(p.id.hashCode(), new Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_notification).setColor(0xFF10B981)
            .setContentTitle((fresh == 1 ? T.t("1 нова обява") : fresh + T.t(" нови обяви")) + (good > 0 ? T.t(", подходящи според ИИ: ") + good : "") + " · " + p.name)
            .setContentText(text.split("\n")[0]).setStyle(new Notification.BigTextStyle().bigText(text)).setContentIntent(tap).setAutoCancel(true).build());
    }
}
