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

    String id = MAIN, name = "", goal = "", about = "", languages = "", words = "", exclude = "", places = "", sites = "", cv = "", cvName = "";
    boolean standardSites = true, daily = false, judge = true;
    int days = 14;            // older advertisements are not shown

    private static final String WORDS_014 = "AI\nCopilot\nservice delivery\nIT service manager\nservice manager\nservice owner\nservice desk\nITSM\nincident manager\nproblem manager\n" +
        "IT operations\nhead IT\nIT manager\nIT project manager\ntechnical project manager\ndelivery manager\ndelivery lead\ndigital transformation\nautomation manager\nenablement\nadoption\nServiceNow\nизкуствен интелект";
    private static final String WORDS_015 = WORDS_014 + "\nservice transition\nservice design\nchange management\ntransformation manager\nplatform rollout\nplatform owner\nIT governance\noutsourcing manager";
    static final String MAIN_WORDS = WORDS_015 + "\ndigitalization\ndigitalisation";
    static final String MAIN_EXCLUDE = "engineer\ndeveloper\nпрограмист\nscientist\nresearcher\narchitect\nsales\naccount\nmarketing\nrecruiter\ndesigner\ncreative\neditor\ncontributor\nco founder\nintern\ninternship\nthesis\nstudent\ntrainee\njunior\n" +
        "PhD\npostdoc\nnurse\nclinical\nlab report\ntechnician\ncustomer service\nfund\nfield service\nfinancial services\nrestaurant";
    private static final String OLD_WORDS = "service delivery manager\nAI operations manager\nAI transformation manager\nIT service manager\nmajor incident manager";

    static Profile main() {
        Profile p = new Profile();
        p.name = "ИИ + ITSM";
        p.goal = "Старша роля, която съчетава ИИ (LLM инструменти, автоматизация, внедряване на ИИ, AI operations) с управление на ИТ услуги, " +
            "service delivery, операции или трансформация.\nМясто: София или дистанционно от България, над 4000 евро нето на месец; " +
            "или Швейцария, Люксембург или Осло с преместване, над 6500 евро нето на месец.\nУправление на ИТ услуги без ИИ също е добре. ИИ е предимство, не условие.\n" +
            "Не искам: програмиране, data science, продажби, младши роли.";
        p.about = "Над 20 години управление на ИТ услуги в големи компании (HP, DXC, IBM). ITIL, PRINCE2, ServiceNow, Jira. Инциденти, проблеми, " +
            "промени, SLA, доставчици, ескалации, отчети. Води около 45 проекта с ИИ, като насочва ИИ, без сам да програмира.";
        p.languages = "български, английски, чешки";
        p.words = MAIN_WORDS;
        p.exclude = MAIN_EXCLUDE;
        p.days = 45;
        p.places = "Sofia, Bulgaria\nSwitzerland\nLuxembourg\nOslo, Norway\nдистанционно";
        return p;
    }

    /** The first profile keeps the storage names of earlier versions, so its results survive. */
    String key(String base) { return id.equals(MAIN) ? base : base + "_" + id; }

    JSONObject toJson() throws JSONException {
        return new JSONObject().put("id", id).put("name", name).put("goal", goal).put("about", about).put("languages", languages)
            .put("words", words).put("exclude", exclude).put("days", days).put("daily", daily).put("judge", judge).put("places", places).put("sites", sites).put("cv", cv).put("cvName", cvName).put("standardSites", standardSites);
    }

    static Profile fromJson(JSONObject o) {
        Profile p = new Profile();
        p.id = o.optString("id", MAIN).replaceAll("[^A-Za-z0-9]", "");
        p.name = o.optString("name"); p.goal = o.optString("goal"); p.about = o.optString("about");
        p.languages = o.optString("languages"); p.words = o.optString("words"); p.places = o.optString("places");
        p.cv = o.optString("cv"); p.cvName = o.optString("cvName");
        p.exclude = o.optString("exclude"); p.days = Math.max(1, o.optInt("days", 14));
        p.daily = o.optBoolean("daily", false); p.judge = o.optBoolean("judge", true);
        // The first profile of an earlier version, never edited: give it the words and exclusions it was missing.
        if (!o.has("exclude") && p.id.equals(MAIN)) {
            p.exclude = MAIN_EXCLUDE;
            if (p.words.trim().equals(OLD_WORDS)) p.words = MAIN_WORDS;
            if (p.places.trim().equals("Sofia, Bulgaria\nSwitzerland")) p.places = main().places;
        }
        // The first profile with the words of 0.14, with or without the two that were advised by hand: the new words and a longer look back.
        List<String> had = new ArrayList<>(lines(p.words));
        had.removeAll(java.util.Arrays.asList("service transition", "service design"));
        if (p.id.equals(MAIN) && (had.equals(lines(WORDS_014)) || lines(p.words).equals(lines(WORDS_015)))) {
            p.words = MAIN_WORDS;
            if (p.days == 14) p.days = 45;
        }
        // The first profile still on the places of 0.12: add Oslo. Edited texts stay as they are.
        if (p.id.equals(MAIN) && p.places.trim().equals("Sofia, Bulgaria\nSwitzerland\nLuxembourg\nдистанционно")) {
            p.places = main().places;
            p.goal = p.goal.replace("или Швейцария с преместване,", "или Швейцария, Люксембург или Осло с преместване,");
        }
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

    /** AI in the work is a bonus only for someone who looks for it. */
    boolean wantsAi() { return (" " + goal + " ").matches("(?is).*[^\\p{L}](ИИ|AI|LLM|изкуствен интелект)[^\\p{L}].*"); }

    static List<String> lines(String text) {
        List<String> out = new ArrayList<>();
        for (String s : text.split("\\r?\\n")) if (!s.trim().isEmpty() && !out.contains(s.trim())) out.add(s.trim());
        return out;
    }

    // ------------------------------------------------------------ search addresses
    private static final String[] COUNTRIES = {
        "bulgaria|българия|sofia|софия|plovdiv|пловдив|varna|варна", "switzerland|schweiz|швейцария|zurich|zürich|цюрих|geneva|женева|basel|базел",
        "germany|deutschland|германия|berlin|берлин|munich|мюнхен", "austria|австрия|vienna|виена", "netherlands|нидерландия|холандия|amsterdam|амстердам",
        "ireland|ирландия|dublin", "united-kingdom|великобритания|англия|london|лондон", "spain|испания", "greece|гърция", "romania|румъния",
        "luxembourg|люксембург", "czech-republic|czechia|чехия|prague|прага",
        "norway|норвегия|oslo|осло", "france|франция", "italy|италия", "belgium|белгия", "poland|полша", "portugal|португалия"};

    List<String> countries() {
        List<String> out = new ArrayList<>();
        for (String place : lines(places)) for (String c : COUNTRIES) for (String n : c.split("\\|"))
            if (place.toLowerCase(Locale.ROOT).replace(' ', '-').contains(n) && !out.contains(c.split("\\|")[0])) out.add(c.split("\\|")[0]);
        return out;
    }

    static String slug(String words) { return words.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", ""); }

    /** Fills {word} and {country} of a search address; words that are not in Latin letters have no such page. */
    List<String> searches(String template, String onlyCountry) {
        List<String> out = new ArrayList<>();
        for (String word : lines(words)) {
            if (word.matches(".*[^\\x00-\\x7F].*") || slug(word).isEmpty()) continue;
            for (String country : countries()) {
                if (!onlyCountry.isEmpty() && !onlyCountry.equals(country)) continue;
                String url = template.replace("{word}", slug(word)).replace("{country}", country);
                if (!out.contains(url)) out.add(url);
            }
        }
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
