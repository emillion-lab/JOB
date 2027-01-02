package lab.emillion.job;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Reads all sources at once, keeps what the profile asks for and remembers it on the phone. Started by the person (⚡)
 * or every morning (DailyCheck). Runs on its own threads and touches no screen. No Android classes.
 */
final class QuickSearch {
    interface Progress { void say(String message); boolean stopped(); default void judged(JSONObject ad) { } }

    static final int JUDGE_AT_ONCE = 12;              // the free AI allocation is shared by all projects
    private static final int KEEP = 500, KEEP_HIDDEN = 250;
    private static final long DAY = 24L * 3600 * 1000;

    private final File file;
    private final Profile who;

    QuickSearch(File folder, Profile who) { this.file = file(folder, who); this.who = who; }

    static File file(File folder, Profile p) { return new File(folder, "found_" + p.id + ".json"); }

    /** {"at":ms,"jobs":[…],"hidden":[…],"sources":[…],"seen":n} */
    JSONObject load() {
        try { return new JSONObject(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8)); }
        catch (IOException | JSONException e) { return new JSONObject(); }
    }

    private static final Object LOCK = new Object();

    private void save(JSONObject all) throws IOException {
        File next = new File(file.getPath() + ".new");
        try (FileOutputStream out = new FileOutputStream(next)) { out.write(all.toString().getBytes(StandardCharsets.UTF_8)); }
        if (!next.renameTo(file)) throw new IOException(T.t("не мога да запиша резултатите"));
    }

    private static final class Source { String name; int read, kept; String error = ""; }

    /** Returns how many new suitable advertisements came. */
    int run(String feeds, Progress progress) throws IOException, JSONException {
        final long now = System.currentTimeMillis();
        final JobFilter filter = new JobFilter(who, now);
        JSONObject before = load();
        long last = before.optLong("at"), window = Math.max(1, Math.min(who.days, 14)) * DAY;
        // The first time a week back; afterwards from a little before the last check. New words need the past again.
        boolean sameWish = before.optString("wish").equals(wish());
        final long since = last == 0 || !sameWish ? now - Math.min(window, 7 * DAY) : Math.max(now - window, last - 6L * 3600 * 1000);

        final JSONArray list = new JSONObject(feeds).getJSONArray("feeds");
        final List<Source> sources = Collections.synchronizedList(new ArrayList<>());
        final List<JSONObject> kept = Collections.synchronizedList(new ArrayList<>()), hidden = Collections.synchronizedList(new ArrayList<>());
        final int[] total = {0}, done = {0};
        ExecutorService pool = Executors.newFixedThreadPool(8);
        List<JSONObject> mine = new ArrayList<>();
        for (int i = 0; i < list.length(); i++) if (Feeds.serves(list.getJSONObject(i), filter)) mine.add(list.getJSONObject(i));
        final int count = mine.size();
        progress.say(T.t("Чета ") + count + T.t(" източника…"));
        for (final JSONObject feed : mine) {
            final Source s = new Source();
            s.name = feed.optString("name");
            sources.add(s);
            pool.execute(() -> {
                try {
                    Feeds.read(feed, filter, who, since, new Feeds.Wish() {
                        @Override public boolean worth(JSONObject ad, boolean trust) { return filter.check(ad.optString("title"), ad.optString("place"), ad.optLong("date"), "", "", trust).keep(); }
                        @Override public boolean stopped() { return progress.stopped(); }
                    }, ad -> {
                        long added = ad.optLong("added", 0);
                        if (added > 0 && added < since) return false;
                        s.read++;
                        synchronized (total) { total[0]++; }
                        JobFilter.Answer a = filter.check(ad.optString("title"), ad.optString("place"), ad.optLong("date"), ad.optString("text"), ad.optString("lang"), feed.optBoolean("trustPlace"));
                        ad.put("rank", a.rank);
                        if (a.keep()) { s.kept++; ad.put("hit", a.detail); kept.add(ad); }
                        // Only what matched the wish is worth explaining; the other thousands are just other trades.
                        else if (!a.reason.equals(JobFilter.WORDS) && !a.reason.equals(JobFilter.OLD)) {
                            hidden.add(new JSONObject().put("title", ad.optString("title")).put("company", ad.optString("company")).put("place", ad.optString("place"))
                                .put("url", ad.optString("url")).put("feed", s.name).put("why", a.reason).put("detail", a.detail).put("date", ad.optLong("date")));
                        }
                        return true;
                    });
                // Throwable: a careless pattern in the live source list may overflow the stack; that must cost one source, not the app.
                } catch (Throwable e) { s.error = e instanceof IOException && e.getMessage() != null ? e.getMessage() : T.t("неочакван вид на отговора"); }
                if (!s.error.isEmpty()) progress.say(s.name + ": " + s.error);
                synchronized (done) { done[0]++; progress.say(T.t("Източници ") + done[0] + T.t(" от ") + count + T.t(" · прочетени ") + total[0] + T.t(" · подходящи ") + kept.size()); }
            });
        }
        pool.shutdown();
        boolean everySource = false;
        try { everySource = pool.awaitTermination(8, TimeUnit.MINUTES); if (!everySource) pool.shutdownNow(); }
        catch (InterruptedException e) { pool.shutdownNow(); Thread.currentThread().interrupt(); }

        synchronized (LOCK) {
            JSONObject old = load();
            JSONArray oldJobs = old.optJSONArray("jobs");
            List<JSONObject> all = new ArrayList<>();
            // What was found earlier stays while it still fits the present wish, and always when the person marked it.
            for (int i = 0; oldJobs != null && i < oldJobs.length(); i++) {
                JSONObject o = oldJobs.getJSONObject(i);
                boolean marked = !o.optString("mark").isEmpty();
                long when = o.optLong("date") > 0 ? o.optLong("date") : o.optLong("foundAt");
                if (!marked && (now - when > Math.max(who.days, 1) * DAY || !filter.check(o.optString("title"), o.optString("place"), 0, o.optString("text"), o.optString("lang"), true).keep())) continue;
                if (marked && now - o.optLong("foundAt") > 120 * DAY) continue;
                all.add(o.put("fresh", false));
            }
            int fresh = 0;
            for (JSONObject ad : new ArrayList<>(kept)) {
                JSONObject twin = twin(all, ad);
                if (twin != null) { join(twin, ad); continue; }
                ad.remove("added");
                all.add(ad.put("foundAt", now).put("fresh", true).put("tag", Places.tag(ad.optString("place"))).put("seenAt", new JSONArray().put(source(ad))));
                fresh++;
            }
            all.sort((a, b) -> Long.compare(when(b), when(a)));
            JSONArray jobs = new JSONArray(), out = new JSONArray(), report = new JSONArray();
            // The newest ones are kept, but the closest to the wanted words are shown first.
            List<JSONObject> shown = new ArrayList<>();
            for (JSONObject o : all) if (shown.size() < KEEP || !o.optString("mark").isEmpty()) shown.add(o);
            shown.sort((a, b) -> Integer.compare(b.optInt("rank"), a.optInt("rank")));
            for (JSONObject o : shown) jobs.put(o);
            Map<String, Boolean> once = new HashMap<>();
            for (JSONObject h : new ArrayList<>(hidden)) if (out.length() < KEEP_HIDDEN && once.put(h.optString("title").toLowerCase(java.util.Locale.ROOT) + h.optString("company").toLowerCase(java.util.Locale.ROOT), true) == null) out.put(h);
            for (Source s : new ArrayList<>(sources)) report.put(new JSONObject().put("name", s.name).put("read", s.read).put("kept", s.kept).put("error", s.error));
            // A stopped or failed round must not hide what it did not read from the next one.
            boolean complete = everySource && !progress.stopped() && total[0] > 0;
            save(new JSONObject().put("at", complete ? now : last).put("wish", complete ? wish() : old.optString("wish")).put("jobs", jobs).put("hidden", out.length() > 0 || complete ? out : old.optJSONArray("hidden"))
                .put("sources", report).put("seen", total[0]).put("since", since));
            return fresh;
        }
    }

    /**
     * Advertisements read from the person's own screen: only a title, a company and a place. Those that fit the wish are looked up in the
     * open index the search uses anyway, for the full text and the employer's address. The others stay in the hidden list with the reason.
     * Returns {fit the wish, found with text, new, then dropped for: no search word, excluded word, place, language, text not found}.
     */
    int[] addSeen(List<ScreenAds.Ad> ads, String feeds, Progress progress) throws IOException, JSONException {
        final long now = System.currentTimeMillis();
        JobFilter filter = new JobFilter(who, now);
        List<JSONObject> mine = new ArrayList<>();
        JSONArray words = new JSONArray(), out = new JSONArray();
        int[] dropped = new int[5];
        for (ScreenAds.Ad a : ads) {
            JobFilter.Answer ok = filter.check(a.title, a.place, 0, "", "", true);
            if (!ok.keep()) {
                dropped[ok.reason.equals(JobFilter.WORDS) ? 0 : ok.reason.equals(JobFilter.EXCLUDED) ? 1 : ok.reason.equals(JobFilter.PLACE) ? 2 : 3]++;
                out.put(new JSONObject().put("title", a.title).put("company", a.company).put("place", a.place).put("url", lookFor(a.title, a.company)).put("feed", T.t("от твоя екран"))
                    .put("why", ok.reason.equals(JobFilter.WORDS) ? T.t("заглавието") : ok.reason).put("detail", ok.reason.equals(JobFilter.WORDS) ? T.t("няма твоя дума за търсене") : ok.detail));
                continue;
            }
            if (mine.size() >= 80) continue;
            mine.add(new JSONObject().put("title", a.title).put("company", a.company).put("place", a.place).put("rank", ok.rank).put("hit", ok.detail));
            words.put(java.net.URLEncoder.encode(core(a.title) + " " + core(a.company), "UTF-8"));
        }
        final List<JSONObject> index = new ArrayList<>();
        JSONArray list = new JSONObject(feeds).getJSONArray("feeds");
        for (int i = 0; words.length() > 0 && i < list.length(); i++) if (list.getJSONObject(i).optString("name").equals("freehire по думи")) {
            JSONObject feed = new JSONObject(list.getJSONObject(i).toString());
            feed.put("boards", words).put("url", feed.getString("url").replace("limit=100", "limit=20").replaceAll("&posting_language=\\{langs\\}", ""));
            final int[] asked = {0};
            try {
                Feeds.read(feed, filter, who, 0, new Feeds.Wish() {
                    @Override public boolean worth(JSONObject ad, boolean trust) { return false; }
                    @Override public boolean stopped() {
                        if (asked[0] < mine.size()) progress.say(T.t("Търся текста на обява ") + ++asked[0] + T.t(" от ") + mine.size() + T.t(". Списъкът долу още е старият."));
                        return progress.stopped();
                    }
                }, ad -> { index.add(ad); return true; });
            } catch (IOException e) { progress.say(T.t("Общият списък не отговори. Показвам само длъжност и фирма.")); }
        }
        int withText = 0;
        List<JSONObject> ready = new ArrayList<>();
        for (JSONObject m : mine) {
            JSONObject best = null;
            // A firm may open the same role in ten countries, each with its own language: only the one in the same place counts.
            for (JSONObject ad : index) if ((ad.optString("place").isEmpty() || Places.fits(ad.optString("place"), filter.countries, filter.remote, false)) && sameSeen(m, ad) && (best == null || board(best) && !board(ad) || board(best) == board(ad) && ad.optString("text").length() > best.optString("text").length())) best = ad;
            if (best != null) {
                // Now the whole text is known: the language it asks for can still drop it.
                JobFilter.Answer full = filter.check(best.optString("title"), m.optString("place"), 0, best.optString("text"), best.optString("lang"), true);
                if (!full.keep()) {
                    dropped[full.reason.equals(JobFilter.LANGUAGE) ? 3 : 1]++;
                    out.put(new JSONObject().put("title", best.optString("title")).put("company", best.optString("company")).put("place", m.optString("place")).put("url", best.optString("url")).put("feed", T.t("от твоя екран")).put("why", full.reason).put("detail", full.detail));
                    continue;
                }
                withText++;
                ready.add(best.put("rank", m.optInt("rank")).put("hit", m.optString("hit")).put("place", m.optString("place")).put("date", 0));
                continue;
            }
            // Without the text nobody knows what it asks for: it is not called suitable. German advertisements are marked m/w/d, English ones f/m/d.
            boolean german = filter.languages.size() > 0 && !filter.languages.contains("de") && m.optString("title").matches("(?i).*\\b(m\\s*/\\s*w|w\\s*/\\s*m)\\s*/\\s*[dx]\\b.*|.*\\w[:*]in(nen)?\\b.*|.*/-?in\\b.*");
            dropped[german ? 3 : 4]++;
            out.put(new JSONObject().put("title", m.optString("title")).put("company", m.optString("company")).put("place", m.optString("place")).put("url", lookFor(m.optString("title"), m.optString("company"))).put("feed", T.t("от твоя екран"))
                .put("why", german ? T.t("език") : T.t("непроверена")).put("detail", german ? T.t("заглавието е като на немска обява") : T.t("не намерих текста. Натисни я, ако искаш да я видиш сам")));
        }
        int fresh = 0;
        synchronized (LOCK) {
            JSONObject all = load();
            JSONArray had = all.optJSONArray("jobs");
            List<JSONObject> jobs = new ArrayList<>();
            for (int i = 0; had != null && i < had.length(); i++) {
                JSONObject o = had.getJSONObject(i).put("fresh", false);
                if (o.optBoolean("listOnly") && o.optString("text").isEmpty() && o.optString("mark").isEmpty() && o.optString("url").startsWith("https://www.google.com/")) continue;   // 0.15 put the unread ones here
                jobs.add(o);
            }
            for (JSONObject ad : ready) {
                ad.put("feed", T.t("от твоя екран"));
                JSONObject twin = twin(jobs, ad);
                if (twin != null) { join(twin, ad); twin.put("fresh", true); continue; }
                ad.remove("added");
                jobs.add(ad.put("foundAt", now).put("fresh", true).put("tag", Places.tag(ad.optString("place"))).put("seenAt", new JSONArray().put(source(ad))));
                fresh++;
            }
            jobs.sort((a, b) -> Integer.compare(b.optInt("rank"), a.optInt("rank")));
            save(all.put("jobs", new JSONArray(jobs)).put("hidden", out));
        }
        return new int[]{ready.size(), withText, fresh, dropped[0], dropped[1], dropped[2], dropped[3], dropped[4]};
    }

    private static String lookFor(String title, String company) throws IOException {
        return "https://www.google.com/search?q=" + java.net.URLEncoder.encode("\"" + title + "\" " + company + " careers -site:linkedin.com -site:indeed.com -site:jobs.ch -site:jobup.ch -site:jobscout24.ch", "UTF-8");
    }

    /** The profile that is switched on now, unless nothing on the screen fits it while another one has something. */
    static Profile bestFor(List<ScreenAds.Ad> ads, List<Profile> all, Profile now) {
        Profile best = now;
        int most = fits(ads, now);
        if (most == 0) for (Profile p : all) { int n = fits(ads, p); if (n > most) { most = n; best = p; } }
        return best;
    }

    private static int fits(List<ScreenAds.Ad> ads, Profile p) {
        if (Profile.lines(p.words).isEmpty()) return 0;
        JobFilter f = new JobFilter(p, System.currentTimeMillis());
        int n = 0;
        for (ScreenAds.Ad a : ads) if (f.check(a.title, a.place, 0, "", "", true).keep()) n++;
        return n;
    }

    /** As sameJob, but a letter read wrongly from a picture or a longer title must not separate them. */
    static boolean sameSeen(JSONObject seen, JSONObject ad) {
        if (sameJob(seen, ad)) return true;
        java.util.Set<String> t = words(seen.optString("title")), u = words(ad.optString("title"));
        int same = 0;
        for (String w : t) if (u.contains(w)) same++;
        if (same < 2 || same < 0.8 * Math.max(t.size(), u.size())) return false;
        // "Senior" and "Expert" of the same title are two openings.
        for (String rank : new String[]{"senior", "junior", "expert", "lead", "head", "principal", "director", "specialist", "associate"}) if (t.contains(rank) != u.contains(rank)) return false;
        java.util.Set<String> a = words(seen.optString("company")), b = words(ad.optString("company"));
        String whole = String.join("", b), mine = String.join("", a);
        if (!mine.isEmpty() && !whole.isEmpty() && (whole.contains(mine) || whole.length() > 3 && mine.contains(whole))) return true;     // "Swiss Life" and "swisslife"
        for (String w : a) if (w.length() > 1 && !COMMON.contains(" " + w + " ")) for (String v : b)
            if (v.equals(w) || Math.min(v.length(), w.length()) >= 5 && Math.abs(v.length() - w.length()) <= 2 && (v.startsWith(w) || w.startsWith(v))) return true;   // "Rocken®" read as "Rockene"
        return false;
    }

    /** "Universität Zürich" and "University of Zurich" are one place: umlauts written either way and the few words that change with the language. */
    private static java.util.Set<String> words(String s) {
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        for (String w : core(s).replace("ae", "a").replace("oe", "o").replace("ue", "u").split(" ")) {
            if (w.matches("universit(y|at|e|a)")) w = "university";
            else if (w.matches("hospital|spital|hopital")) w = "hospital";
            else if (w.matches("federal|bundes|bund")) w = "federal";
            if (!w.isEmpty() && !w.matches("\\d+|of|the|and|und|et|ag|sa|gmbh|ltd|inc|m|f|w|d|x|in|for|fur")) out.add(w);
        }
        return out;
    }

    private static long when(JSONObject o) { return o.optLong("date") > 0 ? o.optLong("date") : o.optLong("foundAt"); }

    private String wish() { return Integer.toHexString((who.words + "|" + who.exclude + "|" + who.places + "|" + who.languages + "|" + who.days).hashCode()); }

    private static String source(JSONObject ad) {
        String via = ad.optString("via");
        return via.isEmpty() || via.equalsIgnoreCase(ad.optString("feed")) ? ad.optString("feed") : ad.optString("feed") + " ← " + via;
    }

    private static JSONObject twin(List<JSONObject> all, JSONObject ad) {
        for (JSONObject o : all) if (o.optString("url").equals(ad.optString("url")) || sameJob(o, ad)) return o;
        return null;
    }

    /** The same opening as two sources write it: "Bank Julius Bär & Co. AG" and "Julius Baer", "(f/m/d) 100%" or not. */
    static boolean sameJob(JSONObject a, JSONObject b) {
        String t = core(a.optString("title")), u = core(b.optString("title"));
        if (t.isEmpty() || !t.equals(u)) return false;
        String x = start(a), y = start(b);
        if (x.length() > 200 && x.equals(y)) return true;
        if (!a.optString("place").isEmpty() && !b.optString("place").isEmpty()) {
            String p = Places.tag(a.optString("place")), q = Places.tag(b.optString("place"));
            if (!p.isEmpty() && !q.isEmpty() && !p.equals(q)) return false;
        }
        for (String w : core(a.optString("company")).split(" ")) if (w.length() > 2 && !COMMON.contains(" " + w + " ") && (" " + core(b.optString("company")) + " ").contains(" " + w + " ")) return true;
        // Some boards put their own name where the employer should stand; a long equal title is then enough.
        boolean unnamed = BOARDS.contains("|" + core(a.optString("company")) + "|") || BOARDS.contains("|" + core(b.optString("company")) + "|") || a.optString("company").isEmpty() || b.optString("company").isEmpty();
        return unnamed && t.split(" ").length >= 4;
    }

    private static final String COMMON = " bank group gmbh the and services service international global switzerland schweiz suisse luxembourg bulgaria careers jobs www com holding europe company ltd limited inc llc ag sa solutions consulting association college management ";
    private static final String BOARDS = "|jobup|jobcloud ag|jobup ch|jobs ch|jobgether|xing|randstad medium priority|";

    static String core(String s) {
        return (" " + s.toLowerCase(java.util.Locale.ROOT).replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("é", "e").replace("è", "e").replace("ß", "ss") + " ")
            .replaceAll("\\(\\s*[mfwdxhn](\\s*[/|,*]\\s*[mfwdxhn])+\\s*\\)|\\(all genders\\)|\\d+ ?(%|-\\s*\\d+ ?%)|\\blimited\\b", " ").replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    private static String start(JSONObject o) { String t = core(o.optString("text")); return t.length() > 260 ? t.substring(0, 260) : t; }

    /** One advertisement seen in two places: remember both, keep the longer text and the address nearer to the employer. */
    private static void join(JSONObject have, JSONObject also) throws JSONException {
        JSONArray at = have.optJSONArray("seenAt");
        if (at == null) have.put("seenAt", at = new JSONArray());
        boolean known = false;
        for (int i = 0; i < at.length(); i++) known |= at.optString(i).equals(source(also));
        if (!known && at.length() < 6) at.put(source(also));
        if (also.optString("text").length() > have.optString("text").length() + 200) have.put("text", also.optString("text"));
        if (!board(also) && (board(have) || have.optString("url").contains("//freehire.me/") && !also.optString("url").contains("//freehire.me/"))) have.put("url", also.optString("url")).put("via", also.optString("via")).put("feed", also.optString("feed")).remove("listOnly");
    }

    /** True when the link leads to a job board, so the employer's own page still has to be found. */
    static boolean board(JSONObject ad) {
        return ad.optBoolean("listOnly") || ad.optString("via").matches("(?i)linkedin|jobsch|jobs\\.ch|xing|efinancialcareers|jobgether|whatjobs.*|jobroom|profession|himalayas|themuse|arbeitnow|eures|indeed|startupjobs|jobtech|dynamitejobs|4dayweek|devglobaljobs|ictjobs");
    }

    // ------------------------------------------------------------ AI and the person's own marks
    interface Edit { void on(JSONObject job) throws JSONException; }

    void edit(String url, Edit change) throws IOException, JSONException {
        synchronized (LOCK) {
            JSONObject all = load();
            JSONArray jobs = all.optJSONArray("jobs");
            for (int i = 0; jobs != null && i < jobs.length(); i++) if (jobs.getJSONObject(i).optString("url").equals(url)) { change.on(jobs.getJSONObject(i)); save(all); return; }
        }
    }

    JSONObject find(String url) {
        JSONArray jobs = load().optJSONArray("jobs");
        for (int i = 0; jobs != null && i < jobs.length(); i++) if (jobs.optJSONObject(i).optString("url").equals(url)) return jobs.optJSONObject(i);
        return null;
    }

    void judge(JSONObject ad) throws Exception {
        final JSONObject v = Ai.judge(ad, who);
        // The board's own place is more exact than the model's wording.
        edit(ad.optString("url"), o -> o.put("ai", v));
    }

    /** Lets the model read the best new ones in full. Returns how many it called suitable. */
    static boolean offline(Exception e) { return e instanceof java.net.UnknownHostException || e instanceof java.net.ConnectException || e instanceof java.net.NoRouteToHostException; }

    int judgeBest(int most, Progress progress) throws Exception {
        JSONArray jobs = load().optJSONArray("jobs");
        List<JSONObject> open = new ArrayList<>();
        for (int i = 0; jobs != null && i < jobs.length(); i++) {
            JSONObject o = jobs.getJSONObject(i);
            if (!o.has("ai") && o.optString("mark").isEmpty() && o.optString("text").length() >= 400) open.add(o);
        }
        open.sort((a, b) -> a.optBoolean("fresh") != b.optBoolean("fresh") ? (a.optBoolean("fresh") ? -1 : 1) : b.optInt("rank") - a.optInt("rank"));
        // One employer with ten similar openings must not use up the whole portion.
        Map<String, Integer> perCompany = new HashMap<>();
        open.removeIf(o -> perCompany.merge(core(o.optString("company")), 1, Integer::sum) > 2 && !o.optString("company").isEmpty());
        int good = 0, failed = 0, waited = 0;
        for (int i = 0; i < Math.min(most, open.size()) && !progress.stopped(); i++) {
            progress.say(T.t("ИИ чете ") + (i + 1) + T.t(" от ") + Math.min(most, open.size()) + ": " + open.get(i).optString("title"));
            try { judge(open.get(i)); failed = 0; }
            catch (Ai.Failure e) { if (e.dayLimit) throw e; if (++failed >= 2) throw e; continue; }
            catch (JSONException | IOException e) {
                // A tunnel or a lost signal: the same advertisement again when the network is back, for up to five minutes.
                if (offline(e) && waited++ < 30) {
                    progress.say(T.t("Няма интернет. Чакам да се върне…"));
                    for (int s = 0; s < 10 && !progress.stopped(); s++) Thread.sleep(1000);
                    i--; continue;
                }
                if (++failed >= 3) throw e;
                continue;
            }
            waited = 0;
            JSONObject now = find(open.get(i).optString("url"));
            if (now != null) progress.judged(now);
            if (now != null && now.optJSONObject("ai") != null && now.optJSONObject("ai").optString("verdict").equals("yes")) good++;
        }
        return good;
    }
}
