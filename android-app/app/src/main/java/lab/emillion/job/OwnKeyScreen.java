package lab.emillion.job;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import java.util.Locale;

/** ☰ → My AI: whose key, which model, and whether the free AI goes first. The key stays in the app's private storage, which is not backed up. */
final class OwnKeyScreen {
    private static final String PLACE = "own_ai_v1";
    private OwnKeyScreen() { }

    private static android.content.SharedPreferences store(Context c) { return c.getSharedPreferences("OwnKey", Context.MODE_PRIVATE); }
    static void load(Context c) { OwnKey.use(OwnKey.read(store(c).getString(PLACE, ""))); }

    private static void keep(Context c, OwnKey k) {
        try {
            if (k == null) store(c).edit().remove(PLACE).commit(); else store(c).edit().putString(PLACE, k.write()).commit();
            OwnKey.use(k);
        } catch (org.json.JSONException ignored) { }
    }

    static String note() {
        OwnKey k = OwnKey.mine();
        return k == null ? T.t("По желание: търси с твой API ключ, без дневния лимит") : k.freeFirst ? T.t("Резерва, ако безплатният свърши: ") + k.model : T.t("Обявите чете ") + k.model;
    }

    private static TextView text(LinearLayout form, String s) {
        TextView v = new TextView(form.getContext());
        v.setText(s); v.setTextSize(15); v.setPadding(0, Look.dp(form.getContext(), 12), 0, 0);
        form.addView(v);
        return v;
    }
    private static Spinner choice(LinearLayout form, String[] items) {
        Spinner s = new Spinner(form.getContext());
        s.setAdapter(new ArrayAdapter<>(form.getContext(), android.R.layout.simple_spinner_dropdown_item, items));
        s.setMinimumHeight(Look.dp(form.getContext(), 48));
        form.addView(s, new LinearLayout.LayoutParams(-1, -2));
        return s;
    }

