package lab.emillion.job;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Which language an advertisement is written in, and which languages it demands in its text.
 * An advertisement written in German asks for German even when it never says so. No Android classes.
 */
final class Language {
    private Language() { }

    // code | Bulgarian name | how advertisements and profiles call it (regular expressions) | frequent little words
    private static final String[][] ALL = {
        {"en", "английски", "english|englisch|anglais|inglese|англ\\p{L}*", "the and you our with for are will your this that have from we to of is as in be"},
        {"bg", "български", "bulgarian|бълг\\p{L}*", ""},
        {"de", "немски", "german|deutsch|deutschkenntnisse|allemand|tedesco|немск\\p{L}*", "und der die das mit für von sie wir ein eine bei zur den ist im dich du deine unser unsere auf als oder dem des zu werden"},
        {"fr", "френски", "french|fran[cç]ais|franz[oö]sisch|francese|френск\\p{L}*", "le la les des une vous nous pour avec dans est sur aux par que du et votre notre au en qui"},
        {"it", "италиански", "italian|italiano|italienisch|italien|италиан\\p{L}*", "il di che per con del una sono nel gli alla come più dei della delle e in si un le"},
        {"es", "испански", "spanish|español|испан\\p{L}*", "el los las una para con del por que en y se de su un al como nuestro"},
        {"nl", "нидерландски", "dutch|nederlands|холандск\\p{L}*|нидерланд\\p{L}*", "het een van en je de met voor zijn ons wij bij aan op te dat onze jij"},
        {"pl", "полски", "polish|polski|полск\\p{L}*", "i w z na do się oraz dla jest nie że od przez lub jak"},
        {"cs", "чешки", "czech|čeština|česky|češtin\\p{L}*|чешк\\p{L}*", "a v na se je do pro že z o nebo jako jsme od si ve být"},
        {"sk", "словашки", "slovak|словашк\\p{L}*", "a v na sa je do pre že z alebo ako sme od si vo byť"},
        {"pt", "португалски", "portuguese|português|португал\\p{L}*", "o os uma para com do da em que não e na no se por dos as"},
        {"sv", "шведски", "swedish|svenska|шведск\\p{L}*", "och att som för med är vi du på av en ett till har inte din"},
        {"no", "норвежки", "norwegian|norsk|норвеж\\p{L}*", "og som til med for har vi du av ikke er en et på våre deg vår"},
        {"da", "датски", "danish|dansk|датск\\p{L}*", "og som til med for har vi du af ikke er en et på vores dig der"},
        {"hu", "унгарски", "hungarian|magyar|унгар\\p{L}*", "és az a hogy egy nem is vagy meg ez mint van"},
        {"ro", "румънски", "romanian|română|румън\\p{L}*", "și de la în cu pentru un o din pe care este sau"},
        {"lb", "люксембургски", "luxembourgish|l[eë]tzebuergesch|luxembourgeois|люксембургск\\p{L}*", ""},
        {"ru", "руски", "russian|руск\\p{L}*", ""},
        {"uk", "украински", "ukrainian|украин\\p{L}*", ""},
        {"tr", "турски", "turkish|турск\\p{L}*", ""},
        {"el", "гръцки", "greek|гръцк\\p{L}*", ""},
        {"sr", "сръбски", "serbian|сръбск\\p{L}*", ""},
        {"hr", "хърватски", "croatian|хърват\\p{L}*", ""},
        {"mk", "македонски", "macedonian|македон\\p{L}*", ""},
        {"ar", "арабски", "arabic|арабск\\p{L}*", ""},
        {"zh", "китайски", "chinese|mandarin|китайск\\p{L}*", ""},
        {"ja", "японски", "japanese|японск\\p{L}*", ""},
        {"he", "иврит", "hebrew|иврит", ""},
    };
    private static final Map<String, Pattern> NAMES = new HashMap<>();
    static { for (String[] l : ALL) NAMES.put(l[0], Pattern.compile("(?iu)(?<!\\p{L})(" + l[2] + ")(?!\\p{L})")); }

    /** The name of a language in the language of the app; the first alias is the English one. */
    static String name(String code) {
        for (String[] l : ALL) if (l[0].equals(code)) {
            if (!T.english()) return l[1];
            String en = l[2].split("\\|")[0];
            return Character.toUpperCase(en.charAt(0)) + en.substring(1);
        }
        return code;
    }

