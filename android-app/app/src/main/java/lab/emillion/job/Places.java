package lab.emillion.job;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Countries as the sources name them. No Android classes. */
final class Places {
    private Places() { }

    // code | English name | what a place text of this country contains
    private static final String[] TABLE = {
        "bg|Bulgaria|bulgaria|българия|sofia|софия|plovdiv|пловдив|varna|варна|burgas|бургас",
        "ch|Switzerland|switzerland|schweiz|suisse|svizzera|швейцария|z[uü]e?rich|цюрих|gen[eè]v[ae]?|genf|женева|basel|базел|\\bbern\\b|берн|lausanne|lugano|\\bzug\\b|winterthur|luzern|lucerne|st\\.? ?gallen|\\bbaar\\b|\\bvisp\\b|\\bvaud\\b|\\bticino\\b",
        "lu|Luxembourg|luxemb|люксембург|\\besch-sur|munsbach|kirchberg|leudelange|bertrange",
        "de|Germany|germany|deutschland|германия|berlin|берлин|munich|m[uü]nchen|мюнхен|hamburg|frankfurt|cologne|k[oö]ln|stuttgart|d[uü]sseldorf",
        "at|Austria|austria|[oö]sterreich|австрия|vienna|\\bwien\\b|виена|graz|\\blinz\\b|salzburg",
        "cz|Czechia|czech|česk|чехия|prague|praha|прага|\\bbrno\\b|бърно|ostrava",
        "nl|Netherlands|netherlands|nederland|нидерландия|холандия|amsterdam|амстердам|rotterdam|the hague|utrecht|eindhoven",
        "ie|Ireland|\\bireland|ирландия|dublin|дъблин|\\bcork\\b",
        "gb|United Kingdom|united kingdom|\\buk\\b|великобритания|англия|england|scotland|london|лондон|manchester",
        "fr|France|\\bfrance|франция|paris|париж|\\blyon\\b",
        "be|Belgium|belgi|белгия|brussels|bruxelles|брюксел|antwerp",
        "es|Spain|\\bspain|espa[nñ]a|испания|madrid|мадрид|barcelona|барселона",
        "it|Italy|\\bitaly|italia|италия|milan|милано|\\brome\\b|\\broma\\b",
        "gr|Greece|greece|гърция|athens|атина|thessaloniki|солун",
        "ro|Romania|romania|румъния|bucharest|букурещ|\\bcluj",
        "pl|Poland|\\bpoland|polska|полша|warsaw|варшава|krak[oó]w",
        "pt|Portugal|portugal|португалия|lisbon|лисабон|\\bporto\\b",
        "no|Norway|norway|norge|норвегия|\\boslo\\b|осло|bergen",
        "se|Sweden|sweden|sverige|швеция|stockholm|стокхолм",
        "dk|Denmark|denmark|danmark|дания|copenhagen|копенхаген",
        "hu|Hungary|hungary|унгария|budapest|будапеща",
        "xx|Elsewhere|korea|brazil|brasil|\\bindia\\b|\\bpune\\b|bangalore|bengaluru|hyderabad|\\busa\\b|united states|\\bu\\.?s\\.? only|new york|california|texas|canada|toronto|japan|tokyo|china|shanghai|singapore|" +
            "australia|sydney|mexico|argentina|colombia|philippines|manila|south africa|israel|tel aviv|dubai|\\buae\\b|turkey|istanbul|ukraine|serbia|liverpool|latam|\\bapac\\b|north america",
    };
    static final Pattern REMOTE = Pattern.compile("(?iu)remote|дистанц|от вкъщи|home ?office|anywhere|worldwide|work from home");
    private static final Pattern WIDE = Pattern.compile("(?iu)anywhere|worldwide|global|europe|европа|\\bemea\\b|\\beu\\b|\\beea\\b|\\bcet\\b");

    /** Country codes of the places a profile names. */
    static List<String> codes(String places) {
        List<String> out = new ArrayList<>();
        for (String row : TABLE) if (!row.startsWith("xx") && matches(row, places)) out.add(row.substring(0, 2));
        return out;
    }

    static String name(String code) {
        for (String row : TABLE) if (row.startsWith(code + "|")) return row.split("\\|")[1];
        return code.toUpperCase(Locale.ROOT);
    }

    private static final Pattern CODE = Pattern.compile("(?<![\\p{L}])(CH|LU|BG|AT|DE)(?![\\p{L}])");

    private static final java.util.Map<String, Pattern> ROWS = new java.util.concurrent.ConcurrentHashMap<>();

    private static boolean matches(String row, String place) {
        java.util.regex.Matcher code = CODE.matcher(place);   // "Wollerau, SZ, CH, 8832"
        while (code.find()) if (row.startsWith(code.group(1).toLowerCase(Locale.ROOT))) return true;
        return ROWS.computeIfAbsent(row, r -> Pattern.compile("(?iu)" + r.substring(r.indexOf('|', 3) + 1))).matcher(place).find();
    }

    /** True unless the place clearly lies elsewhere. An empty place is not evidence of anything; trusted: the source itself searched by country. */
    static boolean fits(String place, List<String> wanted, boolean remoteWanted, boolean trusted) {
        if (place.trim().isEmpty() || wanted.isEmpty()) return true;
        boolean known = false;
        for (String row : TABLE) if (matches(row, place)) {
            if (wanted.contains(row.substring(0, 2))) return true;
            known = true;
        }
        if (WIDE.matcher(place).find()) return remoteWanted || !known;
        if (known) return false;
        if (trusted) return true;
        // "Remote" alone may mean anywhere; a named place that no row knows (USA, India) does not fit.
        return REMOTE.matcher(place).find() && place.replaceAll("(?iu)[^\\p{L}]+|remote|fully|only|hybrid|work from home", "").isEmpty();
    }

    /** "ch", "remote" or "" for the filter buttons of the results page. */
    static String tag(String place) {
        for (String row : TABLE) if (!row.startsWith("xx") && matches(row, place)) return row.substring(0, 2);
        return REMOTE.matcher(place).find() || WIDE.matcher(place).find() ? "remote" : "";
    }
}
