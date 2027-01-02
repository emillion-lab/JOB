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
        if (app.busy()) { app.toast(T.t("Първо спри обхода с ■.")); return; }
        ArrayList<Profile> all = app.profiles();
        String now = app.profile().id;
        String[] names = new String[all.size() + 3];
        for (int i = 0; i < all.size(); i++) names[i] = (all.get(i).id.equals(now) ? "● " : "○ ") + all.get(i).name;
        names[all.size()] = T.t("+ Нов профил");
        names[all.size() + 1] = T.t("Копирай профилите (за запазване)");
        names[all.size() + 2] = T.t("Внеси копирани профили");
        new AlertDialog.Builder(app).setTitle(T.t("За кого търся"))
            .setItems(names, (d, i) -> {
                if (i < all.size()) open(all.get(i));
                else if (i == all.size()) {
                    Profile p = new Profile();
                    p.id = "p" + System.currentTimeMillis();
                    p.languages = T.t("български, английски");
                    p.standardSites = false;
                    editProfile(p);
                } else if (i == all.size() + 1) copyProfiles(); else importProfiles();
            }).setNegativeButton(T.t("Затвори"), (d, w) -> { }).show();
    }

    private void open(Profile p) {
        AlertDialog.Builder box = new AlertDialog.Builder(app).setTitle(p.name).setMessage(p.goal + T.t("\n\nЕзици: ") + p.languages)
            .setPositiveButton(T.t("Търси с този"), (d, w) -> {
                app.saveProfiles(app.profiles(), p.id);
                app.status(T.t("Профил „") + p.name + T.t("“. ⚡ търси навсякъде."));
                app.showNow();
            })
            .setNeutralButton(T.t("Промени"), (d, w) -> editProfile(p));
        if (app.profiles().size() > 1) box.setNegativeButton(T.t("Изтрий"), (d, w) -> new AlertDialog.Builder(app)
            .setMessage(T.t("Да изтрия ли профила „") + p.name + T.t("“ и резултатите му?"))
            .setPositiveButton(T.t("Изтрий"), (d2, w2) -> {
                ArrayList<Profile> left = app.profiles();
                left.removeIf(x -> x.id.equals(p.id));
                app.forget(p);
                QuickSearch.file(app.getFilesDir(), p).delete();
                app.saveProfiles(left, left.get(0).id);
                app.toast(T.t("Изтрит."));
            }).setNegativeButton(T.t("Откажи"), (d2, w2) -> { }).show());
        else box.setNegativeButton(T.t("Затвори"), (d, w) -> { });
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

    void editProfile(Profile p) {
        LinearLayout form = new LinearLayout(app);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(app.dp(20), 0, app.dp(20), app.dp(12));
        android.widget.Button fill = new android.widget.Button(app);
        fill.setText(T.t("Попълни от CV"));
        fill.setAllCaps(false);
        form.addView(fill, new LinearLayout.LayoutParams(-1, -2));
        EditText name = field(form, T.t("Име на профила"), p.name, 1);
        EditText goal = field(form, T.t("Какво търся: работа, място, заплата, какво не искам"), p.goal, 4);
        EditText words = field(form, T.t("Търси: думи в заглавието на обявата (всяка на нов ред, най-важните най-горе; стига една да съвпадне)"), p.words, 4);
        EditText exclude = field(form, T.t("Изключи: заглавия с тези думи (всяка на нов ред)"), p.exclude, 3);
        EditText places = field(form, T.t("Места (всяко на нов ред; „дистанционно“ също)"), p.places, 2);
        EditText languages = field(form, T.t("Езици, които говоря (със запетая). Обяви на друг език или с друг задължителен език се скриват"), p.languages, 1);
        EditText about = field(form, T.t("Опит и умения"), p.about, 3);
        EditText days = field(form, T.t("Най-много на колко дни да е обявата"), String.valueOf(p.days), 1);
        days.setInputType(InputType.TYPE_CLASS_NUMBER);
        android.widget.CheckBox daily = check(form, T.t("Търси сам всяка сутрин и пращай известие"), p.daily);
        android.widget.CheckBox judge = check(form, T.t("ИИ да оценява сам най-близките нови обяви"), p.judge);
        EditText sites = field(form, T.t("Мои сайтове за ▶: адрес на списък с обяви (всеки на нов ред)"), p.sites, 2);
        android.widget.CheckBox standard = check(form, T.t("▶ да обикаля и вградените сайтове (DEV.BG, remotely.bg, Jobs Without German)"), p.standardSites);
        fill.setOnClickListener(v -> fillFromCv(p, new Form(fill, name, goal, about, languages, words, exclude)));
        ScrollView scroll = new ScrollView(app);
        scroll.addView(form);
        AlertDialog box = new AlertDialog.Builder(app).setTitle(p.name.isEmpty() ? T.t("Нов профил") : T.t("Промени профила")).setView(scroll)
            .setPositiveButton(T.t("Запази"), null).setNegativeButton(T.t("Откажи"), (d, w) -> { }).setCancelable(false).create();
        box.show();
        // Set after show(), so a missing field does not close the form and lose the text.
        box.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (name.getText().toString().trim().isEmpty() || goal.getText().toString().trim().isEmpty()) { app.toast(T.t("Попълни поне име и какво търсиш.")); return; }
            p.name = name.getText().toString().trim();
            p.goal = goal.getText().toString().trim();
            p.about = about.getText().toString().trim();
            p.languages = languages.getText().toString().trim();
            p.words = words.getText().toString().trim();
            p.places = places.getText().toString().trim();
            p.exclude = exclude.getText().toString().trim();
            try { p.days = Math.max(1, Math.min(60, Integer.parseInt(days.getText().toString().trim()))); } catch (NumberFormatException e) { p.days = 14; }
            p.daily = daily.isChecked();
            p.judge = judge.isChecked();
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
            app.dailyChanged();
            box.dismiss();
            app.toast(T.t("Запазено. Търся с „") + p.name + T.t("“.") + (manual > 0 ? T.t(" Сайтове само за ръчно ползване не добавих: ") + manual + "." : "") +
                (bad > 0 ? T.t(" Грешни адреси: ") + bad + "." : ""));
            app.status(T.t("Профил „") + p.name + T.t("“. ⚡ търси навсякъде."));
        });
    }

    private android.widget.CheckBox check(LinearLayout form, String label, boolean on) {
        android.widget.CheckBox c = new android.widget.CheckBox(app);
        c.setText(label);
        c.setChecked(on);
        form.addView(c);
        return c;
    }

    // ------------------------------------------------------------ a profile out of a CV
    private static final class Form {
        final android.widget.Button button; final EditText name, goal, about, languages, words, exclude;
        Form(android.widget.Button button, EditText name, EditText goal, EditText about, EditText languages, EditText words, EditText exclude) {
            this.button = button; this.name = name; this.goal = goal; this.about = about; this.languages = languages; this.words = words; this.exclude = exclude;
        }
    }

    private Form filling;

    private void fillFromCv(Profile p, Form form) {
        filling = form;
        AlertDialog.Builder box = new AlertDialog.Builder(app).setTitle(T.t("Попълни от CV"))
            .setMessage(T.t("ИИ чете CV-то и предлага какво да се търси и какво да се изключва. Ти преглеждаш и записваш.\n\nТекстът се праща към безплатния ИИ (AI Workshop) без телефон, имейл и линкове. Името и фирмите остават в него."))
            .setPositiveButton(p.cv.isEmpty() ? T.t("Избери файл") : T.t("Ползвай ") + p.cvName, (d, w) -> { if (p.cv.isEmpty()) pick(PICK_FILL); else readCv(android.net.Uri.parse(p.cv), p.cvName); })
            .setNeutralButton(T.t("Постави текст"), (d, w) -> pasteCv());
        if (p.cv.isEmpty()) box.setNegativeButton(T.t("Откажи"), (d, w) -> { }); else box.setNegativeButton(T.t("Друг файл"), (d, w) -> pick(PICK_FILL));
        box.show();
    }

    private void pasteCv() {
        EditText text = new EditText(app);
        text.setMinLines(8);
        text.setMaxLines(14);
        text.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        text.setHint(T.t("Текстът на CV-то"));
        new AlertDialog.Builder(app).setTitle(T.t("Текст на CV")).setView(text).setNegativeButton(T.t("Откажи"), (d, w) -> { })
            .setPositiveButton(T.t("Попълни"), (d, w) -> { if (text.getText().toString().trim().length() < 150) app.toast(T.t("Твърде малко текст.")); else ask(text.getText().toString()); }).show();
    }

    private void readCv(android.net.Uri file, String name) {
        Form form = filling;
        form.button.setEnabled(false);
        form.button.setText(T.t("Чета ") + name + "…");
        CvReader.read(app, file, name, (text, error) -> {
            if (error.isEmpty()) { ask(text); return; }
            form.button.setEnabled(true);
            form.button.setText(T.t("Попълни от CV"));
            app.toast(error);
        });
    }

    private void ask(String cv) {
        Form form = filling;
        form.button.setEnabled(false);
        form.button.setText(T.t("ИИ чете CV-то… (до минута)"));
        new Thread(() -> {
            org.json.JSONObject found = null;
            String error = T.t("ИИ не отговори. Опитай пак или попълни на ръка.");
            try { found = Ai.profileFromCv(cv); }
            catch (Ai.Failure e) { if (e.dayLimit) error = e.say(T.t("Безплатният ИИ е изчерпан за днес. Попълни на ръка или опитай утре.")); }
            catch (Exception ignored) { }
            final org.json.JSONObject o = found;
            final String why = error;
            app.runOnUiThread(() -> {
                form.button.setEnabled(true);
                form.button.setText(T.t("Попълни от CV"));
                if (o == null) { app.toast(why); return; }
                put(form.name, o.optString("name"));
                put(form.goal, o.optString("goal"));
                put(form.about, o.optString("about"));
                put(form.languages, o.optString("languages"));
                put(form.words, rows(o.optJSONArray("words")));
                put(form.exclude, rows(o.optJSONArray("exclude")));
                app.toast(T.t("Готово. Прегледай думите, добави места и натисни „Запази“."));
            });
        }).start();
    }

    private static void put(EditText field, String value) { if (!value.trim().isEmpty()) field.setText(value.trim()); }

    private static String rows(JSONArray a) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; a != null && i < a.length(); i++) if (!a.optString(i).trim().isEmpty()) out.append(a.optString(i).trim()).append('\n');
        return out.toString().trim();
    }

    private void copyProfiles() {
        ((android.content.ClipboardManager) app.getSystemService(android.content.Context.CLIPBOARD_SERVICE))
            .setPrimaryClip(android.content.ClipData.newPlainText(T.t("JOB профили"), Profile.write(app.profiles())));
        app.toast(T.t("Копирано. Постави го в бележка; след нова версия го копирай оттам и избери „Внеси“."));
    }

    private void importProfiles() {
        android.content.ClipData clip = ((android.content.ClipboardManager) app.getSystemService(android.content.Context.CLIPBOARD_SERVICE)).getPrimaryClip();
        String text = clip == null || clip.getItemCount() == 0 ? "" : String.valueOf(clip.getItemAt(0).coerceToText(app)).trim();
        try { new JSONArray(text).getJSONObject(0).getString("goal"); }
        catch (JSONException e) { app.toast(T.t("В клипборда няма копирани профили.")); return; }
        ArrayList<Profile> all = app.profiles();
        int count = 0;
        for (Profile p : Profile.parse(text)) { all.removeIf(x -> x.id.equals(p.id)); all.add(p); count++; }
        app.saveProfiles(all, app.profile().id);
        app.toast(T.t("Внесени профили: ") + count);
    }

    void addOpenSite() {
        String url = app.openAddress();
        if (url == null || !app.isHttps(url)) { app.toast(T.t("Първо отвори страница със списък от обяви.")); return; }
        if (app.manualOnlyHost(url)) { app.toast(T.t("Този сайт забранява автоматично обикаляне. Ползвай „ИИ: оцени тази обява“.")); return; }
        ArrayList<Profile> all = app.profiles();
        String now = app.profile().id;
        for (Profile p : all) if (p.id.equals(now)) {
            if (Profile.lines(p.sites).contains(url)) { app.toast(T.t("Вече е в профила.")); return; }
            p.sites = (p.sites + "\n" + url).trim();
            app.toast(T.t("Добавен към „") + p.name + T.t("“. ИИ ще го обикаля."));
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
        String[] names = new String[MANUAL.length + 1];
        for (int i = 0; i < MANUAL.length; i++) names[i] = T.t(MANUAL[i][0]);
        names[MANUAL.length] = T.t("Последният прочетен списък, без скролване");
        new AlertDialog.Builder(app).setTitle(T.t("Отваряш ти, оценява ИИ")).setItems(names, (d, i) -> {
            if (i == MANUAL.length) app.quick().again();
            else if (MANUAL[i][1].contains("{q}")) chooseWords(MANUAL[i][0], MANUAL[i][1]); else show(MANUAL[i][1]);
        }).setNegativeButton(T.t("Затвори"), (d, w) -> { }).show();
    }

    private void chooseWords(String site, String address) {
        Profile p = app.profile();
        java.util.List<String> words = Profile.lines(p.words), places = address.contains("{l}") ? Profile.lines(p.places) : new ArrayList<>();
        if (words.isEmpty()) { app.toast(T.t("Добави думи за търсене в профила.")); return; }
        if (places.isEmpty()) places = java.util.Collections.singletonList("");
        ArrayList<String> labels = new ArrayList<>(), urls = new ArrayList<>();
        for (String place : places) for (String word : words) {
            boolean swiss = place.matches("(?i).*(switz|schweiz|швейцар|zurich|zürich|цюрих).*");
            labels.add(word + (place.isEmpty() ? "" : " · " + place));
            urls.add(address.replace("{q}", android.net.Uri.encode(word)).replace("{l}", android.net.Uri.encode(place)).replace("{indeed}", swiss ? "ch" : "bg"));
        }
        new AlertDialog.Builder(app).setTitle(site).setItems(labels.toArray(new String[0]), (d, i) -> show(urls.get(i)))
            .setNegativeButton(T.t("Назад"), (d, w) -> manualSites()).show();
    }

    private void show(String url) {
        app.setPanel(false);
        app.openManual(url);
        app.toast(T.t("Отвори обява и натисни зеления бутон долу."));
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
    private static final int PICK_CV = 71, PICK_OTHER = 72, PICK_FILL = 73;
    private android.webkit.ValueCallback<android.net.Uri[]> waiting;

    void chooseCv() {
        Profile p = app.profile();
        AlertDialog.Builder box = new AlertDialog.Builder(app).setTitle(T.t("CV за „") + p.name + T.t("“"))
            .setMessage(p.cv.isEmpty() ? T.t("Избери файла веднъж. Когато сайт поиска CV, приложението ще ти го предложи. Файлът остава на телефона.")
                : T.t("Избрано: ") + p.cvName + T.t("\n\nПредлага се, когато натиснеш „качи CV“ в някой сайт. Изпращаш винаги ти."))
            .setPositiveButton(p.cv.isEmpty() ? T.t("Избери файл") : T.t("Смени"), (d, w) -> pick(PICK_CV))
            .setNegativeButton(T.t("Затвори"), (d, w) -> { });
        if (!p.cv.isEmpty()) box.setNeutralButton(T.t("Махни"), (d, w) -> saveCv("", ""));
        box.show();
    }

    private void pick(int request) {
        android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(android.content.Intent.CATEGORY_OPENABLE).setType("*/*")
            .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION | android.content.Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        if (request != PICK_OTHER) i.putExtra(android.content.Intent.EXTRA_MIME_TYPES, new String[]{"application/pdf", "text/plain", "application/msword",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"});
        try { app.startActivityForResult(i, request); }
        catch (android.content.ActivityNotFoundException e) { app.toast(T.t("Няма приложение за избор на файл.")); answer(null); }
    }

    void picked(int request, android.net.Uri file) {
        if (request == PICK_OTHER) { answer(file); return; }
        if (request == PICK_FILL && file != null && filling != null) { readCv(file, title(file)); return; }
        if (request != PICK_CV || file == null) return;
        try { app.getContentResolver().takePersistableUriPermission(file, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION); }
        catch (SecurityException e) { app.toast(T.t("Този файл не може да се запомни. Избери го от „Изтегляния“.")); return; }
        String name = title(file);
        saveCv(file.toString(), name);
        app.toast(T.t("Запомних ") + name);
    }

    private String title(android.net.Uri file) {
        try (android.database.Cursor c = app.getContentResolver().query(file, new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) return c.getString(0);
        } catch (Exception ignored) { }
        return "CV";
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
        new AlertDialog.Builder(app).setTitle(T.t("Кой файл да дам на сайта?")).setMessage("CV: " + p.cvName)
            .setPositiveButton(T.t("Дай CV"), (d, w) -> {
                android.net.Uri file = android.net.Uri.parse(p.cv);
                try (java.io.InputStream in = app.getContentResolver().openInputStream(file)) { answer(in == null ? null : file); }
                catch (Exception e) { app.toast(T.t("CV файлът вече не е достъпен. Избери го пак от ☰ → Моето CV.")); answer(null); }
            })
            .setNeutralButton(T.t("Друг файл"), (d, w) -> pick(PICK_OTHER))
            .setNegativeButton(T.t("Откажи"), (d, w) -> answer(null))
            .setOnCancelListener(d -> answer(null)).show();
    }

    /** The page waits until it gets an answer, also when that is "nothing". */
    private void answer(android.net.Uri file) {
        if (waiting != null) waiting.onReceiveValue(file == null ? null : new android.net.Uri[]{file});
        waiting = null;
    }

    // ------------------------------------------------------------ official career pages for the hand-driven list
    private static final String[][] EMPLOYER_SITES = {
        {"ServiceNow", "https://careers.servicenow.com/"},
        {"Swisscom", "https://www.swisscom.ch/en/about/career/vacancies.html"},
        {"Accenture", "https://www.accenture.com/us-en/careers/jobsearch"},
        {"IBM", "https://www.ibm.com/careers/search"},
        {"SAP", "https://jobs.sap.com/en/jobs/"},
        {"Datadog", "https://careers.datadoghq.com/"},
        {"Canonical", "https://canonical.com/careers/all?location=emea"},
        {"Elastic", "https://jobs.elastic.co/"},
        {"Companial", "https://jobs.lever.co/companial/"},
        {"Ashby", "https://jobs.ashbyhq.com/Ashby"},
        {"Siemens", "https://jobs.siemens.com/"},
        {"DXC Technology", "https://careers.dxc.com/"},
        {"Capgemini", "https://www.capgemini.com/us-en/careers/join-capgemini/job-search/"},
        {"Red Hat", "https://www.redhat.com/en/jobs"},
        {"Microsoft", "https://careers.microsoft.com/?do=search"}
    };

    void employers(EditText urls, int most) {
        // Official first-party discovery pages, not claims of current job vacancies.
        String[] labels = new String[EMPLOYER_SITES.length];
        for (int i = 0; i < EMPLOYER_SITES.length; i++)
            labels[i] = EMPLOYER_SITES[i][0] + T.t(" · официални кариери");
        new AlertDialog.Builder(app).setTitle(T.t("Работодатели: директни кариерни страници"))
            .setItems(labels, (dialog, which) -> {
                if (app.busy()) { app.toast(T.t("Спри автоматизацията, преди да отвориш сайт.")); return; }
                app.openManual(EMPLOYER_SITES[which][1]);
                app.status(T.t("Официален работодател: ") + EMPLOYER_SITES[which][0] +
                    T.t(". Избери конкретна обява и натисни „+ Отворен URL“ или „Прочети“."));
            })
            .setNeutralButton(T.t("+ Всички в списъка"), (dialog, which) -> {
                if (app.busy()) { app.toast(T.t("Спри обхода преди промяна на списъка.")); return; }
                String current = urls.getText().toString().trim();
                java.util.Set<String> known = new java.util.HashSet<>(java.util.Arrays.asList(current.split("[\\s,;]+")));
                StringBuilder combined = new StringBuilder(current);
                int added = 0;
                for (String[] site : EMPLOYER_SITES) {
                    if (known.add(site[1]) && known.size() <= most) {
                        if (combined.length() > 0) combined.append("\n");
                        combined.append(site[1]); added++;
                    }
                }
                urls.setText(combined.toString());
                app.status(T.t("Добавени ") + added + T.t(" кариерни сайта. Списъчните страници ще бъдат отложени за HA, не се броят за обяви."));
            })
            .setNegativeButton(T.t("Затвори"), (dialog, which) -> { }).show();
    }
}
