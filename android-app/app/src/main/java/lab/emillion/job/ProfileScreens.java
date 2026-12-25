package lab.emillion.job;

import android.app.AlertDialog;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayList;

/** Dialogs for choosing and editing a search profile, and the sites the person browses by hand with its words. */
final class ProfileScreens {
    private final MainActivity app;

    ProfileScreens(MainActivity app) { this.app = app; }

    void list() {
        if (app.busy()) { app.toast("Първо спри обхода с ■."); return; }
        ArrayList<Profile> all = app.profiles();
        String now = app.profile().id;
        String[] names = new String[all.size() + 3];
        for (int i = 0; i < all.size(); i++) names[i] = (all.get(i).id.equals(now) ? "● " : "○ ") + all.get(i).name;
        names[all.size()] = "+ Нов профил";
        names[all.size() + 1] = "Копирай профилите (за запазване)";
        names[all.size() + 2] = "Внеси копирани профили";
        new AlertDialog.Builder(app).setTitle("За кого търся")
            .setItems(names, (d, i) -> {
                if (i < all.size()) open(all.get(i));
                else if (i == all.size()) {
                    Profile p = new Profile();
                    p.id = "p" + System.currentTimeMillis();
                    p.languages = "български, английски";
                    p.standardSites = false;
                    editProfile(p);
                } else if (i == all.size() + 1) copyProfiles(); else importProfiles();
            }).setNegativeButton("Затвори", (d, w) -> { }).show();
    }

    private void open(Profile p) {
        AlertDialog.Builder box = new AlertDialog.Builder(app).setTitle(p.name).setMessage(p.goal + "\n\nЕзици: " + p.languages)
            .setPositiveButton("Търси с този", (d, w) -> {
                app.saveProfiles(app.profiles(), p.id);
                app.status("Профил „" + p.name + "“. ▶ пуска ИИ.");
                if (app.found().length() > 0) app.showResults(""); else app.setPanel(false);
            })
            .setNeutralButton("Промени", (d, w) -> editProfile(p));
        if (app.profiles().size() > 1) box.setNegativeButton("Изтрий", (d, w) -> new AlertDialog.Builder(app)
            .setMessage("Да изтрия ли профила „" + p.name + "“ и резултатите му?")
            .setPositiveButton("Изтрий", (d2, w2) -> {
                ArrayList<Profile> left = app.profiles();
                left.removeIf(x -> x.id.equals(p.id));
                app.forget(p);
                app.saveProfiles(left, left.get(0).id);
                app.toast("Изтрит.");
            }).setNegativeButton("Откажи", (d2, w2) -> { }).show());
        else box.setNegativeButton("Затвори", (d, w) -> { });
        box.show();
    }

    private EditText field(LinearLayout form, String label, String value, int lines) {
        TextView t = new TextView(app);
        t.setText(label);
        t.setTextSize(13);
        t.setPadding(0, app.dp(12), 0, 0);
        form.addView(t);
        EditText e = new EditText(app);
        e.setText(value);
        e.setTextSize(15);
        e.setInputType(InputType.TYPE_CLASS_TEXT | (lines > 1 ? InputType.TYPE_TEXT_FLAG_MULTI_LINE : 0));
        e.setMinLines(lines);
        e.setMaxLines(Math.max(1, lines * 3));
        form.addView(e, new LinearLayout.LayoutParams(-1, -2));
        return e;
    }

