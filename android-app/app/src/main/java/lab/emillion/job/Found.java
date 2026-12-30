package lab.emillion.job;

import android.app.AlertDialog;
import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** The ⚡ search and its page: starts QuickSearch away from the screen, shows the list and answers its buttons. */
final class Found {
    static final String PAGE = "https://job.local/found";
    private static final String ACTION = "https://job.local/f/";
    private static final String FEEDS = "https://raw.githubusercontent.com/emillion-lab/JOB/main/android-app/app/src/main/assets/feeds.json";
    private static final String ASKED = "daily_asked_v1";
    /** One search at a time, whether the person or the morning check started it. */
    static final AtomicBoolean WORKING = new AtomicBoolean();

    private final MainActivity app;
    private final Handler screen = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile boolean running, stopped, gone;

    Found(MainActivity app) { this.app = app; }

    boolean running() { return running; }
    void stop() { stopped = true; }
    void close() { gone = stopped = true; worker.shutdown(); }

    private void onScreen(Runnable r) { screen.post(() -> { if (!gone && !app.isFinishing() && !app.isDestroyed()) r.run(); }); }

    /** The list of sources lives on GitHub, so a site can be added or repaired without a new APK. */
    static String feeds(Context c) throws IOException {
        try {
            HttpURLConnection h = (HttpURLConnection) new URL(FEEDS).openConnection();
            try {
                h.setConnectTimeout(8000); h.setReadTimeout(12000);
                if (h.getResponseCode() == 200) {
                    String live = slurp(h.getInputStream());
                    if (new JSONObject(live).getJSONArray("feeds").length() > 0) return live;
                }
            } finally { h.disconnect(); }
        } catch (IOException | JSONException ignored) { }
        try (InputStream in = c.getAssets().open("feeds.json")) { return slurp(in); }
    }

    static String slurp(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
        return out.toString("UTF-8");
    }