    /** Codes of the languages written in a profile, such as "български, английски C1". */
    static Set<String> codes(String text) {
        Set<String> out = new java.util.LinkedHashSet<>();
        for (String[] l : ALL) if (NAMES.get(l[0]).matcher(text).find()) out.add(l[0]);
        return out;
    }

    private static final Pattern GERMAN_TITLE = Pattern.compile("(?iu)(?<!\\p{L})(leiter|leiterin|leitung|mitarbeiter\\p{L}*|projektleiter\\p{L}*|teamleiter\\p{L}*|fach\\p{L}+|sachbearbeiter\\p{L}*|" +
        "verkäufer\\p{L}*|berater|beraterin|entwickler\\p{L}*|kaufm\\p{L}+|stellvertret\\p{L}*|für|und|\\p{L}+(spezialist|verantwortliche?r?|techniker|ingenieur)(in|:in|\\*in)?|praktikum|werkstudent\\p{L}*)(?!\\p{L})");
    private static final Pattern FRENCH_TITLE = Pattern.compile("(?iu)(?<!\\p{L})(responsable|charg[ée]e?|chef|cheffe|ing[ée]nieur\\p{L}*|gestionnaire|sp[ée]cialiste|technicien\\p{L}*|conseill\\p{L}+|stagiaire|directeur|directrice|et|des|pour)(?!\\p{L})|\\(h/f\\)");

    // Words no English title holds. Norwegian and Danish are not told apart here: one is as foreign as the other.
    private static final Pattern NORWEGIAN_TITLE = Pattern.compile("(?iu)(?<!\\p{L})(og|hos|innen|vil du|blir? med|bli en del|vi søker|søker|ønsker|våre?|vårt|ikke|fremtid\\p{L}*|framtid\\p{L}*|rådgiver\\p{L}*|prosjekt\\p{L}*|" +
        "utvikle[rn]?|utvikling\\p{L}*|systemutvikl\\p{L}*|avdelingsleder\\p{L}*|fagansvarlig|ansvarlig|medarbeider\\p{L}*|virksomhet\\p{L}*|løsninger|sykepleier\\p{L}*|lærer|selger|vikariat|regnskap\\p{L}*|arbeidsmåter|erfaring)(?!\\p{L})");
    private static final Pattern SWEDISH_TITLE = Pattern.compile("(?iu)(?<!\\p{L})(och|för|till|vi söker|söker|är|utvecklare|projektledare|ansvarig|medarbetare|verksamhet\\p{L}*)(?!\\p{L})");

    /** "" when unsure: silence is not evidence of a wrong language. */
    static String detect(String title, String text) {
        String all = (title + "\n" + text).toLowerCase(Locale.ROOT);
        int letters = 0, cyrillic = 0;
        for (int i = 0; i < all.length(); i++) {
            char c = all.charAt(i);
            if (!Character.isLetter(c)) continue;
            letters++;
            if (c >= 'а' && c <= 'я' || c == 'ы' || c == 'э' || c == 'і' || c == 'ї') cyrillic++;
        }
        if (letters == 0) return "";
        if (cyrillic * 100 > letters * 35) return all.matches("(?s).*[іїє].*") ? "uk" : all.matches("(?s).*[ыэ].*") ? "ru" : "bg";
        String[] words = all.split("[^\\p{L}]+");
        if (words.length >= 25) {
            Map<String, Integer> counts = new HashMap<>();
            for (String w : words) counts.merge(w, 1, Integer::sum);
            String best = ""; int first = 0, second = 0;
            for (String[] l : ALL) {
                if (l[3].isEmpty()) continue;
                int n = 0;
                for (String m : l[3].split(" ")) n += counts.getOrDefault(m, 0);
                if (n > first) { if (!sisters(best, l[0])) second = first; first = n; best = l[0]; }
                else if (n > second && !sisters(best, l[0])) second = n;
            }
            if (first >= 4 && first * 100 >= words.length * 6 && first * 4 >= second * 5) return best;
            return "";
        }
        if (GERMAN_TITLE.matcher(title).find()) return "de";
        if (FRENCH_TITLE.matcher(title).find()) return "fr";
        if (NORWEGIAN_TITLE.matcher(title).find()) return "no";
        if (SWEDISH_TITLE.matcher(title).find()) return "sv";
        return "";
    }