    static void open(MainActivity app, TextView menuNote) {
        OwnKey now = OwnKey.mine();
        int side = Look.dp(app, 20);
        LinearLayout form = new LinearLayout(app);
        form.setOrientation(LinearLayout.VERTICAL); form.setPadding(side, 0, side, side);
        ScrollView scroll = new ScrollView(app); scroll.addView(form);

        text(form, T.t("Без ключ работи общият безплатен ИИ с дневен лимит. С твой API ключ търсиш без него. Ключът стои само в телефона и отива направо при избраната услуга."));
        text(form, T.t("API ключ"));
        EditText key = new EditText(app);
        key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        key.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        key.setHint(now == null ? "" : "••••••••");
        form.addView(key, new LinearLayout.LayoutParams(-1, -2));

        text(form, T.t("Чий е ключът"));
        String[] names = new String[OwnKey.SERVICES.length];
        for (int i = 0; i < names.length; i++) names[i] = OwnKey.SERVICES[i].name.isEmpty() ? T.t("Друга (съвместима с OpenAI)") : OwnKey.SERVICES[i].name;
        Spinner service = choice(form, names);
        EditText base = new EditText(app);
        base.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI); base.setHint("https://…/v1");
        form.addView(base, new LinearLayout.LayoutParams(-1, -2));
        if (now != null) { service.setSelection(place(now.service)); base.setText(now.base); }
        android.widget.Button get = new android.widget.Button(app, null, android.R.attr.borderlessButtonStyle);
        get.setAllCaps(false); get.setText(T.t("Вземи ключ от тази услуга"));
        get.setOnClickListener(v -> { try { app.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(OwnKey.SERVICES[service.getSelectedItemPosition()].keys))); } catch (android.content.ActivityNotFoundException e) { app.toast(T.t("Няма браузър за този линк.")); } });
        form.addView(get);
        service.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int at, long id) {
                boolean other = OwnKey.SERVICES[at].id.equals("other");
                base.setVisibility(other ? View.VISIBLE : View.GONE); get.setVisibility(other ? View.GONE : View.VISIBLE);
            }
            @Override public void onNothingSelected(AdapterView<?> p) { }
        });
        key.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { String g = OwnKey.guess(s.toString().trim()); if (!g.isEmpty()) service.setSelection(place(g)); }
        });

        CheckBox free = new CheckBox(app);
        if (now != null) {
            text(form, T.t("Модел"));
            String[] ids = new String[Math.max(1, now.list.size())]; int at = 0; ids[0] = now.model;
            for (int i = 0; i < now.list.size(); i++) { ids[i] = now.list.get(i).id; if (ids[i].equals(now.model)) at = i; }
            Spinner model = choice(form, ids); model.setSelection(at);
            TextView price = text(form, "");
            model.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override public void onItemSelected(AdapterView<?> p, View v, int i, long id) {
                    double cost = i < now.list.size() ? now.list.get(i).cost : -1;
                    price.setText(cost < 0 ? "" : cost == 0 ? T.t("Безплатен модел.") : T.t("Приблизителна цена за 100 обяви: $") + String.format(Locale.US, "%.2f", cost * 100));
                    if (!ids[i].equals(now.model)) { now.model = ids[i]; keep(app, now); menuNote.setText(note()); }
                }
                @Override public void onNothingSelected(AdapterView<?> p) { }
            });
            free.setText(T.t("Първо безплатният ИИ, моят ключ е резерва")); free.setChecked(now.freeFirst); free.setMinHeight(Look.dp(app, 48));
            free.setOnCheckedChangeListener((b, on) -> { now.freeFirst = on; keep(app, now); menuNote.setText(note()); });
            form.addView(free);
        }
        TextView say = text(form, T.t("Абонамент за ChatGPT, Claude или Gemini не е API ключ. Ключът се взема отделно и повечето услуги таксуват по него."));

        AlertDialog.Builder made = new AlertDialog.Builder(app).setTitle(T.t("Моят ИИ")).setView(scroll).setPositiveButton(T.t("Провери и запази"), null).setNegativeButton(T.t("Затвори"), null);
        if (now != null) made.setNeutralButton(T.t("Изтрий ключа"), (d, w) -> { keep(app, null); menuNote.setText(note()); app.toast(T.t("Ключът е изтрит.")); });
        AlertDialog box = made.show();
        if (box.getWindow() != null) box.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);   // no screenshots of a key
        box.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            OwnKey.Service s = OwnKey.SERVICES[service.getSelectedItemPosition()];
            boolean same = now != null && now.service.equals(s.id);
            String typed = key.getText().toString().trim();
            if (typed.isEmpty() && same) typed = now.key;
            if (typed.isEmpty()) { key.requestFocus(); return; }
            if (!typed.matches("[\\x21-\\x7e]+")) { say.setText(T.t("В ключа има интервал или непознат знак. Копирай го пак.")); return; }
            OwnKey k = new OwnKey(s.id, typed, base.getText().toString().trim());
            k.freeFirst = same && now.freeFirst;
            v.setEnabled(false); say.setText(T.t("Проверявам ключа…"));
            new Thread(() -> {
                String wrong = "";
                try { k.findModels(); k.complete(k.model, "", "Reply with the single word OK."); }
                catch (OwnKey.Refusal e) { wrong = why(e.code); }
                catch (Exception e) { wrong = why(""); }
                final String problem = wrong;
                app.runOnUiThread(() -> {
                    if (problem.isEmpty()) keep(app, k);
                    if (app.isFinishing() || app.isDestroyed()) return;
                    menuNote.setText(note());
                    if (!problem.isEmpty()) { v.setEnabled(true); say.setText(problem); return; }
                    app.toast(T.t("Ключът работи. Обявите чете ") + k.model);
                    if (box.isShowing()) { box.dismiss(); open(app, menuNote); }   // now with the choice of a model and its price
                });
            }).start();
        });
    }

    private static int place(String id) { for (int i = 0; i < OwnKey.SERVICES.length; i++) if (OwnKey.SERVICES[i].id.equals(id)) return i; return 0; }

    static String why(String code) {
        switch (code) {
            case "bad_key": return T.t("Услугата не прие този ключ. Провери дали е копиран целият и дали е избрана вярната услуга.");
            case "no_credit": return T.t("По този ключ няма кредит. Зареди го при услугата.");
            case "too_fast": return T.t("Лимитът на този ключ е стигнат. Опитай пак по-късно.");
            case "bad_address": return T.t("Адресът трябва да започва с https://");
            case "no_models": return T.t("Няма подходящ модел за този ключ.");
            default: return T.t("Услугата не отговори. Ключът не е запазен, опитай пак след минута.");
        }
    }
}
