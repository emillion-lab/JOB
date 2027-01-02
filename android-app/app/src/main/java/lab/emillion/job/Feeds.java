package lab.emillion.job;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads one source described in feeds.json: an open job API ("json"), or a public page of advertisements ("html").
 * A new site is a new entry in that file, not new code. Nothing here signs in, solves a check or hides who is asking:
 * robots.txt is honoured for pages, and a refusal ends the source for this run. No Android classes.
 */
final class Feeds {
    private Feeds() { }

    static final String AGENT = "emillion-lab/JOB (+https://github.com/emillion-lab/JOB)";
    private static final int MAX_BYTES = 9_000_000, MAX_DETAILS = 25;

    interface Sink { /** Returns false when the source may stop: everything further is older. */ boolean take(JSONObject ad) throws JSONException; }
    interface Wish { /** Worth opening its page? Decided by title, place and date: the portion of pages must not go to jobs on another continent. */ boolean worth(JSONObject ad, boolean trustPlace); boolean stopped(); }

    static final class Refused extends IOException { Refused(String m) { super(m); } }

    /** Which sources make sense for these countries. */
    static boolean serves(JSONObject feed, JobFilter f) {
        if (!feed.optBoolean("enabled", true)) return false;
        if (feed.optBoolean("remote") && !f.remote) return false;
        JSONArray only = feed.optJSONArray("countries");
        if (only == null || f.countries.isEmpty()) return true;
        for (int i = 0; i < only.length(); i++) if (f.countries.contains(only.optString(i))) return true;
        return false;
    }

    static void read(JSONObject feed, JobFilter f, Profile who, long since, Wish wish, Sink sink) throws IOException, JSONException {
        List<Map<String, String>> rounds = rounds(feed, f, who);
        Set<String> urls = new HashSet<>();
        int details = 0;
        IOException problem = null; boolean any = false;
        for (Map<String, String> vars : rounds) {
            int pages = Math.max(1, feed.optInt("pages", 1)), step = feed.optInt("pageStep", 1), start = feed.optInt("pageStart", 0);
            for (int page = 0; page < pages; page++) {
                if (wish.stopped()) return;
                vars.put("page", String.valueOf(start + page * step));
                String url = fill(feed.getString("url"), vars), body = feed.has("post") ? fill(feed.get("post").toString(), vars) : null;
                boolean html = feed.optString("type").equals("html");
                String answer;
                try {
                    if (html) checkRules(url);
                    answer = twice(url, body);
                    any = true;
                } catch (Refused e) { throw e; }
                catch (IOException e) { problem = e; break; }   // one bad country or board does not end the others
                List<JSONObject> ads = html ? fromHtml(feed, vars, answer, url) : fromJson(feed, vars, answer);
                boolean more = !ads.isEmpty();
                for (JSONObject ad : ads) {
                    ad.put("feed", feed.getString("name"));
                    if (ad.optString("title").isEmpty() || !ad.optString("url").startsWith("https://") || !urls.add(ad.optString("url"))) continue;
                    JSONObject api = feed.optJSONObject("detailApi"), detail = api != null ? api : feed.optJSONObject("detail");
                    if (detail != null && (ad.optString("text").length() < 400 || ad.optLong("date") == 0) && details < MAX_DETAILS && wish.worth(ad, feed.optBoolean("trustPlace"))) {
                        details++;
                        pause(feed.optInt("gapMs", 1000));
                        try { if (api != null) detailApi(api, ad); else detail(detail, ad); } catch (Refused e) { details = MAX_DETAILS; } catch (IOException ignored) { }
                    }
                    ad.remove("api");
                    if (!sink.take(ad)) more = false;
                }
                if (!more) break;
                pause(feed.optInt("gapMs", 1000));
            }
            pause(feed.optInt("gapMs", 1000));
        }
        if (!any && problem != null) throw problem;
    }

