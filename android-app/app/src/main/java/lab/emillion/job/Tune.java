package lab.emillion.job;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Changes the filters of a profile from a button under an advertisement, so nobody has to know how the text fields work. No Android classes. */
final class Tune {
    private Tune() { }

    /** For every place of the profile ("ch", "remote"): how many of these advertisements would go without it. */
    static java.util.Map<String, Integer> placeLoss(Profile p, List<String> shownPlaces) {
        java.util.Map<String, Integer> out = new java.util.LinkedHashMap<>();
        List<String> all = new ArrayList<>(Places.codes(p.places));
        all.add("remote");
        for (String code : all) {
            Profile without = new Profile();
            without.places = p.places;
            if (!apply(without, "place", code)) continue;
            JobFilter f = new JobFilter(without, 0);
            int n = 0;
            for (String place : shownPlaces) if (!f.placeFits(place)) n++;
            out.put(code, n);
        }
        return out;
    }

    /** kind: "word" stops searching for it, "title" never shows titles with it, "place" drops a country code or "remote". False when nothing would be left to search for. */
    static boolean apply(Profile p, String kind, String value) {
        String v = value.trim();
        if (v.isEmpty()) return false;
        switch (kind) {
            case "word": {
                StringBuilder left = new StringBuilder();
                boolean found = false;
                for (String line : Profile.lines(p.words)) {
                    List<String> parts = new ArrayList<>();
                    for (String part : line.split(",")) {
                        if (part.trim().equalsIgnoreCase(v)) found = true;
                        else if (!part.trim().isEmpty()) parts.add(part.trim());
                    }
                    if (!parts.isEmpty()) left.append(String.join(", ", parts)).append('\n');
                }
                if (!found || left.length() == 0) return false;
                p.words = left.toString().trim();
                return true;
            }
            case "title": {
                for (String line : Profile.lines(p.exclude)) for (String part : line.split(",")) if (part.trim().equalsIgnoreCase(v)) return false;
                p.exclude = (p.exclude.trim() + "\n" + v.toLowerCase(Locale.ROOT)).trim();
                return true;
            }
            case "place": {
                StringBuilder left = new StringBuilder();
                boolean found = false;
                for (String line : Profile.lines(p.places)) {
                    List<String> codes = Places.codes(line);
                    if (v.equals("remote") ? codes.isEmpty() && Places.REMOTE.matcher(line).find() : codes.size() == 1 && codes.contains(v)) found = true;
                    else left.append(line).append('\n');
                }
                if (!found || left.length() == 0) return false;     // no places at all would mean: everywhere
                p.places = left.toString().trim();
                return true;
            }
            default: return false;
        }
    }
}