    /**
     * The language outside the profile an advertisement is written in, or "". Employers wrap a German advertisement
     * in an English cookie notice and an English "about us", so the text is also looked at piece by piece:
     * foreign when it opens in that language and a good part of it goes on in it.
     */
    static String foreign(String title, String text, Set<String> own) {
        String whole = detect(title, text);
        if (!whole.isEmpty() && !own.contains(whole)) return whole;
        int cut = text.indexOf("\n---\n");            // before it stands what the screen shows first: menus and banners
        String[] words = (cut < 0 ? text : text.substring(cut + 5)).trim().split("\\s+");
        int pieces = words.length / PIECE;
        Map<String, Integer> all = new HashMap<>(), opening = new HashMap<>();
        for (int i = 0; i < pieces; i++) {
            String l = detect("", String.join(" ", java.util.Arrays.copyOfRange(words, i * PIECE, (i + 1) * PIECE)));
            if (l.isEmpty() || own.contains(l)) continue;
            all.merge(l, 1, Integer::sum);
            if (i < 5) opening.merge(l, 1, Integer::sum);
        }
        for (Map.Entry<String, Integer> e : all.entrySet())
            if (e.getValue() >= 3 && e.getValue() * 100 >= pieces * 25 && opening.getOrDefault(e.getKey(), 0) >= 2) return e.getKey();
        return "";
    }
    private static final int PIECE = 40;

    private static final Pattern HARD = Pattern.compile("(?iu)fluen|native|mother tongue|muttersprach|proficien|mandatory|requir|\\bmust\\b|essential|\\b[ABC][12]\\b|speak|spoken|written|verbal|" +
        "language|level|command|skills|bilingual|knowledge|kenntnisse|gutes? deutsch|flie(ss|ß)end|sicher in wort|courant|ma[iî]trise|задължител|отлич|свобод|владеене|ниво|писмен|говорим|език");
    private static final Pattern SOFT = Pattern.compile("(?iu)\\bplus\\b|advantage|\\basset\\b|nice[- ]to[- ]have|benefi|prefer|ideal|desir|bonus|optional|welcome|good to have|not (required|necessary|needed|mandatory)|" +
        "no [\\p{L} ]{0,20}(required|needed|necessary)|von vorteil|un atout|предимств|плюс|желател|не е (нужен|задължител)");
    private static final String THING = "(?!\\s*(market|compan|customer|client|law|tax|gaap|office|team|group|entit|subsidiar|headquarter|bank|econom|works? council|govern|citizen|passport|national|cuisine|speaking (countr|market|region)|[- ]based))";

    static final class Demand { final String code, quote; Demand(String code, String quote) { this.code = code; this.quote = quote; } }

    /** The first language outside the profile that the text really demands, with the sentence that says so. */
    static Demand demanded(String title, String text, Set<String> own) {
        for (String[] l : ALL) {
            if (own.contains(l[0]) || l[0].equals("en")) continue;
            Matcher t = NAMES.get(l[0]).matcher(title);
            if (t.find() && !title.substring(t.end()).matches("(?iu)\\s*(market|region|entit|compan).*") && !SOFT.matcher(title).find()) return new Demand(l[0], title);
        }
        Set<String> soft = new HashSet<>();
        for (String s : text.split("(?<=[.!?;])\\s+|[\\n\\r•·●▪]+")) {
            if (s.length() < 5) continue;
            boolean hard = HARD.matcher(s).find(), weak = SOFT.matcher(s).find();
            if (!hard && !weak) continue;
            for (String[] l : ALL) {
                if (own.contains(l[0]) || l[0].equals("en")) continue;
                if (!Pattern.compile(NAMES.get(l[0]).pattern() + THING).matcher(s).find()) continue;
                if (weak) { soft.add(l[0]); continue; }
                boolean choice = false;
                for (String mine : own) {
                    String a = word(mine), b = word(l[0]);
                    if (Pattern.compile("(?iu)(" + a + ")\\s*(or|/|oder|ou|или)\\s*(" + b + ")|(" + b + ")\\s*(or|/|oder|ou|или)\\s*(" + a + ")").matcher(s).find()) choice = true;
                }
                if (!choice && !soft.contains(l[0])) return new Demand(l[0], s.trim().length() > 180 ? s.trim().substring(0, 180) + "…" : s.trim());
            }
        }
        return null;
    }

    /** Too alike to tell apart by little words, and one is as foreign as the other. */
    private static boolean sisters(String a, String b) { return ("cs sk".contains(a) && "cs sk".contains(b) || "no da sv".contains(a) && "no da sv".contains(b)) && !a.isEmpty(); }

    private static String word(String code) { for (String[] l : ALL) if (l[0].equals(code)) return l[2]; return code; }
}