    /** One round for every country, board or search word that the address names. */
    private static List<Map<String, String>> rounds(JSONObject feed, JobFilter f, Profile who) throws JSONException {
        List<String> countries = new ArrayList<>();
        JSONArray only = feed.optJSONArray("countries");
        for (String c : f.countries) {
            boolean ok = only == null;
            for (int i = 0; only != null && i < only.length(); i++) ok |= only.getString(i).equals(c);
            if (ok) countries.add(c);
        }
        Map<String, String> base = new HashMap<>();
        base.put("ccs", String.join(",", countries));
        StringBuilder quoted = new StringBuilder();
        for (String c : countries) quoted.append(quoted.length() > 0 ? "," : "").append('"').append(c).append('"');
        base.put("ccq", quoted.toString());
        base.put("langs", f.languages.isEmpty() ? "en" : String.join(",", f.languages));
        List<Map<String, String>> out = new ArrayList<>();
        out.add(base);
        String all = feed.getString("url") + (feed.has("post") ? feed.get("post") : "");
        if (all.contains("{cc}") || all.contains("{country")) {
            List<Map<String, String>> next = new ArrayList<>();
            for (Map<String, String> m : out) for (String c : countries) {
                Map<String, String> n = new HashMap<>(m);
                n.put("cc", c); n.put("country", Places.name(c)); n.put("countrySlug", Places.name(c).toLowerCase(Locale.ROOT).replace(' ', '-'));
                next.add(n);
            }
            out = next;
        }
        JSONArray boards = feed.optJSONArray("boards");
        if (boards != null) {
            List<Map<String, String>> next = new ArrayList<>();
            for (Map<String, String> m : out) for (int i = 0; i < boards.length(); i++) {
                Map<String, String> n = new HashMap<>(m);
                n.put("board", boards.getString(i));
                next.add(n);
            }
            out = next;
        }
        if (all.contains("{word")) {
            List<Map<String, String>> next = new ArrayList<>();
            List<String> words = new ArrayList<>();
            for (String line : Profile.lines(who.words)) for (String w : line.split(",")) if (!w.trim().isEmpty() && w.matches("[\\x20-\\x7F]+")) words.add(w.trim());
            int cap = feed.optInt("maxWords", 8);
            for (Map<String, String> m : out) for (int i = 0; i < words.size() && i < cap; i++) {
                Map<String, String> n = new HashMap<>(m);
                n.put("word", words.get(i)); n.put("word_", words.get(i).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_")); n.put("word-", Profile.slug(words.get(i)));
                n.put("wordq", enc(words.get(i)));
                next.add(n);
            }
            out = next;
        }
        return out;
    }

    private static String enc(String s) { try { return URLEncoder.encode(s, "UTF-8"); } catch (java.io.UnsupportedEncodingException e) { return s; } }

    static String fill(String template, Map<String, String> vars) {
        for (Map.Entry<String, String> v : vars.entrySet()) template = template.replace("{" + v.getKey() + "}", v.getValue());
        return template;
    }

    // ------------------------------------------------------------ JSON sources
    private static final String[] FIELDS = {"title", "company", "place", "url", "date", "added", "text", "via", "lang", "pay"};

    private static List<JSONObject> fromJson(JSONObject feed, Map<String, String> vars, String answer) throws JSONException {
        Object root = answer.trim().startsWith("[") ? new JSONArray(answer) : new JSONObject(answer);
        Object list = feed.optString("list").isEmpty() ? root : at(root, feed.getString("list"));
        List<JSONObject> out = new ArrayList<>();
        if (!(list instanceof JSONArray)) return out;
        JSONObject map = feed.getJSONObject("fields");
        for (int i = 0; i < ((JSONArray) list).length(); i++) {
            Object o = ((JSONArray) list).get(i);
            if (!(o instanceof JSONObject)) continue;
            JSONObject ad = new JSONObject();
            for (String f : FIELDS) if (map.has(f)) ad.put(f, value(o, fill(map.getString(f), vars)));
            JSONObject api = feed.optJSONObject("detailApi");
            if (api != null) ad.put("api", value(o, fill(api.getString("url"), vars)));
            out.add(tidy(ad));
        }
        return out;
    }

    /** The full text of one advertisement from the same open API that gave the list. */
    private static void detailApi(JSONObject rules, JSONObject ad) throws IOException, JSONException {
        JSONObject o = new JSONObject(twice(ad.optString("api"), null));
        for (String f : FIELDS) if (rules.has(f) && !value(o, rules.getString(f)).trim().isEmpty()) ad.put(f, value(o, rules.getString(f)));
        tidy(ad);
    }

    /** "a.b" is a path; "https://x/{a.b}" is a text with paths in it. */
    private static String value(Object o, String rule) {
        if (rule.startsWith("=")) return rule.substring(1);
        if (!rule.contains("{") && !rule.contains("/")) return text(at(o, rule));
        Matcher m = Pattern.compile("\\{([^}]+)\\}").matcher(rule);
        StringBuffer out = new StringBuffer();
        while (m.find()) m.appendReplacement(out, Matcher.quoteReplacement(text(at(o, m.group(1)))));
        m.appendTail(out);
        return out.toString();
    }

    private static Object at(Object o, String path) {
        // "offices.*.name": the name of every office.
        int star = path.indexOf(".*.");
        if (star > 0) {
            Object list = at(o, path.substring(0, star));
            JSONArray out = new JSONArray();
            for (int i = 0; list instanceof JSONArray && i < ((JSONArray) list).length(); i++) { Object v = at(((JSONArray) list).opt(i), path.substring(star + 3)); if (v != null) out.put(v); }
            return out;
        }
        for (String key : path.split("\\.")) {
            if (o instanceof JSONObject) o = ((JSONObject) o).opt(key);
            else if (o instanceof JSONArray && key.matches("\\d+")) o = ((JSONArray) o).opt(Integer.parseInt(key));
            else return null;
        }
        return o;
    }

    private static String text(Object o) {
        if (o == null || o == JSONObject.NULL) return "";
        if (o instanceof JSONArray) {
            StringBuilder s = new StringBuilder();
            for (int i = 0; i < ((JSONArray) o).length(); i++) s.append(s.length() > 0 ? ", " : "").append(text(((JSONArray) o).opt(i)));
            return s.toString();
        }
        if (o instanceof JSONObject) { JSONArray names = ((JSONObject) o).names(); return names == null ? "" : text(names); }
        return String.valueOf(o);
    }

    // ------------------------------------------------------------ pages
    private static List<JSONObject> fromHtml(JSONObject feed, Map<String, String> vars, String page, String address) throws JSONException {
        List<JSONObject> out = new ArrayList<>();
        JSONObject map = feed.getJSONObject("fields");
        String[] parts = Pattern.compile(feed.getString("split")).split(page);
        for (int i = 1; i < parts.length; i++) {
            JSONObject ad = new JSONObject();
            for (String f : FIELDS) {
                if (!map.has(f)) continue;
                String rule = fill(map.getString(f), vars);
                if (rule.startsWith("=")) { ad.put(f, rule.substring(1)); continue; }
                Matcher m = Pattern.compile(rule, Pattern.DOTALL).matcher(parts[i]);
                ad.put(f, m.find() ? m.group(1) : "");
            }
            String url = plain(ad.optString("url")).trim();
            if (url.startsWith("/")) try { url = new URL(new URL(address), url).toString(); } catch (IOException ignored) { }
            ad.put("url", url.isEmpty() && map.optString("url").isEmpty() ? address : url);
            if (ad.optString("url").equals(address)) ad.put("url", address + "#" + Integer.toHexString((ad.optString("title") + ad.optString("company")).hashCode())).put("listOnly", true);
            out.add(tidy(ad));
        }
        return out;
    }

    private static void detail(JSONObject rules, JSONObject ad) throws IOException, JSONException {
        String url = ad.optString("url");
        checkRules(url);
        String page = twice(url, null).replaceAll("(?is)<(script(?![^>]*json)|style)[^>]*>.*?</\\1>", " ");
        for (String f : FIELDS) {
            if (!rules.has(f)) continue;
            Matcher m = Pattern.compile(rules.getString(f), Pattern.DOTALL).matcher(page);
            if (!m.find()) continue;
            String v = m.group(1);
            // A text taken out of the page's own JSON data still carries its escapes.
            if (v.contains("\\n") || v.contains("\\/") || v.contains("\\u")) try { v = new JSONArray("[\"" + v + "\"]").getString(0); } catch (JSONException ignored) { }
            ad.put(f, v);
        }
        tidy(ad);
    }

    private static JSONObject tidy(JSONObject ad) throws JSONException {
        for (String f : new String[]{"title", "company", "place", "via", "lang", "pay"}) if (ad.has(f)) ad.put(f, plain(ad.optString(f)).replaceAll("\\s+", " ").trim());
        Matcher own = Pattern.compile("(?i)(?:careers?|jobs?|jobdetails|candidate)\\.([\\w-]+)\\.(?:com|ch|net|org)").matcher(ad.optString("company"));
        if (own.matches()) ad.put("company", own.group(1).length() < 5 ? own.group(1).toUpperCase(Locale.ROOT) : own.group(1).substring(0, 1).toUpperCase(Locale.ROOT) + own.group(1).substring(1));
        if (ad.optString("company").matches("[a-z][a-z-]+")) {      // a board's short name: "black-forest-labs"
            StringBuilder nice = new StringBuilder();
            for (String w : ad.optString("company").split("-")) if (!w.isEmpty()) nice.append(nice.length() > 0 ? " " : "").append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
            ad.put("company", nice.toString());
        }
        if (ad.has("url")) ad.put("url", unescape(ad.optString("url")).trim());
        if (ad.has("text")) { String t = plain(ad.optString("text")); ad.put("text", t.length() > 7000 ? t.substring(0, 7000) : t); }
        for (String f : new String[]{"date", "added"}) if (ad.has(f)) ad.put(f, date(ad.optString(f), System.currentTimeMillis()));
        return ad;
    }

    static String plain(String html) {
        String s = html;
        if (s.contains("&lt;")) s = unescape(s);
        s = s.replaceAll("(?i)<(br|/p|/li|/div|/h\\d|/ul|/tr)[^>]*>", "\n").replaceAll("<[^>]*>", " ");
        return unescape(s).replace('\u00a0', ' ').replaceAll("[ \\t]+", " ").replaceAll(" ?\\n[ \\n]*", "\n").trim();
    }

    private static String unescape(String s) {
        if (s.indexOf('&') < 0) return s;
        s = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&nbsp;", " ").replace("&ndash;", "–").replace("&mdash;", "—")
            .replace("&rsquo;", "’").replace("&bull;", "•").replace("&auml;", "ä").replace("&ouml;", "ö").replace("&uuml;", "ü").replace("&eacute;", "é").replace("&egrave;", "è").replace("&agrave;", "à").replace("&szlig;", "ß");
        Matcher m = Pattern.compile("&#(x?)([0-9a-fA-F]{1,6});").matcher(s);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            int c;
            try { c = Integer.parseInt(m.group(2), m.group(1).isEmpty() ? 10 : 16); } catch (NumberFormatException e) { c = ' '; }
            m.appendReplacement(out, Matcher.quoteReplacement(Character.isValidCodePoint(c) ? new String(Character.toChars(c)) : " "));
        }
        return m.appendTail(out).toString().replace("&amp;", "&");
    }