    void start() {
        if (running) { stopped = true; app.status(T.t("Спирам търсенето…")); return; }
        if (app.busy()) { app.toast(T.t("Първо спри обхода с ■.")); return; }
        final Profile p = app.profile();
        if (Profile.lines(p.words).isEmpty()) { app.toast(T.t("Добави в профила думи за търсене.")); return; }
        if (!WORKING.compareAndSet(false, true)) { app.toast(T.t("Сутрешната проверка още работи. Опитай след малко.")); return; }
        running = true; stopped = false;
        app.setPanel(false);
        app.status(T.t("⚡ Търся навсякъде за „") + p.name + T.t("“…"));
        app.stateChanged();
        final QuickSearch search = new QuickSearch(app.getFilesDir(), p);
        final QuickSearch.Progress progress = new QuickSearch.Progress() {
            @Override public void say(String m) { android.util.Log.i("JOBAgent", "found: " + m); onScreen(() -> app.status(m)); }
            @Override public boolean stopped() { return stopped; }
            @Override public void judged(JSONObject ad) { onScreen(() -> tell(ad.optString("url"), ad.optJSONObject("ai"), "")); }
        };
        worker.execute(() -> {
            String note;
            try {
                int fresh = search.run(feeds(app), progress);
                note = stopped ? T.t("Спряно. Показвам прочетеното дотук.") : fresh == 0 ? T.t("Няма нови подходящи обяви от последната проверка.") : T.t("Нови обяви: ") + fresh;
                final String first = note;
                onScreen(() -> { if (app.profile().id.equals(p.id)) show(first); });
                if (p.judge && !stopped) {
                    int good = search.judgeBest(QuickSearch.JUDGE_AT_ONCE, progress);
                    note += T.t(". ИИ прочете най-близките, подходящи: ") + good;
                }
            } catch (Ai.Failure e) { note = e.dayLimit ? e.say(T.t("Обявите са готови. Безплатният ИИ е изчерпан за днес, оценките продължават утре.")) : T.t("Обявите са готови. ИИ не отговаря в момента."); }
            catch (Exception e) { android.util.Log.w("JOBAgent", "found failed", e); note = T.t("Търсенето прекъсна: ") + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()); }
            finally { WORKING.set(false); running = false; }
            final String last = note;
            android.util.Log.i("JOBAgent", "found done: " + last);
            onScreen(() -> {
                app.status(last); app.stateChanged();
                if (PAGE.equals(app.shownPage())) app.browser().evaluateJavascript("window.settled&&settled()", null);
                offerDaily(p);
            });
        });
    }

    private void offerDaily(Profile p) {
        if (p.daily || app.prefs().getBoolean(ASKED, false)) return;
        app.prefs().edit().putBoolean(ASKED, true).apply();
        new AlertDialog.Builder(app).setTitle(T.t("Да търся ли сам всяка сутрин?"))
            .setMessage(T.t("Около 7:00 приложението ще чете източниците за „") + p.name + T.t("“ и ще пуска известие само ако има нови подходящи обяви. Изключва се от профила."))
            .setPositiveButton(T.t("Да, всяка сутрин"), (d, w) -> {
                java.util.ArrayList<Profile> all = app.profiles();
                for (Profile x : all) if (x.id.equals(p.id)) x.daily = true;
                app.saveProfiles(all, app.profile().id);
                allowDaily();
            }).setNegativeButton(T.t("Не сега"), (d, w) -> { }).show();
    }

    /** Plans or cancels the morning check after a change in the profiles. */
    void allowDaily() {
        boolean any = false;
        for (Profile x : app.profiles()) any |= x.daily;
        DailyCheck.plan(app, any);
        if (any && android.os.Build.VERSION.SDK_INT >= 33 && app.checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED)
            app.requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 9);
    }

    boolean any() { return QuickSearch.file(app.getFilesDir(), app.profile()).exists(); }

    void show(String note) {
        try {
            Profile p = app.profile();
            JSONObject all = new QuickSearch(app.getFilesDir(), p).load();
            JSONArray jobs = all.optJSONArray("jobs");
            for (int i = 0; jobs != null && i < jobs.length(); i++) {
                JSONObject o = jobs.getJSONObject(i);
                String text = o.optString("text").replaceAll("\\s+", " ").trim();
                o.put("board", QuickSearch.board(o)).put("full", text.length() >= 400).put("text", text.length() > 420 ? text.substring(0, 420) + "…" : text);
            }
            all.put("note", note).put("profile", p.name).put("id", p.id).put("old", app.found().length()).put("daily", p.daily);
            app.page("found.html", all, PAGE);
        } catch (Exception e) { app.toast(T.t("Не мога да покажа резултатите.")); }
    }

    private void tell(String url, JSONObject ai, String error) {
        if (PAGE.equals(app.shownPage())) app.browser().evaluateJavascript("window.judged&&judged(" + JSONObject.quote(url) + "," + (ai == null ? "null" : ai) + "," + JSONObject.quote(error) + ")", null);
    }

    /** A tap in the page. Only called while the page is our own. */
    boolean action(Uri link) {
        if (!link.toString().startsWith(ACTION)) return false;
        final String what = link.getLastPathSegment(), url = link.getQueryParameter("u"), mark = link.getQueryParameter("m");
        final QuickSearch search = new QuickSearch(app.getFilesDir(), app.profile());
        switch (what == null ? "" : what) {
            case "run": start(); break;
            case "agent": app.showResults(""); break;
            case "profile": app.editNow(); break;
            case "mark":
                try { search.edit(url, o -> o.put("mark", mark == null ? "" : mark)); } catch (IOException | JSONException e) { app.toast(T.t("Не се записа.")); }
                break;
            case "find":
                JSONObject ad = search.find(url);
                // The person looks for the employer's own page; the app does not walk the search engine.
                if (ad != null) app.leaveTo("https://www.google.com/search?q=" + Uri.encode("\"" + ad.optString("title") + "\" " + ad.optString("company") + " careers"));
                break;
            case "judge":
                if (running) { tell(url, null, T.t("Изчакай търсенето да свърши.")); break; }
                worker.execute(() -> {
                    String error = "";
                    JSONObject ai = null;
                    try {
                        JSONObject one = search.find(url);
                        if (one != null) { search.judge(one); ai = search.find(url).optJSONObject("ai"); }
                    } catch (Ai.Failure e) { error = e.dayLimit ? e.say(T.t("Безплатният ИИ е изчерпан за днес.")) : T.t("ИИ не отговаря. Опитай пак."); }
                    catch (Exception e) { error = T.t("ИИ не отговори разбираемо. Опитай пак."); }
                    final JSONObject v = ai; final String why = error;
                    onScreen(() -> tell(url, v, why));
                });
                break;
            default: break;
        }
        return true;
    }
}
