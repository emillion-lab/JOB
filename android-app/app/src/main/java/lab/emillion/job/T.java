package lab.emillion.job;

import android.content.Context;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;

/**
 * The language of the app. Texts stand in the code in Bulgarian; assets/en.json holds the English of each one.
 * A text that is missing there appears in Bulgarian instead of breaking anything.
 * Until the person chooses: Bulgarian on a Bulgarian phone, English on any other.
 */
final class T {
    private static final String CHOICE = "app_language_v1";
    private static volatile Map<String, String> app = new HashMap<>(), page = new HashMap<>();
    private static volatile boolean english;

    private T() { }

    static void load(Context c) {
        OwnKeyScreen.load(c);
        String choice = c.getSharedPreferences("MainActivity", Context.MODE_PRIVATE).getString(CHOICE, "");
        english = choice.isEmpty() ? !Locale.getDefault().getLanguage().equals("bg") : choice.equals("en");
        if (!english || !app.isEmpty()) return;
        try (InputStream in = c.getAssets().open("en.json")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
            JSONObject all = new JSONObject(out.toString("UTF-8"));
            page = map(all.getJSONObject("page"));
            app = map(all.getJSONObject("app"));
        } catch (IOException | JSONException e) { android.util.Log.w("JOBAgent", "no English texts", e); }
    }

    private static Map<String, String> map(JSONObject o) {
        Map<String, String> out = new HashMap<>();
        for (Iterator<String> i = o.keys(); i.hasNext(); ) { String k = i.next(); out.put(k, o.optString(k)); }
        return out;
    }

    static void choose(Context c, boolean en) {
        c.getSharedPreferences("MainActivity", Context.MODE_PRIVATE).edit().putString(CHOICE, en ? "en" : "bg").commit();
    }

    static boolean english() { return english; }

    /** For the instructions to the AI. */
    static String tongue() { return english ? "English" : "Bulgarian"; }

    static String t(String bg) {
        String en = english ? app.get(bg) : null;
        return en == null ? bg : en;
    }

    /** Our own pages: only whole texts between quotes or tags are replaced, never a part of the code. */
    static String page(String html) {
        if (!english) return html;
        html = html.replace("<html lang=\"bg\">", "<html lang=\"en\">");
        for (Map.Entry<String, String> e : page.entrySet()) {
            String k = e.getKey(), v = e.getValue();
            html = html.replace("'" + k + "'", "'" + v + "'").replace(">" + k + "<", ">" + v + "<").replace("\"" + k + "\"", "\"" + v + "\"");
        }
        return html;
    }
}