    // ------------------------------------------------------------ dates
    /** Milliseconds, or 0 when the text is not a date. */
    static long date(String s, long now) {
        s = s.trim();
        if (s.isEmpty()) return 0;
        if (s.matches("\\d{13}")) return Long.parseLong(s);
        if (s.matches("\\d{8}T\\d{6}.*")) return Math.min(parse(s.substring(0, 8), "yyyyMMdd"), now);
        if (s.matches("\\d{10}")) return Long.parseLong(s) * 1000;
        if (s.matches("\\d{4}-\\d{2}-\\d{2}.*")) {
            Matcher m = Pattern.compile("(\\d{4}-\\d{2}-\\d{2})[T ](\\d{2}:\\d{2})").matcher(s);
            long t = m.find() ? parse(m.group(1) + " " + m.group(2), "yyyy-MM-dd HH:mm") : parse(s.substring(0, 10), "yyyy-MM-dd");
            return Math.min(t, now);
        }
        for (String p : new String[]{"EEE MMM d HH:mm:ss zzz yyyy", "EEE, d MMM yyyy HH:mm:ss", "MMMM d, yyyy", "MMM d, yyyy", "d MMM yyyy", "dd.MM.yyyy", "dd/MM/yyyy"}) {
            long t = parse(s, p);
            if (t > 0) return Math.min(t, now);
        }
        // Without a year: the latest such day that is not in the future.
        String[][] bg = {{"яну", "Jan"}, {"фев", "Feb"}, {"мар", "Mar"}, {"апр", "Apr"}, {"май", "May"}, {"мая", "May"}, {"юни", "Jun"}, {"юли", "Jul"}, {"авг", "Aug"}, {"сеп", "Sep"}, {"окт", "Oct"}, {"ное", "Nov"}, {"дек", "Dec"}};
        String low = s.toLowerCase(Locale.ROOT);
        for (String[] m : bg) low = low.replaceAll(m[0] + "\\p{L}*\\.?", m[1]);
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        c.setTimeInMillis(now);
        for (int year = c.get(Calendar.YEAR), n = 0; n < 2; n++, year--) for (String p : new String[]{"MMMM d yyyy", "MMM d yyyy", "d MMM yyyy", "dd/MM yyyy"}) {
            long t = parse(low + " " + year, p);
            if (t > 0 && t <= now + 36L * 3600 * 1000) return Math.min(t, now);
        }
        return 0;
    }

