package lab.emillion.job;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** The agent's decisions that must not depend on the model. No Android classes, so it runs in a plain JVM test. */
final class AgentRules {
    private AgentRules() { }

    static final int SHORT_TEXT = 900;

    /** Milliseconds to wait before the next page; never longer than the longer gap, whatever the clock says. */
    static long pause(long now, long lastLoad, long gap, long lastOfSite, long siteGap) {
        long until = Math.max(lastLoad + gap, lastOfSite + siteGap);
        return Math.max(0, Math.min(until - now, Math.max(gap, siteGap)));
    }

    // ------------------------------------------------------------ robots.txt (RFC 9309: longest match, allow wins a tie)
    static boolean robotsAllow(String robots, String pathAndQuery) {
        List<String[]> rules = new ArrayList<>();
        boolean groupApplies = false, lastWasAgent = false;
        for (String raw : robots.split("\\r?\\n|\\r")) {
            String line = raw.replaceFirst("#.*", "").trim();
            int colon = line.indexOf(':');
            if (colon < 0) continue;
            String key = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            String value = line.substring(colon + 1).trim();
            if (key.equals("user-agent")) {
                if (!lastWasAgent) groupApplies = false;
                if (value.equals("*")) groupApplies = true;
                lastWasAgent = true;
            } else if (key.equals("allow") || key.equals("disallow")) {
                lastWasAgent = false;
                if (groupApplies && !value.isEmpty()) rules.add(new String[]{key, value});
            }
        }
        int best = -1;
        boolean allowed = true;
        for (String[] rule : rules) {
            if (!robotsMatch(rule[1], pathAndQuery)) continue;
            int length = rule[1].length();
            if (length > best || (length == best && rule[0].equals("allow"))) {
                best = length;
                allowed = rule[0].equals("allow");
            }
        }
        return allowed;
    }

    private static boolean robotsMatch(String pattern, String path) {
        boolean anchored = pattern.endsWith("$");
        String body = anchored ? pattern.substring(0, pattern.length() - 1) : pattern;
        StringBuilder regex = new StringBuilder();
        for (String part : body.split("\\*", -1)) {
            if (regex.length() > 0) regex.append(".*");
            regex.append(Pattern.quote(part));
        }
        if (!anchored) regex.append(".*");
        return Pattern.compile(regex.toString(), Pattern.DOTALL).matcher(path).matches();
    }

    // ------------------------------------------------------------ model output
    /** First balanced JSON object in the reply. */
    static JSONObject firstJson(String text) throws JSONException {
        for (int start = text.indexOf('{'); start >= 0; start = text.indexOf('{', start + 1)) {
            int depth = 0;
            boolean inString = false;
            for (int i = start; i < text.length(); i++) {
                char c = text.charAt(i);
                if (inString) {
                    if (c == '\\') i++;
                    else if (c == '"') inString = false;
                } else if (c == '"') inString = true;
                else if (c == '{') depth++;
                else if (c == '}' && --depth == 0) {
                    try { return new JSONObject(text.substring(start, i + 1)); }
                    catch (JSONException broken) { break; }
                }
            }
        }
        throw new JSONException("no JSON object in the reply");
    }

