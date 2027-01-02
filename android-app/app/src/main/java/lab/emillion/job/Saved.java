package lab.emillion.job;

import android.app.AlertDialog;
import android.content.Intent;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Advertisements the person kept with the old hand-driven tools. They stay on the phone until shared. */
final class Saved {
    private static final String STORAGE = "private_jobs_v1";
    private static final int MAX_JOBS = 200;
    private final MainActivity app;

    Saved(MainActivity app) { this.app = app; }

    private JSONArray load() {
        try { return new JSONArray(app.prefs().getString(STORAGE, "[]")); }
        catch (JSONException ex) { return new JSONArray(); }
    }

    void store(JSONObject job) {
        JSONArray old = load();
        JSONArray data = new JSONArray();
        data.put(job);
        String url = job.optString("url");
        for (int i = 0; i < old.length() && data.length() < MAX_JOBS; i++) {
            JSONObject item = old.optJSONObject(i);
            if (item != null && !url.equals(item.optString("url"))) data.put(item);
        }
        app.prefs().edit().putString(STORAGE, data.toString()).apply();
    }

    void show() {
        JSONArray data = load();
        if (data.length() == 0) { app.toast(T.t("Още няма запазени обяви.")); return; }
        String[] labels = new String[data.length()];
        for (int i = 0; i < data.length(); i++) {
            JSONObject j = data.optJSONObject(i);
            labels[i] = (j == null ? "?" : j.optString("title", T.t("Без заглавие")) + " · " +
                j.optString("company") + " · " + j.optInt("score") + "/100");
        }
        new AlertDialog.Builder(app).setTitle(T.t("Запазени обяви · ") + data.length())
            .setItems(labels, (d, which) -> {
                JSONObject j = data.optJSONObject(which);
                if (j != null && app.isHttps(j.optString("url"))) app.openManual(j.optString("url"));
            }).setPositiveButton(T.t("Затвори"), (d, w) -> { }).show();
    }

    void share() {
        JSONArray saved = load();
        if (saved.length() == 0) { app.toast(T.t("Няма данни за споделяне.")); return; }
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("application/json");
        send.putExtra(Intent.EXTRA_SUBJECT, "JOB Mobile Collector · local jobs");
        send.putExtra(Intent.EXTRA_TEXT, saved.toString());
        app.startActivity(Intent.createChooser(send, T.t("Експортирай обявите")));
    }

    /** How many of these words a text holds: the old hand-driven crawl, without AI. */
    private static final String[] TERMS = {
        "service delivery", "it service", "itsm", "itil", "incident management",
        "problem management", "change management", "service now", "servicenow",
        "vendor management", "sla", "automation", "ai operations", "operations lead",
        "technical service", "incident manager", "support manager", "major incident"
    };
    static int score(String text) {
        String haystack = text.toLowerCase(java.util.Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ");
        int hits = 0;
        for (String term : TERMS) if (haystack.contains(term)) hits++;
        return Math.min(100, Math.round(100f * hits / 8));
    }
}
