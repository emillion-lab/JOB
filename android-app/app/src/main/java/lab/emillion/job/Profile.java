package lab.emillion.job;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Who the agent searches for. Kept only on the phone (and sent to the AI together with each question).
 * What the person sees in the editor is exactly what the model gets. No Android classes: runs in a JVM test.
 */
final class Profile {
    static final String MAIN = "main";

    String id = MAIN, name = "", goal = "", about = "", languages = "", words = "", places = "", sites = "";
    boolean standardSites = true;

    static Profile main() {
        Profile p = new Profile();
        p.name = "ИИ + ITSM";
        p.goal = "Старша роля, която съчетава ИИ (LLM инструменти, автоматизация, внедряване на ИИ, AI operations) с управление на ИТ услуги, " +
            "service delivery, операции или трансформация.\nМясто: София или дистанционно от България, над 4000 евро нето на месец; " +
            "или Швейцария с преместване, над 6500 евро нето на месец.\nЧисто управление на услуги без ИИ става, но с по-ниска оценка.\n" +
            "Не искам: програмиране, data science, продажби, младши роли.";
        p.about = "Над 20 години управление на ИТ услуги в големи компании (HP, DXC, IBM). ITIL, PRINCE2, ServiceNow, Jira. Инциденти, проблеми, " +
            "промени, SLA, доставчици, ескалации, отчети. Води около 45 проекта с ИИ, като насочва ИИ, без сам да програмира.";
        p.languages = "български, английски";
        p.words = "service delivery manager\nAI operations manager\nAI transformation manager\nIT service manager\nmajor incident manager";
        p.places = "Sofia, Bulgaria\nSwitzerland";
        return p;
    }

    /** The first profile keeps the storage names of earlier versions, so its results survive. */
    String key(String base) { return id.equals(MAIN) ? base : base + "_" + id; }

    JSONObject toJson() throws JSONException {
        return new JSONObject().put("id", id).put("name", name).put("goal", goal).put("about", about).put("languages", languages)
            .put("words", words).put("places", places).put("sites", sites).put("standardSites", standardSites);
    }

    static Profile fromJson(JSONObject o) {
        Profile p = new Profile();
        p.id = o.optString("id", MAIN).replaceAll("[^A-Za-z0-9]", "");
        p.name = o.optString("name"); p.goal = o.optString("goal"); p.about = o.optString("about");
        p.languages = o.optString("languages"); p.words = o.optString("words"); p.places = o.optString("places");
        p.sites = o.optString("sites"); p.standardSites = o.optBoolean("standardSites", true);
        return p;
    }

    /** Never empty; unusable entries are dropped. */
    static List<Profile> parse(String stored) {
        List<Profile> out = new ArrayList<>();
        try {
            JSONArray all = new JSONArray(stored);
            for (int i = 0; i < all.length(); i++) {
                if (all.optJSONObject(i) == null) continue;
                Profile p = fromJson(all.getJSONObject(i));
                if (!p.id.isEmpty() && !p.name.trim().isEmpty() && !p.goal.trim().isEmpty()) out.add(p);
            }
        } catch (JSONException ignored) { }
        if (out.isEmpty()) out.add(main());
        return out;
    }

    static String write(List<Profile> all) {
        JSONArray out = new JSONArray();
        try { for (Profile p : all) out.put(p.toJson()); } catch (JSONException ignored) { }
        return out.toString();
    }

    static List<String> lines(String text) {
        List<String> out = new ArrayList<>();
        for (String s : text.split("\\r?\\n")) if (!s.trim().isEmpty() && !out.contains(s.trim())) out.add(s.trim());
        return out;
    }

    // ------------------------------------------------------------ languages
    private static final String[] NAMES = {
        "english|англ", "bulgarian|бълг", "german|deutsch|немск", "french|français|френск", "italian|италиан", "spanish|испан",
        "russian|руск", "turkish|турск", "greek|гръцк", "romanian|румън", "serbian|сръбск", "macedonian|македон", "croatian|хърват",
        "dutch|нидерланд|холанд", "polish|полск", "portuguese|португал", "ukrainian|украин", "swedish|шведск", "norwegian|норвеж",
        "danish|датск", "czech|чешк", "hungarian|унгар", "arabic|арабск", "chinese|mandarin|китайск"};

    private static int family(String language) {
        String l = language.toLowerCase(Locale.ROOT);
        for (int i = 0; i < NAMES.length; i++) for (String n : NAMES[i].split("\\|")) if (l.contains(n)) return i;
        return -1;
    }

    boolean speaks(String language) {
        for (String own : languages.split("[,;\\n]")) {
            if (own.trim().isEmpty()) continue;
            int a = family(own), b = family(language);
            if (a >= 0 ? a == b : own.trim().equalsIgnoreCase(language.trim())) return true;
        }
        return false;
    }

    /** For the model: everything it may know about the person. */
    String forModel() {
        return "<candidate>\nLooking for: " + goal + "\nExperience: " + about + "\nSpeaks only: " + languages +
            (words.trim().isEmpty() ? "" : "\nTypical titles: " + String.join("; ", lines(words))) + "\n</candidate>";
    }
}
