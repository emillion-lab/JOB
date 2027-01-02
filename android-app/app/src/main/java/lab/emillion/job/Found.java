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
    private Profile before; private String beforeUrl = "";      // the filters as they were before the last change from a card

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
        running = true; stopped = false; StayAwake.on(app);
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
            catch (Exception e) { android.util.Log.w("JOBAgent", "found failed", e); note = broke(e); }
            finally { WORKING.set(false); running = false; StayAwake.off(app); }
            final String last = note;
            android.util.Log.i("JOBAgent", "found done: " + last);
            onScreen(() -> {
                app.status(last); app.stateChanged(); StayAwake.ready(app, last);
                if (PAGE.equals(app.shownPage())) app.browser().evaluateJavascript("window.settled&&settled()", null);
                offerDaily(p);
            });
        });
    }

    private static String broke(Exception e) {
        if (QuickSearch.offline(e)) return T.t("Няма интернет. Прочетеното дотук е запазено, опитай пак.");
        return T.t("Търсенето прекъсна: ") + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
    }

    /** What the person scrolled past on their own screen, looked up at the employers. */
    void fromScreen(java.util.List<ScreenAds.Ad> ads) { remember(ads); check(ads); }

    private void check(java.util.List<ScreenAds.Ad> ads) {
        final Profile was = app.profile(), p = QuickSearch.bestFor(ads, app.profiles(), was);
        if (running || !WORKING.compareAndSet(false, true)) { app.toast(T.t("Изчакай търсенето да свърши.")); return; }
        running = true; stopped = false; StayAwake.on(app);
        if (!p.id.equals(was.id)) app.saveProfiles(app.profiles(), p.id);
        final String changed = p.id.equals(was.id) ? "" : T.t("Профилът „") + was.name + T.t("“ не намира нищо тук. Включих „") + p.name + "“. ";
        app.status(changed + T.t("Прочетени от екрана: ") + ads.size());
        app.stateChanged();
        final QuickSearch search = new QuickSearch(app.getFilesDir(), p);
        final QuickSearch.Progress progress = new QuickSearch.Progress() {
            @Override public void say(String m) { onScreen(() -> app.status(m)); }
            @Override public boolean stopped() { return stopped; }
        };
        final QuickSearch.Progress judging = new QuickSearch.Progress() {
            @Override public void say(String m) { progress.say(m); }
            @Override public boolean stopped() { return stopped; }
            @Override public void judged(JSONObject ad) { onScreen(() -> tell(ad.optString("url"), ad.optJSONObject("ai"), "")); }
        };
        worker.execute(() -> {
            String note;
            boolean ok = false;
            try {
                int[] n = search.addSeen(ads, feeds(app), progress);
                note = changed + T.t("От екрана ") + ads.size() + T.t(" обяви. Не са за теб по заглавие или място: ") + (n[3] + n[4] + n[5]) + T.t(". Искат друг език: ") + n[6]
                    + T.t(". Не намерих текста: ") + n[7] + T.t(". Прочетени и подходящи: ") + n[0] + T.t(", от тях нови ") + n[2];
                final String first = note;
                if (n[0] > 0) onScreen(() -> { if (app.profile().id.equals(p.id)) show(first); });
                if (p.judge && n[0] > 0 && !stopped) try { note += T.t(". ИИ прочете най-близките, подходящи: ") + search.judgeBest(QuickSearch.JUDGE_AT_ONCE, judging); }
                catch (Ai.Failure e) { note += ". " + (e.dayLimit ? T.t("Безплатният ИИ е изчерпан за днес") : T.t("ИИ не отговори")); }
                catch (IOException e) { note += ". " + T.t("Оценките спряха, защото няма интернет. Обявите са запазени"); }
                ok = true;
            } catch (Exception e) { android.util.Log.w("JOBAgent", "screen failed", e); note = broke(e); }
            finally { WORKING.set(false); running = false; StayAwake.off(app); }
            final String last = note; final boolean good = ok;
            android.util.Log.i("JOBAgent", "screen done: " + last);
            onScreen(() -> { app.status(last); app.stateChanged(); StayAwake.ready(app, last); if (good && app.profile().id.equals(p.id)) show(last); });
        });
    }

    /** What was read stays on the phone, so other words or another profile can be tried without scrolling again. */
    private static final String SEEN = "screen_last.json";

    private void remember(java.util.List<ScreenAds.Ad> ads) {
        try (java.io.OutputStream out = app.openFileOutput(SEEN, Context.MODE_PRIVATE)) {
            JSONArray all = new JSONArray();
            for (ScreenAds.Ad a : ads) all.put(new JSONArray().put(a.title).put(a.company).put(a.place));
            out.write(all.toString().getBytes("UTF-8"));
        } catch (IOException e) { android.util.Log.w("JOBAgent", "list not kept", e); }
    }

    /** "38 обяви · 02.01, 18:40" or empty when nothing was read yet. */
    String lastList() {
        java.io.File f = app.getFileStreamPath(SEEN);
        try (InputStream in = app.openFileInput(SEEN)) {
            return new JSONArray(slurp(in)).length() + T.t(" обяви от екрана · ") + new java.text.SimpleDateFormat("dd.MM, HH:mm", java.util.Locale.ROOT).format(f.lastModified())
                + T.t(" · проверява ги пак, без скролване");
        } catch (IOException | JSONException e) { return ""; }
    }

    void again() {
        java.util.List<ScreenAds.Ad> ads = new java.util.ArrayList<>();
        try (InputStream in = app.openFileInput(SEEN)) {
            JSONArray all = new JSONArray(slurp(in));
            for (int i = 0; i < all.length(); i++) {
                ScreenAds.Ad a = new ScreenAds.Ad();
                a.title = all.getJSONArray(i).getString(0); a.company = all.getJSONArray(i).getString(1); a.place = all.getJSONArray(i).getString(2);
                ads.add(a);
            }
        } catch (IOException | JSONException e) { app.toast(T.t("Още няма прочетен списък. Отвори LinkedIn и натисни зеления бутон долу.")); return; }
        app.setPanel(false);
        check(ads);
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
            JSONArray stored = all.optJSONArray("jobs"), jobs = new JSONArray();
            JobFilter filter = new JobFilter(p, System.currentTimeMillis());
            java.util.List<String> seen = new java.util.ArrayList<>();
            for (int i = 0; stored != null && i < stored.length(); i++) {
                JSONObject o = stored.getJSONObject(i);
                if (o.optString("mark").isEmpty() && !filter.stillFits(o.optString("title"), o.optString("place"))) continue;
                java.util.List<String> lands = Places.codes(o.optString("place"));
                lands.retainAll(filter.countries);
                jobs.put(o.put("hits", new JSONArray(filter.hits(o.optString("title")))).put("lands", new JSONArray(lands)));
                JSONObject ai = o.optJSONObject("ai");
                if (o.optString("mark").isEmpty() && (ai == null || ai.optString("verdict").matches("yes|maybe"))) seen.add(o.optString("place"));
                String text = o.optString("text").replaceAll("\\s+", " ").trim();
                o.put("board", QuickSearch.board(o)).put("full", text.length() >= 400).put("text", text.length() > 420 ? text.substring(0, 420) + "…" : text);
            }
            all.put("jobs", jobs).put("words", Profile.lines(p.words).size()).put("loss", new JSONObject(Tune.placeLoss(p, seen))).put("undo", before != null && before.id.equals(p.id));
            all.put("note", note).put("profile", p.name).put("id", p.id).put("old", app.found().length()).put("daily", p.daily);
            app.page("found.html", all, PAGE);
        } catch (Exception e) { app.toast(T.t("Не мога да покажа резултатите.")); }
    }

    /** How many advertisements the list "All" shows with these filters. */
    private int shownWith(Profile p) {
        JSONArray jobs = new QuickSearch(app.getFilesDir(), p).load().optJSONArray("jobs");
        JobFilter filter = new JobFilter(p, System.currentTimeMillis());
        int n = 0;
        for (int i = 0; jobs != null && i < jobs.length(); i++) {
            JSONObject o = jobs.optJSONObject(i), ai = o.optJSONObject("ai");
            if (o.optString("mark").isEmpty() && (ai == null || ai.optString("verdict").matches("yes|maybe")) && filter.stillFits(o.optString("title"), o.optString("place"))) n++;
        }
        return n;
    }

    private void keep(Profile changed) {
        java.util.ArrayList<Profile> all = app.profiles();
        for (int i = 0; i < all.size(); i++) if (all.get(i).id.equals(changed.id)) all.set(i, changed);
        app.saveProfiles(all, changed.id);
    }

    /** "Not for me" with a reason: changes the filters, hides what no longer fits and can be undone. */
    private void tune(QuickSearch search, String url, String kind, String value) throws IOException, JSONException {
        Profile now = app.profile(), old = Profile.fromJson(now.toJson());
        int had = shownWith(now);
        if (!Tune.apply(now, kind, value)) { app.toast(T.t("Това е последното в този филтър. Промени го от „Какво търся и изключвам“.")); return; }
        keep(now);
        search.edit(url, o -> o.put("mark", "no"));
        before = old; beforeUrl = url;
        String what = kind.equals("word") ? T.t("Вече не търся „") + value + "“" : kind.equals("title") ? T.t("Вече не показвам заглавия с „") + value + "“" : T.t("Вече не търся в: ") + (value.equals("remote") ? T.t("дистанционно") : T.t(land(value)));
        show(what + T.t(". Скрити обяви: ") + (had - shownWith(now)));
    }

    private static String land(String code) {
        switch (code) { case "bg": return "България"; case "ch": return "Швейцария"; case "lu": return "Люксембург"; case "no": return "Норвегия"; case "de": return "Германия"; case "at": return "Австрия"; default: return Places.name(code); }
    }

    private void undo(QuickSearch search) throws IOException, JSONException {
        if (before == null || !before.id.equals(app.profile().id)) return;
        Profile now = app.profile();
        now.words = before.words; now.exclude = before.exclude; now.places = before.places;
        keep(now);
        if (!beforeUrl.isEmpty()) search.edit(beforeUrl, o -> o.put("mark", ""));
        before = null; beforeUrl = "";
        show(T.t("Върнах филтъра, както беше"));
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
            case "tune":
            case "undo":
                if (running || WORKING.get()) { app.toast(T.t("Изчакай търсенето да свърши.")); break; }
                try { if (what.equals("undo")) undo(search); else tune(search, url, String.valueOf(link.getQueryParameter("k")), String.valueOf(link.getQueryParameter("v"))); }
                catch (IOException | JSONException e) { app.toast(T.t("Не се записа.")); }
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
