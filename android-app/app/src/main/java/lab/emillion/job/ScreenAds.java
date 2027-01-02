package lab.emillion.job;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Turns the words on a picture of a job list into title, company and place. Every card ends with a line such as
 * "21 hours ago · Be an early applicant"; above it, in the same column, stand the place, the company and the title. No Android classes.
 */
final class ScreenAds {
    static final class Line {
        final String text; final int left, top, bottom;
        Line(String text, int left, int top, int bottom) { this.text = text.trim(); this.left = left; this.top = top; this.bottom = bottom; }
    }

    static final class Ad {
        String title, company, place;
        @Override public String toString() { return title + " | " + company + " | " + place; }
    }

    private static final Pattern END = Pattern.compile("(?i)(^|\\s)\\d+\\s*(minutes?|hours?|days?|weeks?|months?|min|h|d|w|mo)\\s+ago\\b|^(viewed|promoted|applied|saved|reposted)\\b|be an early applicant|actively (reviewing|recruiting)|\\bпреди \\d+ |^(видяна|разгледана|спонсорирана|промотирана)");
    private static final Pattern NOISE = Pattern.compile("(?i)company alumni|connections? works?|works? here|\\bresults\\b|easy apply|\\d+k? ?(chf|eur|€|\\$)|(chf|eur|€|\\$) ?\\d|/yr|/hr|medical benefit|^[×xX✕]$|school alumni");

    private final Map<String, Ad> found = new LinkedHashMap<>();

    int size() { return found.size(); }
    List<Ad> all() { return new ArrayList<>(found.values()); }

    /** One screen of the list. The same card seen on two screens counts once. */
    void add(List<Line> lines, int width) {
        List<Line> all = new ArrayList<>(lines);
        all.removeIf(l -> l.text.isEmpty());
        all.sort((a, b) -> Integer.compare(a.top, b.top));
        List<Integer> ends = new ArrayList<>(), lefts = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) if (END.matcher(all.get(i).text).find()) { ends.add(i); lefts.add(all.get(i).left); }
        if (ends.isEmpty()) return;
        Integer[] sorted = lefts.toArray(new Integer[0]);
        Arrays.sort(sorted);
        int column = sorted[sorted.length / 2], slack = Math.max(8, width / 30), from = 0;
        for (int end : ends) {
            List<Line> card = new ArrayList<>();
            for (int i = end - 1; i >= from; i--) {
                Line l = all.get(i);
                if (Math.abs(l.left - column) > slack || NOISE.matcher(l.text).find()) continue;
                // Lines of one card stand close together; a bigger gap is the border of the card above or an advertisement of the site.
                if (!card.isEmpty()) {
                    Line below = card.get(card.size() - 1);
                    if (below.top - l.bottom > 1.1 * Math.max(below.bottom - below.top, l.bottom - l.top)) break;
                }
                card.add(l);
            }
            from = end + 1;
            if (card.size() < 3 || card.size() > 8) continue;
            Line first = card.get(card.size() - 1);
            // At the upper edge the beginning of the title may be out of sight. The next screen shows it whole.
            if (first.top < 1.5 * (first.bottom - first.top)) continue;
            Ad ad = new Ad();
            ad.place = clean(card.get(0).text);
            ad.company = clean(card.get(1).text);
            StringBuilder title = new StringBuilder();
            for (int i = card.size() - 1; i >= 2; i--) title.append(title.length() > 0 ? " " : "").append(card.get(i).text);
            ad.title = clean(title.toString());
            if (ad.title.length() < 4 || ad.company.length() < 2) continue;
            String key = key(ad.title) + "|" + key(ad.company);
            for (Map.Entry<String, Ad> known : found.entrySet()) if (near(known.getKey(), key)) { key = known.getKey(); break; }
            Ad had = found.get(key);
            if (had == null || ad.title.length() > had.title.length()) found.put(key, ad);
        }
    }

    /** The sign of a verified employer after the title is read as a stray letter. */
    private static String clean(String s) {
        return s.replaceAll("\\s+", " ").replaceAll("\\s+[©®@QOo0&Gg9°•¢><vV✓☑]{1,2}$", "").replaceAll("^[\\s•·|,.-]+|[\\s•·|,-]+$", "").replaceAll("\\bAl\\b", "AI").trim();
    }

    private static String key(String s) { return s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", ""); }

    /** The same card read twice may differ in a letter or two. */
    static boolean near(String a, String b) {
        if (a.equals(b)) return true;
        int most = Math.max(a.length(), b.length()) / 12;
        if (Math.abs(a.length() - b.length()) > most || most == 0) return false;
        int[] row = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) row[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            int corner = row[0], best = row[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int up = row[j];
                row[j] = Math.min(Math.min(row[j] + 1, row[j - 1] + 1), corner + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
                corner = up;
                best = Math.min(best, row[j]);
            }
            if (best > most) return false;
        }
        return row[b.length()] <= most;
    }
}
