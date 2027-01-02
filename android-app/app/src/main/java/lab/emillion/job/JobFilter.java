package lab.emillion.job;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Decides from the person's own words which advertisements to keep, and says why the others were dropped. No Android classes. */
final class JobFilter {
    static final String WORDS = "words", EXCLUDED = "excluded", PLACE = "place", OLD = "old", LANGUAGE = "language";

    private final List<String[]> wanted = new ArrayList<>(), excluded = new ArrayList<>();
    private final List<String> wantedText = new ArrayList<>(), excludedText = new ArrayList<>();
    final List<String> countries;
    final boolean remote;
    final Set<String> languages;
    private final long oldest;

    JobFilter(Profile p, long now) {
        fill(p.words, wanted, wantedText);
        fill(p.exclude, excluded, excludedText);
        countries = Places.codes(p.places);
        remote = Places.REMOTE.matcher(p.places).find();
        languages = Language.codes(p.languages);
        oldest = now - Math.max(1, p.days) * 24L * 3600 * 1000;
    }

    private static void fill(String text, List<String[]> words, List<String> shown) {
        for (String line : Profile.lines(text)) for (String part : line.split(",")) {
            String[] t = tokens(part);
            if (t.length > 0) { words.add(t); shown.add(part.trim()); }
        }
    }

    static String[] tokens(String s) {
        List<String> out = new ArrayList<>();
        for (String w : s.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}+#]+")) if (!w.isEmpty()) out.add(w);
        return out.toArray(new String[0]);
    }

    private static final java.util.regex.Pattern ENDING = java.util.regex.Pattern.compile("s|r|rs|er|ers|ment|al|y|me|mes|e|ed|ing|ion|ions|ation|ations|ization|isation|ize|и|та|то|ът|ят|а|я|ски|ска");

    /** "services" is "service", "management" is "manager"; "ServiceNow" and "server" are not "service". */
    static boolean same(String a, String b) {
        if (a.equals(b)) return true;
        int common = 0, shorter = Math.min(a.length(), b.length());
        while (common < shorter && a.charAt(common) == b.charAt(common)) common++;
        if (common < 4) return false;
        String x = a.substring(common), y = b.substring(common);
        if (common == 4) return x.isEmpty() && y.equals("s") || y.isEmpty() && x.equals("s");
        return (x.isEmpty() || ENDING.matcher(x).matches()) && (y.isEmpty() || ENDING.matcher(y).matches());
    }

    /** An exclusion also covers "engineering" for "engineer", but "designer" must not hide "Service Design", nor "intern" an "Internal IT Manager". */
    static boolean sameExcluded(String title, String phrase) {
        if (title.equals(phrase) || phrase.equals(title + "s")) return true;
        return same(title, phrase) && !phrase.startsWith(title) && !title.equals(phrase + "al");
    }

    /** Every word of the phrase stands in the title, close together and in any order. */
    private static boolean holds(String[] title, String[] phrase, boolean exclusion) {
        int window = phrase.length + (phrase.length > 1 ? 1 : 0);
        for (int from = 0; from < title.length; from++) {
            boolean all = true;
            for (String p : phrase) {
                boolean found = false;
                for (int i = from; i < Math.min(title.length, from + window) && !found; i++) found = exclusion ? sameExcluded(title[i], p) : same(title[i], p);
                if (!found) { all = false; break; }
            }
            if (all) return true;
        }
        return false;
    }

    static final class Answer {
        final String reason, detail; final int rank;
        Answer(String reason, String detail, int rank) { this.reason = reason; this.detail = detail; this.rank = rank; }
        boolean keep() { return reason.isEmpty(); }
    }

    /** The title names something the person never wants. */
    boolean excludes(String title) {
        String[] t = tokens(title);
        for (String[] words : excluded) if (holds(t, words, true)) return true;
        return false;
    }

    /** All search words that stand in the title, as the person wrote them: the answer to "why do I see this". */
    List<String> hits(String title) {
        String[] t = tokens(title);
        List<String> out = new ArrayList<>();
        for (int i = 0; i < wanted.size(); i++) if (holds(t, wanted.get(i), false) && !out.contains(wantedText.get(i))) out.add(wantedText.get(i));
        return out;
    }

    /** The place alone. Here the source is not at hand, so an unknown place stays; "remote" goes when remote work is not wanted. */
    boolean placeFits(String place) {
        return Places.fits(place, countries, remote, true) && (remote || !Places.tag(place).equals("remote"));
    }

    /** What is already on the phone, looked at again after a change of the words: title and place only, so the page opens at once. */
    boolean stillFits(String title, String place) {
        if (!title(title).keep() || !placeFits(place)) return false;
        String written = Language.detect(title, "");
        return languages.isEmpty() || written.isEmpty() || languages.contains(written);
    }

    /** Title only: cheap enough to run on thousands before any page is opened. */
    Answer title(String title) {
        String[] t = tokens(title);
        int rank = 0; String hit = "";
        for (int i = 0; i < wanted.size(); i++) if (holds(t, wanted.get(i), false)) {
            int r = 100 - Math.min(80, i * 3);      // the person writes the most important words first
            if (r > rank) hit = wantedText.get(i);
            rank = Math.max(rank, r) + 2;
        }
        if (rank == 0 && !wanted.isEmpty()) return new Answer(WORDS, "", 0);
        for (int i = 0; i < excluded.size(); i++) if (holds(t, excluded.get(i), true)) return new Answer(EXCLUDED, excludedText.get(i), rank);
        return new Answer("", hit, rank);
    }

    Answer check(String title, String place, long date, String text, String language, boolean trustPlace) {
        Answer a = title(title);
        if (!a.keep()) return a;
        if (!Places.fits(place, countries, remote, trustPlace)) return new Answer(PLACE, place, a.rank);
        if (date > 0 && date < oldest) return new Answer(OLD, "", a.rank);
        String written = Language.detect(title, text);
        if (!languages.isEmpty() && (written.isEmpty() || languages.contains(written))) {
            String other = Language.foreign(title, text, languages);
            if (!other.isEmpty()) written = other;
        }
        if (written.isEmpty() && text.length() < 300 && !language.isEmpty()) {
            Set<String> named = Language.codes(language);
            written = named.isEmpty() ? language.toLowerCase(Locale.ROOT) : named.iterator().next();
        }
        if (!languages.isEmpty()) {
            if (!written.isEmpty() && !languages.contains(written)) return new Answer(LANGUAGE, T.t("Обявата е на ") + Language.name(written), a.rank);
            Language.Demand d = Language.demanded(title, text, languages);
            if (d != null) return new Answer(LANGUAGE, T.t("Иска ") + Language.name(d.code) + T.t(": „") + d.quote + T.t("“"), a.rank);
        }
        return a;
    }
}
