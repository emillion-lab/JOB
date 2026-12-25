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

    /** Sites that refuse robots or need a sign-in: the person opens and browses them, the agent never walks them. */
    private static final String[][] MANUAL = {
        {"LinkedIn", "https://www.linkedin.com/jobs/search/?keywords={q}&location={l}"},
        {"LinkedIn: вход (влизаш ти)", "https://www.linkedin.com/login"},
        {"Indeed", "https://{indeed}.indeed.com/jobs?q={q}&l={l}"},
        {"Google Jobs", "https://www.google.com/search?udm=8&q={q}+{l}"},
        {"jobs.ch", "https://www.jobs.ch/en/vacancies/?term={q}"},
        {"jobup.ch", "https://www.jobup.ch/en/jobs/?term={q}"},
        {"XING", "https://www.xing.com/jobs/search?keywords={q}&location={l}"},
        {"Jobs.bg: ИТ мениджъри, София", "https://www.jobs.bg/front_job_search.php?location_sid=1&s_c%5B0%5D=1780"},
        {"Jobs.bg: ИТ проекти, София", "https://www.jobs.bg/front_job_search.php?s_c%5B%5D=1786&location_sid=1"},
        {"Glassdoor", "https://www.glassdoor.com/Job/index.htm"},
        {"SwissDevJobs", "https://swissdevjobs.ch/"},
        {"Wellfound", "https://wellfound.com/jobs"},
    };

    void manualSites() {
        String[] names = new String[MANUAL.length];
        for (int i = 0; i < names.length; i++) names[i] = MANUAL[i][0];
        new AlertDialog.Builder(app).setTitle("Отваряш ти, оценява ИИ").setItems(names, (d, i) -> {
            if (MANUAL[i][1].contains("{q}")) chooseWords(MANUAL[i][0], MANUAL[i][1]); else show(MANUAL[i][1]);
        }).setNegativeButton("Затвори", (d, w) -> { }).show();
    }

    private void chooseWords(String site, String address) {
        Profile p = app.profile();
        java.util.List<String> words = Profile.lines(p.words), places = address.contains("{l}") ? Profile.lines(p.places) : new ArrayList<>();
        if (words.isEmpty()) { app.toast("Добави думи за търсене в профила."); return; }
        if (places.isEmpty()) places = java.util.Collections.singletonList("");
        ArrayList<String> labels = new ArrayList<>(), urls = new ArrayList<>();
        for (String place : places) for (String word : words) {
            boolean swiss = place.matches("(?i).*(switz|schweiz|швейцар|zurich|zürich|цюрих).*");
            labels.add(word + (place.isEmpty() ? "" : " · " + place));
            urls.add(address.replace("{q}", android.net.Uri.encode(word)).replace("{l}", android.net.Uri.encode(place)).replace("{indeed}", swiss ? "ch" : "bg"));
        }
        new AlertDialog.Builder(app).setTitle(site).setItems(labels.toArray(new String[0]), (d, i) -> show(urls.get(i)))
            .setNegativeButton("Назад", (d, w) -> manualSites()).show();
    }

    private void show(String url) {
        app.setPanel(false);
        app.openManual(url);
        app.toast("Отвори обява и натисни зеления бутон долу.");
    }

    /** The usual "desktop site" switch of a browser, for sites whose mobile page only pushes their app. */
    static void desktop(android.webkit.WebSettings settings, String mobileAgent, boolean on) {
        settings.setUserAgentString(on ? mobileAgent.replaceFirst("\\(Linux; Android[^)]*\\)", "(X11; Linux x86_64)").replace(" Mobile ", " ") : mobileAgent);
        settings.setUseWideViewPort(on);
        settings.setLoadWithOverviewMode(on);
        settings.setBuiltInZoomControls(on);
        settings.setDisplayZoomControls(false);
    }

    // ------------------------------------------------------------ CV: offered when the person taps a site's upload button
    private static final int PICK_CV = 71, PICK_OTHER = 72;
    private android.webkit.ValueCallback<android.net.Uri[]> waiting;

    void chooseCv() {
        Profile p = app.profile();
        AlertDialog.Builder box = new AlertDialog.Builder(app).setTitle("CV за „" + p.name + "“")
            .setMessage(p.cv.isEmpty() ? "Избери файла веднъж. Когато сайт поиска CV, приложението ще ти го предложи. Файлът остава на телефона."
                : "Избрано: " + p.cvName + "\n\nПредлага се, когато натиснеш „качи CV“ в някой сайт. Изпращаш винаги ти.")
            .setPositiveButton(p.cv.isEmpty() ? "Избери файл" : "Смени", (d, w) -> pick(PICK_CV))
            .setNegativeButton("Затвори", (d, w) -> { });
        if (!p.cv.isEmpty()) box.setNeutralButton("Махни", (d, w) -> saveCv("", ""));
        box.show();
    }

    private void pick(int request) {
        android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(android.content.Intent.CATEGORY_OPENABLE).setType("*/*")
            .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION | android.content.Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        if (request == PICK_CV) i.putExtra(android.content.Intent.EXTRA_MIME_TYPES, new String[]{"application/pdf", "application/msword",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"});
        try { app.startActivityForResult(i, request); }
        catch (android.content.ActivityNotFoundException e) { app.toast("Няма приложение за избор на файл."); answer(null); }
    }

    void picked(int request, android.net.Uri file) {
        if (request == PICK_OTHER) { answer(file); return; }
        if (request != PICK_CV || file == null) return;
        try { app.getContentResolver().takePersistableUriPermission(file, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION); }
        catch (SecurityException e) { app.toast("Този файл не може да се запомни. Избери го от „Изтегляния“."); return; }
        String name = "CV";
        try (android.database.Cursor c = app.getContentResolver().query(file, new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) name = c.getString(0);
        } catch (Exception ignored) { }
        saveCv(file.toString(), name);
        app.toast("Запомних " + name);
    }

    private void saveCv(String file, String name) {
        ArrayList<Profile> all = app.profiles();
        String now = app.profile().id;
        for (Profile p : all) if (p.id.equals(now)) { p.cv = file; p.cvName = name; }
        app.saveProfiles(all, now);
    }

    void offerCv(android.webkit.ValueCallback<android.net.Uri[]> callback) {
        answer(null);
        waiting = callback;
        Profile p = app.profile();
        if (p.cv.isEmpty()) { pick(PICK_OTHER); return; }
        new AlertDialog.Builder(app).setTitle("Кой файл да дам на сайта?").setMessage("CV: " + p.cvName)
            .setPositiveButton("Дай CV", (d, w) -> {
                android.net.Uri file = android.net.Uri.parse(p.cv);
                try (java.io.InputStream in = app.getContentResolver().openInputStream(file)) { answer(in == null ? null : file); }
                catch (Exception e) { app.toast("CV файлът вече не е достъпен. Избери го пак от ☰ → Моето CV."); answer(null); }
            })
            .setNeutralButton("Друг файл", (d, w) -> pick(PICK_OTHER))
            .setNegativeButton("Откажи", (d, w) -> answer(null))
            .setOnCancelListener(d -> answer(null)).show();
    }

    /** The page waits until it gets an answer, also when that is "nothing". */
    private void answer(android.net.Uri file) {
        if (waiting != null) waiting.onReceiveValue(file == null ? null : new android.net.Uri[]{file});
        waiting = null;
    }
}