    private static long parse(String s, String pattern) {
        SimpleDateFormat f = new SimpleDateFormat(pattern, Locale.ENGLISH);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        f.setLenient(false);
        java.text.ParsePosition at = new java.text.ParsePosition(0);
        java.util.Date d = f.parse(s, at);
        return d == null ? 0 : d.getTime();
    }

    // ------------------------------------------------------------ network
    private static final Map<String, String> RULES = new java.util.concurrent.ConcurrentHashMap<>();

    private static void checkRules(String url) throws IOException {
        URL u = new URL(url);
        String rules = RULES.get(u.getHost());
        if (rules == null) {
            try { rules = http("https://" + u.getHost() + "/robots.txt", null); }
            catch (Refused e) { throw e; }
            catch (Missing none) { rules = ""; }
            RULES.put(u.getHost(), rules);
        }
        if (!AgentRules.robotsAllow(rules, u.getFile().isEmpty() ? "/" : u.getFile())) throw new Refused(T.t("сайтът не допуска автоматично четене"));
    }

    /** A single hiccup of a busy source should not cost a whole day. */
    private static String twice(String url, String body) throws IOException {
        try { return http(url, body); }
        catch (Refused | Missing e) { throw e; }
        catch (IOException e) { pause(2500); return http(url, body); }
    }

    private static final class Missing extends IOException { Missing(String m) { super(m); } }

    static String http(String url, String body) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(15000); c.setReadTimeout(45000);
            c.setRequestProperty("User-Agent", AGENT);
            c.setRequestProperty("Accept", body == null ? "application/json, text/html;q=0.9, */*;q=0.5" : "application/json");
            if (body != null) {
                c.setRequestMethod("POST"); c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                c.getOutputStream().write(body.getBytes(StandardCharsets.UTF_8));
            }
            int code = c.getResponseCode();
            if (code == 401 || code == 403 || code == 429) throw new Refused(T.t("отказа достъп (") + code + ")");
            if (code == 404 || code == 410) throw new Missing(T.t("няма такава страница (") + code + ")");
            if (code >= 400) throw new IOException(T.t("грешка ") + code);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[16384];
            try (InputStream in = c.getInputStream()) { for (int n; (n = in.read(buffer)) > 0; ) { out.write(buffer, 0, n); if (out.size() > MAX_BYTES) throw new IOException(T.t("твърде голям отговор")); } }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally { c.disconnect(); }
    }

    private static void pause(long ms) { try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }
}