    private void editProfile(Profile p) {
        LinearLayout form = new LinearLayout(app);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(app.dp(20), 0, app.dp(20), app.dp(12));
        EditText name = field(form, "Име на профила", p.name, 1);
        EditText goal = field(form, "Какво търся: работа, място, заплата, какво не искам", p.goal, 4);
        EditText about = field(form, "Опит и умения", p.about, 3);
        EditText languages = field(form, "Езици, които говоря (със запетая)", p.languages, 1);
        EditText words = field(form, "Думи за търсене (всяка на нов ред)", p.words, 3);
        EditText places = field(form, "Места за търсене (всяко на нов ред)", p.places, 2);
        EditText sites = field(form, "Мои сайтове: адрес на списък с обяви (всеки на нов ред)", p.sites, 2);
        android.widget.CheckBox standard = new android.widget.CheckBox(app);
        standard.setText("Обикаляй и вградените сайтове (DEV.BG, remotely.bg, Jobs Without German)");
        standard.setChecked(p.standardSites);
        form.addView(standard);
        ScrollView scroll = new ScrollView(app);
        scroll.addView(form);
        AlertDialog box = new AlertDialog.Builder(app).setTitle(p.name.isEmpty() ? "Нов профил" : "Промени профила").setView(scroll)
            .setPositiveButton("Запази", null).setNegativeButton("Откажи", (d, w) -> { }).setCancelable(false).create();
        box.show();
        // Set after show(), so a missing field does not close the form and lose the text.
        box.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (name.getText().toString().trim().isEmpty() || goal.getText().toString().trim().isEmpty()) { app.toast("Попълни поне име и какво търсиш."); return; }
            p.name = name.getText().toString().trim();
            p.goal = goal.getText().toString().trim();
            p.about = about.getText().toString().trim();
            p.languages = languages.getText().toString().trim();
            p.words = words.getText().toString().trim();
            p.places = places.getText().toString().trim();
            p.standardSites = standard.isChecked();
            StringBuilder good = new StringBuilder();
            int manual = 0, bad = 0;
            for (String s : Profile.lines(sites.getText().toString())) {
                String url = s.contains("://") ? s : "https://" + s;
                if (!app.isHttps(url)) bad++;
                else if (app.manualOnlyHost(url)) manual++;
                else good.append(url).append('\n');
            }
            p.sites = good.toString().trim();
            ArrayList<Profile> all = app.profiles();
            boolean known = false;
            for (int i = 0; i < all.size(); i++) if (all.get(i).id.equals(p.id)) { all.set(i, p); known = true; }
            if (!known) all.add(p);
            app.saveProfiles(all, p.id);
            box.dismiss();
            app.toast("Запазено. Търся с „" + p.name + "“." + (manual > 0 ? " Сайтове само за ръчно ползване не добавих: " + manual + "." : "") +
                (bad > 0 ? " Грешни адреси: " + bad + "." : ""));
            app.status("Профил „" + p.name + "“. ▶ пуска ИИ.");
        });
    }

    private void copyProfiles() {
        ((android.content.ClipboardManager) app.getSystemService(android.content.Context.CLIPBOARD_SERVICE))
            .setPrimaryClip(android.content.ClipData.newPlainText("JOB профили", Profile.write(app.profiles())));
        app.toast("Копирано. Постави го в бележка; след нова версия го копирай оттам и избери „Внеси“.");
    }

    private void importProfiles() {
        android.content.ClipData clip = ((android.content.ClipboardManager) app.getSystemService(android.content.Context.CLIPBOARD_SERVICE)).getPrimaryClip();
        String text = clip == null || clip.getItemCount() == 0 ? "" : String.valueOf(clip.getItemAt(0).coerceToText(app)).trim();
        try { new JSONArray(text).getJSONObject(0).getString("goal"); }
        catch (JSONException e) { app.toast("В клипборда няма копирани профили."); return; }
        ArrayList<Profile> all = app.profiles();
        int count = 0;
        for (Profile p : Profile.parse(text)) { all.removeIf(x -> x.id.equals(p.id)); all.add(p); count++; }
        app.saveProfiles(all, app.profile().id);
        app.toast("Внесени профили: " + count);
    }

    void addOpenSite() {
        String url = app.openAddress();
        if (url == null || !app.isHttps(url)) { app.toast("Първо отвори страница със списък от обяви."); return; }
        if (app.manualOnlyHost(url)) { app.toast("Този сайт забранява автоматично обикаляне. Ползвай „ИИ: оцени тази обява“."); return; }
        ArrayList<Profile> all = app.profiles();
        String now = app.profile().id;
        for (Profile p : all) if (p.id.equals(now)) {
            if (Profile.lines(p.sites).contains(url)) { app.toast("Вече е в профила."); return; }
            p.sites = (p.sites + "\n" + url).trim();
            app.toast("Добавен към „" + p.name + "“. ИИ ще го обикаля.");
        }
        app.saveProfiles(all, now);
    }

    /** Search pages the person opens and browses; the agent never walks these sites. */
    void manualSites() {
        Profile p = app.profile();
        java.util.List<String> words = Profile.lines(p.words), places = Profile.lines(p.places);
        if (words.isEmpty()) { app.toast("Добави думи за търсене в профила."); return; }
        if (places.isEmpty()) places = java.util.Collections.singletonList("");
        ArrayList<String> labels = new ArrayList<>(), urls = new ArrayList<>();
        labels.add("Вход в LinkedIn (влизаш ти)"); urls.add("https://www.linkedin.com/login");
        for (String word : words) for (String place : places) {
            String q = android.net.Uri.encode(word), l = android.net.Uri.encode(place);
            labels.add("LinkedIn · " + word + (place.isEmpty() ? "" : " · " + place));
            urls.add("https://www.linkedin.com/jobs/search/?keywords=" + q + "&location=" + l);
        }
        for (String word : words) for (String place : places) {
            boolean swiss = place.matches("(?i).*(switz|schweiz|швейцар|zurich|zürich|цюрих).*");
            labels.add("Indeed · " + word + (place.isEmpty() ? "" : " · " + place));
            urls.add("https://" + (swiss ? "ch" : "www") + ".indeed.com/jobs?q=" + android.net.Uri.encode(word) + "&l=" + android.net.Uri.encode(place));
        }
        new AlertDialog.Builder(app).setTitle("Отваряш ти, оценява ИИ")
            .setItems(labels.toArray(new String[0]), (d, i) -> {
                app.setPanel(false);
                app.openManual(urls.get(i));
                app.toast("Отвори обява и натисни зеления бутон долу.");
            }).setNegativeButton("Затвори", (d, w) -> { }).show();
    }
}