    private static String fold(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    static boolean quoted(String text, String quote) {
        String q = fold(quote);
        return q.length() >= 4 && fold(text).contains(q);
    }

    /**
     * Turns the model's reading into a verdict. A foreign language counts as a requirement only when the
     * quote the model gives really stands in the advertisement; otherwise it is reported as unconfirmed.
     */
    static JSONObject verdict(JSONObject ai, String text, Profile who) throws JSONException {
        JSONObject out = new JSONObject();
        // Only what the advertisement asks for counts. A skill of the candidate that it does not mention has no field
        // here, so it cannot lower the score.
        JSONArray needs = ai.optJSONArray("requirements");
        double weight = 0, covered = 0;
        int asked = 0, met = 0;
        List<String> missing = new ArrayList<>();
        for (int i = 0; needs != null && i < needs.length(); i++) {
            JSONObject n = needs.optJSONObject(i);
            if (n == null || n.optString("need").trim().isEmpty()) continue;
            // Languages have their own rule below.
            if (n.optString("need").matches("(?iu).*(език|language|англий|english|немск|german|френск|french).*")) continue;
            boolean must = n.optBoolean("must", true);
            String have = n.optString("have").toLowerCase(Locale.ROOT);
            double w = must ? 2 : 0.5, part = have.startsWith("yes") ? 1 : have.startsWith("part") ? 0.6 : 0;
            weight += w; covered += w * part; asked++;
            if (part == 1) met++;
            if (must && part == 0) missing.add(n.optString("need").trim());
        }
        double coverage = weight < 4 ? 0.7 : covered / weight;   // hardly any stated requirement: neutral, not bad
        int role = Math.max(0, Math.min(10, ai.optInt("role_fit", 0)));
        int score = (int) Math.round(role * 5.5 + coverage * 35) + (who.wantsAi() && ai.optBoolean("ai_role", false) ? 10 : 0);
        if (role <= 3) score = Math.min(score, 40);
        boolean partial = text.length() < SHORT_TEXT;
        List<String> required = new ArrayList<>(), preferred = new ArrayList<>(), unconfirmed = new ArrayList<>();
        JSONArray languages = ai.optJSONArray("languages");
        for (int i = 0; languages != null && i < languages.length(); i++) {
            JSONObject l = languages.optJSONObject(i);
            if (l == null) continue;
            String name = l.optString("language").trim();
            if (name.isEmpty() || who.speaks(name)) continue;
            if (!l.optString("level").toLowerCase(Locale.ROOT).startsWith("requir")) preferred.add(name);
            else if (quoted(text, l.optString("quote"))) required.add(name);
            else unconfirmed.add(name);
        }
        String pay = ai.isNull("salary") ? "" : ai.optString("salary").trim();
        if (!pay.isEmpty() && !quoted(text, pay)) pay = "";
        String payFit = pay.isEmpty() ? "unknown" : ai.optString("salary_fit", "unknown");

        if (!required.isEmpty()) score = Math.min(score, 25);
        if ("below".equals(payFit)) score = Math.min(score, 35);
        if (ai.has("location_ok") && !ai.isNull("location_ok") && !ai.optBoolean("location_ok", true)) score = Math.min(score, 30);
        boolean isJob = ai.optBoolean("is_job", true);
        if (!isJob) score = 0;
        // Never a clean "yes" on an excerpt or on an unconfirmed language claim: the person has to look.
        String verdict = score >= 65 && !partial && unconfirmed.isEmpty() ? "yes" : score >= 45 ? "maybe" : "no";

        String language = !required.isEmpty() ? T.t("Иска ") + String.join(", ", required)
            : !unconfirmed.isEmpty() ? T.t("Може да иска ") + String.join(", ", unconfirmed) + T.t(" (провери)")
            : !preferred.isEmpty() ? String.join(", ", preferred) + T.t(" е предимство")
            : partial ? T.t("Език: неясно, само откъс") : T.t("Не иска друг език");
        out.put("role", role).put("score", score).put("verdict", verdict).put("isJob", isJob).put("partial", partial);
        out.put("language", language).put("salary", pay).put("salaryFit", payFit);
        out.put("asked", asked).put("met", met).put("missing", String.join(", ", missing.subList(0, Math.min(4, missing.size()))));
        out.put("reason", ai.optString("reason").trim());
        out.put("workMode", ai.optString("work_mode", "unknown"));
        out.put("location", ai.optString("location").trim());
        out.put("aiRole", ai.optBoolean("ai_role", false));
        return out;
    }

    /** Two readings of one advertisement. When only one of them says no, the person has to look. */
    static JSONObject together(JSONObject first, JSONObject second) throws JSONException {
        int a = first.optInt("score"), b = second.optInt("score");
        if ((a >= 45) == (b >= 45)) return second;
        return second.put("score", Math.max(45, (a + b) / 2)).put("verdict", "maybe")
            .put("reason", T.t("Двата модела не са съгласни (") + a + T.t(" и ") + b + "). " + second.optString("reason"));
    }

    /** Which listing entries to open; only valid, unique positions, capped. */
    /** Two sites showing one advertisement: same title and employer, and places that do not contradict each other. */
    static boolean sameAd(String title, String company, String place, String title2, String company2, String place2) {
        String t = plain(title), c = plain(company);
        if (t.isEmpty() || c.isEmpty() || !t.equals(plain(title2)) || !c.equals(plain(company2))) return false;
        String a = plain(place), b = plain(place2);
        if (a.isEmpty() || b.isEmpty()) return true;
        for (String word : a.split(" ")) if (word.length() > 2 && (" " + b + " ").contains(" " + word + " ")) return true;
        return false;
    }

    private static String plain(String s) {
        return (" " + String.valueOf(s).toLowerCase(java.util.Locale.ROOT) + " ")
            .replaceAll("\\(\\s*[mfwdxh](\\s*[/|,*]\\s*[mfwdxh])+\\s*\\)|\\(all genders\\)", " ")
            .replaceAll("[^\\p{L}\\p{N}]+", " ")
            .replaceAll("(?<= )(ag|gmbh|ltd|limited|inc|llc|plc|sa|se|bv|eood|ood|ad|еоод|оод|ад)(?= )", " ")
            .replaceAll(" +", " ").trim();
    }

    static List<Integer> picks(JSONObject ai, int size, int cap) {
        List<Integer> out = new ArrayList<>();
        JSONArray open = ai.optJSONArray("open");
        for (int i = 0; open != null && i < open.length() && out.size() < cap; i++) {
            int n = open.optInt(i, -1);
            if (n >= 0 && n < size && !out.contains(n)) out.add(n);
        }
        return out;
    }
}
