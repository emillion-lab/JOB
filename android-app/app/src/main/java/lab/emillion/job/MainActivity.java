package lab.emillion.job;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.ArrayAdapter;
import android.widget.TextView;
import android.widget.Toast;
import java.net.URLEncoder;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * JOB's mobile companion. ▶ starts the live agent (see Agent); the older list crawl
 * stays in the panel. The JOB repository owns source ingestion and publication.
 */
public class MainActivity extends Activity implements Agent.Host {
    private static final String JOB_HOME = "https://emillion-lab.github.io/JOB/";
    private static final String SAMPLE_LIST = JOB_HOME + "smoke-list.html";   // our own sample page: the emulator practises the reading on it
    private static final int MAX_URLS = 250;
    private static final int MIN_INTERVAL_MS = 4000;
    private static final String REPORT_STORAGE = "site_report_v1";
    // Not an exhaustive list. These job marketplaces are manual-only in this prototype.
    private static final Set<String> MANUAL_ONLY_HOSTS = new HashSet<>(Arrays.asList(
        "linkedin.com", "indeed.com", "glassdoor.com", "stepstone.de", "xing.com",
        "google.com", "google.bg", "bing.com", "jobs.ch", "jobup.ch", "jobscout24.ch", "monster.com", "monster.ch",
        "wellfound.com", "glassdoor.de", "glassdoor.ch", "indeed.ch", "swissdevjobs.ch"
    ));

    private final Handler handler = new Handler(Looper.getMainLooper());
    private LinearLayout root;
    private LinearLayout panel;
    private Button panelToggle;
    private Button agentButton;
    private Agent agent;
    private Found quick;
    private Button quickButton, speedButton;
    private String shownPage = "";
    private boolean pausedByBackground;
    private boolean fromResults, onResults;
    private Button judgeButton, barStop;
    private ScreenReader reader;
    private TextView profileNote, desktopNote;
    private boolean desktopView;
    private String mobileAgent = "", sharedAddress;
    private static final String MARK_URL = "https://job.local/mark";
    static final String PROFILES = "agent_profiles_v1";
    private static final String PROFILE_NOW = "agent_profile_now_v1";
    private static final String RESULTS_URL = "https://job.local/results";
    private EditText urlsInput;
    private WebView browser;
    private TextView status;
    private TextView delayLabel;
    private Spinner mode;
    private Button readButton, nextButton, resumeButton, stopButton, reportButton;
    private Button skipButton;
    private EditText searchInput;
    private final ArrayList<String> queue = new ArrayList<>();
    private final ArrayList<SiteResult> siteResults = new ArrayList<>();
    private final Set<String> deniedHosts = new HashSet<>();
    private int queueIndex = 0;
    private int intervalMs = 4000;
    private boolean running = false;
    private boolean fullSpeedSession = false;
    private boolean reviewingHA = false;
    private int currentReviewIndex = -1;
    private boolean captchaPaused = false;
    private boolean sourceDenied = false;
    private boolean waitingHuman = false;
    private boolean readInProgress = false;
    private boolean pageHandled = false;
    private long navigationGeneration = 0;
    private int collected = 0;
    private Runnable pending;
    private String activePage = "";

    private static class SiteResult {
        String url, status, reason;
        int scrollY;
        SiteResult(String url) {
            this.url = url;
            this.status = "ОЧАКВА";
            this.reason = "";
        }
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        T.load(this);
        agent = new Agent(this);
        quick = new Found(this);
        reader = new ScreenReader(this);
        buildInterface();
        configureBrowser();
        loadReport();
        handleShare(getIntent());
        updateButtons();
        if (sharedAddress != null || fromNotification(getIntent())) return;
        if (quick.any()) quick.show(""); else if (agent.results().length() > 0) showResults(""); else browser.loadUrl(JOB_HOME);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        profileScreens.picked(request, result == RESULT_OK && data != null ? data.getData() : null);
    }

    void desktop(boolean on) {
        desktopView = on;
        ProfileScreens.desktop(browser.getSettings(), mobileAgent, on);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (!fromNotification(intent)) handleShare(intent);
    }

    private boolean fromNotification(Intent intent) {
        String id = intent == null ? null : intent.getStringExtra(DailyCheck.PROFILE);
        if (id == null || busy()) return false;
        for (Profile p : profiles()) if (p.id.equals(id)) { saveProfiles(profiles(), id); quick.show(""); return true; }
        return false;
    }

    private TextView text(String message, int size, int color) {
        TextView result = new TextView(this);
        result.setText(message);
        result.setTextSize(size);
        result.setTextColor(color);
        result.setPadding(dp(10), dp(6), dp(10), dp(6));
        return result;
    }

    int dp(int v) { return Math.round(getResources().getDisplayMetrics().density * v); }

    private Button button(String caption, LinearLayout parent) { return Look.small(parent, caption); }

    private LinearLayout row() {
        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        panel.addView(line, new LinearLayout.LayoutParams(-1, -2));
        return line;
    }

    private void buildInterface() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(10, 21, 33));
        setContentView(root);
        // Android 15 draws apps edge-to-edge: keep the bar below the status bar
        // and the browser above the navigation bar.
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });

        // What is happening now, and below it the four things a person does. Each button says its name.
        status = text(T.t("⚡ Търси: всички сайтове наведнъж, 2–4 минути. ▶ Агент: ИИ чете сайт по сайт пред теб."), 13, Color.WHITE);
        status.setPadding(dp(12), dp(6), dp(12), dp(2));
        status.setLines(2);   // always two, so the page below does not jump
        status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        status.setOnClickListener(v -> toast(status.getText().toString()));
        root.addView(status, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setPadding(dp(3), 0, dp(3), dp(3));
        root.addView(bar, new LinearLayout.LayoutParams(-1, -2));
        quickButton = Look.bar(bar, true);
        Look.caption(quickButton, "⚡", T.t("Търси"));
        quickButton.setContentDescription(T.t("Търси навсякъде"));
        quickButton.setOnClickListener(v -> { setPanel(false); quick.start(); });
        speedButton = Look.bar(bar, false);   // instead of ⚡ while the agent works
        speedButton.setContentDescription(T.t("Скорост"));
        speedButton.setOnClickListener(v -> toast(agent.nextSpeed()));
        speedButton.setVisibility(View.GONE);
        Button results = Look.bar(bar, false);
        Look.caption(results, "≡", T.t("Резултати"));
        results.setContentDescription(T.t("Резултати"));
        results.setOnClickListener(v -> askForResults());
        agentButton = Look.bar(bar, false);
        Look.caption(agentButton, "▶", T.t("Агент"));
        agentButton.setContentDescription(T.t("Старт на ИИ агента"));
        agentButton.setOnClickListener(v -> toggleAgent());
        barStop = Look.bar(bar, false);   // only while something runs
        Look.caption(barStop, "■", T.t("Стоп"));
        barStop.setContentDescription(T.t("Стоп"));
        barStop.setOnClickListener(v -> stop(T.t("Спряно от теб.")));
        panelToggle = Look.bar(bar, false);
        panelToggle.setContentDescription(T.t("Панел"));
        panelToggle.setOnClickListener(v -> setPanel(panel.getVisibility() != View.VISIBLE));

        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        ScrollView panelScroll = new ScrollView(this);
        panelScroll.addView(panel);
        // Capped height: even open, the panel never hides the whole browser.
        root.addView(panelScroll, new LinearLayout.LayoutParams(-1, -2));
        panelScroll.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            int cap = (int) (getResources().getDisplayMetrics().heightPixels * 0.72);
            ViewGroup.LayoutParams lp = panelScroll.getLayoutParams();
            if (panelScroll.getHeight() > cap && lp.height != cap) { lp.height = cap; panelScroll.setLayoutParams(lp); }
        });

        profileNote = Look.item(panel, T.t("Профили"), "", v -> profileScreens.list());
        Look.item(panel, T.t("Моето CV"), T.t("Файлът, който се предлага, когато сайт поиска CV"), v -> profileScreens.chooseCv());
        final TextView[] aiNote = new TextView[1];
        aiNote[0] = Look.item(panel, T.t("Моят ИИ"), OwnKeyScreen.note(), v -> OwnKeyScreen.open(this, aiNote[0]));
        Look.item(panel, T.t("LinkedIn и други"), T.t("Сайтове, които отваряш ти, а ИИ оценява обявата"), v -> profileScreens.manualSites());
        Look.item(panel, T.t("Оцени отворената обява"), T.t("ИИ чете страницата на екрана и казва дали ти пасва"), v -> { setPanel(false); agent.readCurrent(); });
        Look.item(panel, T.t("Добави този сайт"), T.t("Агентът ще обикаля и отворената сега страница"), v -> profileScreens.addOpenSite());
        Look.item(panel, T.t("Провери сайтовете"), T.t("Кои сайтове на агента работят в момента"), v -> {
            if (busy()) { toast(T.t("Първо спри търсенето със ■ Стоп.")); return; }
            setPanel(false);
            judgeButton.setVisibility(View.GONE);
            reader.hide();
            agent.checkSites();
        });
        Look.item(panel, "Workday", T.t("Агентът обикаля само кариерните страници на фирмите в Workday"), v -> {
            if (busy()) { toast(T.t("Първо спри търсенето със ■ Стоп.")); return; }
            openAgent(() -> agent.startWorkday());
        });
        desktopNote = Look.item(panel, T.t("Настолен изглед"), "", v -> {
            if (agent.active()) { toast(T.t("Първо спри агента със ■ Стоп.")); return; }
            desktop(!desktopView);
            toast(desktopView ? T.t("Настолен изглед") : T.t("Мобилен изглед"));
            setPanel(false);
            if (!onResults) browser.reload();
        });

        Look.item(panel, "Език / Language", T.english() ? "English. Натисни за български" : "Български. Tap for English", v -> {
            if (busy()) { toast(T.t("Първо спри търсенето със ■ Стоп.")); return; }
            new AlertDialog.Builder(this).setTitle("Език / Language").setItems(new String[]{"Български", "English"}, (d, i) -> {
                T.choose(this, i == 1);
                recreate();
            }).show();
        });

        int old = panel.getChildCount();   // everything below is the earlier hand-driven crawl: folded away
        urlsInput = new EditText(this);
        urlsInput.setTextColor(Color.WHITE);
        urlsInput.setHintTextColor(Color.LTGRAY);
        urlsInput.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(55,235,167)));
        urlsInput.setHint(T.t("До 250 HTTPS адреса (работодатели, ATS, кариерни сайтове), всеки на нов ред"));
        urlsInput.setSingleLine(false);
        urlsInput.setMinLines(1);
        urlsInput.setMaxLines(3);
        urlsInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        urlsInput.setTextSize(14);
        panel.addView(urlsInput, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout sourceRow = row();
        button(T.t("Отвори таблото JOB"), sourceRow).setOnClickListener(v -> openManual(JOB_HOME));
        button(T.t("Отвори адреса"), sourceRow).setOnClickListener(v -> openFromField());
        LinearLayout savedRow = row();
        button(T.t("Запазени"), savedRow).setOnClickListener(v -> saved.show());
        button(T.t("Сподели запазените"), savedRow).setOnClickListener(v -> saved.share());

        searchInput = new EditText(this);
        searchInput.setSingleLine(true);
        searchInput.setTextSize(14);
        searchInput.setTextColor(Color.WHITE);
        searchInput.setHintTextColor(Color.LTGRAY);
        searchInput.setHint(T.t("Google: позиция, фирма, държава или site:работодател.com"));
        searchInput.setText("\"service delivery manager\" OR \"IT operations\" remote Europe");
        panel.addView(searchInput, new LinearLayout.LayoutParams(-1, dp(43)));
        LinearLayout discovery = row();
        button(T.t("Търси в Google"), discovery).setOnClickListener(v -> searchEngine("google"));
        button(T.t("Търси в Bing"), discovery).setOnClickListener(v -> searchEngine("bing"));
        LinearLayout listRow = row();
        button(T.t("Добави страницата в списъка"), listRow).setOnClickListener(v -> addCurrentUrl());
        button(T.t("Избери работодатели"), listRow).setOnClickListener(v -> profileScreens.employers(urlsInput, MAX_URLS));

        mode = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item,
            new String[]{T.t("Автоматично, една след друга"), T.t("Под твой контрол")});
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        mode.setAdapter(adapter);
        mode.setBackgroundColor(Color.rgb(220, 236, 242));
        panel.addView(mode, new LinearLayout.LayoutParams(-1, dp(42)));

        delayLabel = text(T.t("Пауза между разрешени страници: 4 секунди"), 12, Color.WHITE);
        panel.addView(delayLabel);
        SeekBar delay = new SeekBar(this);
        delay.setMax(26);
        delay.setProgress(0);
        delay.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                intervalMs = (progress + 4) * 1000;
                delayLabel.setText(T.t("Пауза между разрешени страници: ") + (progress + 4) + T.t(" секунди"));
            }
            public void onStartTrackingTouch(SeekBar bar) { }
            public void onStopTrackingTouch(SeekBar bar) { }
        });
        panel.addView(delay, new LinearLayout.LayoutParams(-1, dp(35)));

        LinearLayout actions = row();
        button(T.t("▶ Обходи списъка"), actions).setOnClickListener(v -> begin());
        stopButton = button(T.t("■ Стоп"), actions);
        stopButton.setOnClickListener(v -> stop(T.t("Спряно от теб.")));
        LinearLayout pageRow = row();
        readButton = button(T.t("Прочети"), pageRow);
        readButton.setOnClickListener(v -> inspect(false, false));
        nextButton = button(T.t("Следваща"), pageRow);
        nextButton.setOnClickListener(v -> nextByUser());

        LinearLayout controls = row();
        resumeButton = button(T.t("Продължи след проверка"), controls);
        resumeButton.setOnClickListener(v -> resumeAfterCaptcha());
        skipButton = button(T.t("Пропусни сайта"), controls);
        skipButton.setOnClickListener(v -> skipDeniedSource());
        LinearLayout reportRow = row();
        reportButton = button(T.t("Отчет и отложени сайтове"), reportRow);
        reportButton.setOnClickListener(v -> showReport());

        for (int i = old; i < panel.getChildCount(); i++) panel.getChildAt(i).setVisibility(View.GONE);
        Look.item(panel, T.t("Стари ръчни инструменти"), T.t("Списък с адреси, Google, отчет. За ⚡ и ▶ не ти трябват"), v -> {
            int show = urlsInput.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE;
            for (int i = old + 1; i < panel.getChildCount(); i++) panel.getChildAt(i).setVisibility(show);
            ViewGroup.LayoutParams lp = panelScroll.getLayoutParams();
            lp.height = -2;   // measured anew, then capped again if needed
            panelScroll.setLayoutParams(lp);
        });
        View fold = panel.getChildAt(panel.getChildCount() - 1);
        panel.removeView(fold);
        panel.addView(fold, old);

        browser = new WebView(this);
        root.addView(browser, new LinearLayout.LayoutParams(-1, 0, 1));
        // Only on sites the agent must not walk (LinkedIn, Indeed…): the person browses, one tap reads the open page.
        judgeButton = Look.wide(this, T.t("ИИ: оцени тази обява"));
        judgeButton.setOnClickListener(v -> agent.readCurrent());
        judgeButton.setVisibility(View.GONE);
        root.addView(judgeButton, new LinearLayout.LayoutParams(-1, -2));
        reader.button(root);
        setPanel(false);
    }

    void setPanel(boolean show) {
        ((View) panel.getParent()).setVisibility(show ? View.VISIBLE : View.GONE);
        panel.setVisibility(show ? View.VISIBLE : View.GONE);
        Look.caption(panelToggle, show ? "✕" : "☰", show ? T.t("Затвори") : T.t("Меню"));
        if (!show) return;
        profileNote.setText(T.t("Търся за: ") + profile().name + T.t(". Смени или промени думи, места, езици"));
        desktopNote.setText(desktopView ? T.t("Включен. Натисни за мобилен изглед") : T.t("Изключен. Помага, ако сайт не се отваря добре"));
    }

    private void configureBrowser() {
        WebSettings settings = browser.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setSupportMultipleWindows(false);
        CookieManager.getInstance().setAcceptThirdPartyCookies(browser, false);
        if (Build.VERSION.SDK_INT >= 26) settings.setSafeBrowsingEnabled(true);
        mobileAgent = settings.getUserAgentString();
        browser.setWebChromeClient(new WebChromeClient() {
            // A site asks for a file only after the person tapped its upload button; the agent never does.
            @Override public boolean onShowFileChooser(WebView view, android.webkit.ValueCallback<Uri[]> answer, FileChooserParams params) {
                if (agent.active() && !agent.paused()) return false;
                profileScreens.offerCv(answer);
                return true;
            }
        });
        browser.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String target = request.getUrl().toString();
                if (onResults && target.startsWith(MARK_URL)) {
                    agent.mark(request.getUrl().getQueryParameter("u"), request.getUrl().getQueryParameter("m"));
                    showResults("");
                    return true;
                }
                if (onResults && quick.action(request.getUrl())) return true;
                if (!isHttps(target)) {
                    if (!"about".equals(request.getUrl().getScheme())) setStatus(T.t("Сайтът иска да отвори друго приложение. Оставам в браузъра."));
                    return true;
                }
                onResults = false;
                if (agent.active()) return agent.blocks(target, request.isRedirect());
                // During automated batches, page links may lead off the authorized site.
                if (running && !sameHost(activePage, target)) {
                    pauseForHuman(T.t("Пренасочване към друг домейн. Спри или прегледай ръчно."));
                    return true;
                }
                return false;
            }

            // Also fires when a page such as LinkedIn changes its address without loading anew.
            @Override public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
                boolean judge = !agent.active() && !running && !onResults && isHttps(url) && !url.startsWith("https://job.local/") && (!url.startsWith(JOB_HOME) || url.equals(SAMPLE_LIST));
                boolean list = judge && (hostOf(url).equals("linkedin.com") || hostOf(url).endsWith(".linkedin.com") || url.equals(SAMPLE_LIST));
                if (list) reader.show(); else reader.hide();
                judge(judge && !reader.on());
            }

            @Override public void onPageFinished(WebView view, String url) {
                if (reviewingHA) {
                    if (currentReviewIndex >= 0 && currentReviewIndex < siteResults.size()) {
                        int y = siteResults.get(currentReviewIndex).scrollY;
                        if (y > 0) view.postDelayed(() -> view.scrollTo(0, y), 700);
                    }
                    setStatus(T.t("Resume HA · ръчно разглеждане. Можеш да скролваш, да решиш CAPTCHA и да натиснеш „Прочети“ или „Следваща“."));
                    return;
                }
                if (!running || captchaPaused || pageHandled) return;
                if (!sameHost(activePage, url)) {
                    pauseForHuman(T.t("Пренасочване извън разрешения домейн."));
                    return;
                }
                final long generation = navigationGeneration;
                schedule(() -> {
                    if (!running || captchaPaused || pageHandled || generation != navigationGeneration) return;
                    pageHandled = true;
                    if (humanAssisted()) {
                        waitingHuman = true;
                        setStatus(T.t("Human assisted: прегледай страницата и натисни „Прочети“ или „Следваща“. CAPTCHA решаваш ръчно."));
                        // Check for CAPTCHA without reading/saving non-authorized content.
                        checkCaptchaOnly();
                    } else inspect(true, false);
                    updateButtons();
                }, 1700);
            }

            // Android kills the whole app when the page's process dies and nobody answers this call.
            @Override public boolean onRenderProcessGone(WebView view, android.webkit.RenderProcessGoneDetail detail) {
                android.util.Log.w("JOBAgent", "page process gone, crashed=" + detail.didCrash());
                if (view != browser) return true;
                root.removeView(browser);
                browser.destroy();
                browser = new WebView(MainActivity.this);
                root.addView(browser, root.indexOfChild(judgeButton), new LinearLayout.LayoutParams(-1, 0, 1));
                configureBrowser();
                if (agent.active()) agent.browserReplaced();
                else stop(T.t("Страницата се срина. Браузърът е рестартиран."));
                return true;
            }

            @Override public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse response) {
                if (request.isForMainFrame() && agent.active()) { agent.httpError(response.getStatusCode()); return; }
                if (request.isForMainFrame() && running && sameHost(activePage, request.getUrl().toString())) {
                    int code = response.getStatusCode();
                    if (code == 403 || code == 429) {
                        deferCurrentSource("HTTP " + code + T.t(" — source отказва достъп"));
                    }
                } else if (request.isForMainFrame() && !running) {
                    setStatus(request.getUrl().getHost() + T.t(" отговори с грешка ") + response.getStatusCode() + T.t(". Опитай ☰ Меню → Настолен изглед."));
                }
            }

            @Override public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame() && agent.active()) { agent.loadError(); return; }
                if (request.isForMainFrame() && running && sameHost(activePage, request.getUrl().toString())) {
                    deferCurrentSource(T.t("Грешка при зареждането на source"));
                } else if (request.isForMainFrame() && !running) {
                    setStatus(T.t("Страницата не се отвори: ") + error.getDescription());
                }
            }
        });
    }

    private void setStatus(String message) { status.setText(message); }
    void judge(boolean show) { judgeButton.setVisibility(show ? View.VISIBLE : View.GONE); }
    Found quick() { return quick; }

    private boolean humanAssisted() { return mode.getSelectedItemPosition() == 1; }

    boolean isHttps(String candidate) {
        try {
            // Not java.net.URI: it rejects real redirects with characters such as | or {}.
            Uri url = Uri.parse(candidate.trim());
            return "https".equalsIgnoreCase(url.getScheme()) && url.getHost() != null
                && url.getUserInfo() == null && url.getHost().indexOf('.') > 0;
        } catch (Exception ignored) { return false; }
    }

    private boolean sameHost(String from, String to) {
        try { return new URI(from).getHost().equalsIgnoreCase(new URI(to).getHost()); }
        catch (Exception ignored) { return false; }
    }

    private String hostOf(String url) {
        try { return new URI(url).getHost().toLowerCase(Locale.ROOT); }
        catch (Exception ignored) { return ""; }
    }

    boolean manualOnlyHost(String candidate) {
        try {
            String host = Uri.parse(candidate).getHost().toLowerCase(Locale.ROOT);
            for (String restricted : MANUAL_ONLY_HOSTS) {
                if (host.equals(restricted) || host.endsWith("." + restricted)) return true;
            }
        } catch (Exception ignored) { return true; }
        return false;
    }

    private void openFromField() {
        String[] parts = urlsInput.getText().toString().trim().split("[\\s,;]+");
        if (parts.length < 1 || !isHttps(parts[0])) {
            toast(T.t("Въведи валиден HTTPS адрес.")); return;
        }
        openManual(parts[0]);
    }

    void openManual(String url) {
        fromResults = onResults = false;
        stop(T.t("Ръчно разглеждане."));
        browser.loadUrl(url);
        urlsInput.setText(url);
    }

    private void begin() {
        if (running) { toast(T.t("Сканирането вече работи.")); return; }
        if (agent.active()) { toast(T.t("Първо спри ИИ агента с ■.")); return; }
        String raw = urlsInput.getText().toString();
        String[] candidates = raw.trim().split("[\\s,;]+");
        ArrayList<String> checked = new ArrayList<>();
        for (String input : candidates) {
            if (!isHttps(input)) { toast(T.t("Списъкът съдържа невалиден HTTPS адрес.")); return; }
            if (!checked.contains(input)) checked.add(input);
        }
        if (checked.isEmpty() || checked.size() > MAX_URLS) {
            toast(T.t("Въведи между 1 и ") + MAX_URLS + T.t(" адреса.")); return;
        }
        final boolean assisted = humanAssisted();
        new AlertDialog.Builder(this)
            .setTitle(assisted ? "Human assisted" : "Full speed")
            .setMessage(T.t("Потвърди, че имаш разрешение за обхождане на тези ") + checked.size() +
                T.t(" адреса. Няма да се заобикалят ограничения, CAPTCHA или откази за достъп. ") +
                (assisted ? T.t("Всяка стъпка чака твоето действие.") :
                 T.t("Автоматично се чете само позволеното съдържание с минимум 4 сек. между адресите.")))
            .setNegativeButton(T.t("Отказ"), (d, w) -> { })
            .setPositiveButton(T.t("Имам разрешение"), (d, w) -> {
                queue.clear(); queue.addAll(checked);
                siteResults.clear();
                for (String url : checked) siteResults.add(new SiteResult(url));
                saveReport();
                queueIndex = 0; collected = 0; running = true;
                setPanel(false);
                getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                deniedHosts.clear();
                fullSpeedSession = !assisted;
                reviewingHA = false;
                currentReviewIndex = -1;
                captchaPaused = false; sourceDenied = false; waitingHuman = false;
                mode.setEnabled(false);
                openNext();
            }).show();
    }

    private void openNext() {
        cancelPending();
        if (!running || captchaPaused) return;
        // A denied source is not retried during this run, even if multiple URLs were queued.
        while (queueIndex < queue.size() && deniedHosts.contains(hostOf(queue.get(queueIndex)))) {
            SiteResult skipped = siteResults.get(queueIndex);
            skipped.status = "ОТЛОЖЕН ЗА HA";
            skipped.reason = T.t("Source вече е отказал автоматичен достъп");
            queueIndex++;
            saveReport();
        }
        if (queueIndex >= queue.size()) {
            finishBatch();
            return;
        }
        if (fullSpeedSession && manualOnlyHost(queue.get(queueIndex))) {
            activePage = queue.get(queueIndex++);
            deferCurrentSource(T.t("Платформата е само за ръчно посещение"), false);
            return;
        }
        pageHandled = false;
        sourceDenied = false;
        waitingHuman = false;
        navigationGeneration++;
        activePage = queue.get(queueIndex++);
        setStatus((humanAssisted() ? "Human assisted" : "Full speed") +
            T.t(" · отварям ") + queueIndex + "/" + queue.size() + ": " + activePage);
        updateButtons();
        browser.loadUrl(activePage);
        // The timeout never retries a failing site.
        final long generation = navigationGeneration;
        schedule(() -> {
            if (running && generation == navigationGeneration && !pageHandled && !captchaPaused) {
                pauseForHuman(T.t("Страницата зарежда твърде дълго. Провери я или спри."));
            }
        }, 25000);
    }

    private void nextByUser() {
        if (reviewingHA) { reviewNext(); return; }
        if (!running) return;
        if (captchaPaused) { toast(T.t("Първо реши проверката на екрана и натисни „Продължи“.")); return; }
        if (!humanAssisted()) { toast(T.t("В Full speed преминаването е автоматично.")); return; }
        openNext();
    }

    private void updateButtons() {
        if (readButton == null) return;
        Look.enable(readButton, !readInProgress && (!running || (!captchaPaused && !sourceDenied)));
        Look.enable(nextButton, reviewingHA || (running && humanAssisted() && !captchaPaused));
        Look.enable(resumeButton, running && captchaPaused && !sourceDenied);
        Look.enable(skipButton, running && captchaPaused);
        Look.enable(reportButton, !siteResults.isEmpty());
        Look.enable(stopButton, running || agent.active());
        barStop.setVisibility(busy() ? View.VISIBLE : View.GONE);
    }

    private void schedule(Runnable action, long delayMs) {
        cancelPending();
        pending = action;
        handler.postDelayed(action, delayMs);
    }

    private void cancelPending() {
        if (pending != null) handler.removeCallbacks(pending);
        pending = null;
    }

    private void stop(String why) {
        if (running) {
            SiteResult interrupted = resultFor(activePage);
            if (interrupted != null && "ОЧАКВА".equals(interrupted.status)) {
                interrupted.status = "ОТЛОЖЕН ЗА HA";
                interrupted.reason = T.t("Ръчно прекъсване на обхода");
            }
        }
        running = false;
        getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        reviewingHA = false;
        captchaPaused = false;
        sourceDenied = false;
        waitingHuman = false;
        readInProgress = false;
        navigationGeneration++;
        cancelPending();
        if (mode != null) mode.setEnabled(true);
        if (quick != null) quick.stop();
        if (agent.active()) agent.stop(why);
        else if (status != null) setStatus(why);
        saveReport();
        updateButtons();
    }

    private void pauseForHuman(String why) {
        if (!running || captchaPaused) return;
        if (fullSpeedSession) {
            deferCurrentSource(why);
            return;
        }
        cancelPending();
        captchaPaused = true;
        waitingHuman = true;
        mode.setSelection(1);
        setStatus(T.t("Full speed → HA (Human Assisted) · Автоматизацията на този source е спряна: ") + why +
            T.t(" Изчаква човешка намеса. Можеш да работиш ръчно в браузъра."));
        updateButtons();
        new AlertDialog.Builder(this).setTitle(T.t("Нужна е човешка намеса"))
            .setMessage(why + T.t(" Преминахме към Human assisted. ") +
                T.t("При CAPTCHA я реши сам и натисни „Продължи“. ") +
                T.t("При отказ от сайта не опитваме отново автоматично: избери „Пропусни source“ или „Стоп“."))
            .setPositiveButton(T.t("Разбрах"), (d, w) -> { }).show();
    }

    private void deferCurrentSource(String reason) {
        deferCurrentSource(reason, true);
    }

    private void deferCurrentSource(String reason, boolean visited) {
        if (!running) return;
        if (!fullSpeedSession) {
            // A manually assisted run pauses on the current site, as before.
            if (captchaPaused) return;
            captchaPaused = true;
            mode.setSelection(1);
            setStatus(T.t("HA · Изчаквам човешка намеса: ") + reason);
            updateButtons();
            return;
        }
        String host = hostOf(activePage);
        if (reason.contains("HTTP 403") || reason.contains("HTTP 429")) deniedHosts.add(host);
        SiteResult result = resultFor(activePage);
        if (result == null || !"ОЧАКВА".equals(result.status)) return;
        result.status = "ОТЛОЖЕН ЗА HA";
        result.reason = reason;
        result.scrollY = visited ? browser.getScrollY() : 0;
        readInProgress = false;
        saveReport();
        navigationGeneration++; // invalidate every late page and JS callback
        pageHandled = true;
        cancelPending();
        setStatus(T.t("Full speed → HA (отложено) · ") + host + " : " + reason +
            T.t(". Пропускам го; в края можеш да избереш Resume HA от отчета."));
        updateButtons();
        schedule(this::openNext, intervalMs);
    }

    private SiteResult resultFor(String url) {
        for (SiteResult result : siteResults) if (result.url.equals(url)) return result;
        return null;
    }

    private void markCompleteCurrent() {
        SiteResult result = resultFor(activePage);
        if (result != null && "ОЧАКВА".equals(result.status)) {
            result.status = "ГОТОВО";
            result.reason = T.t("Проверено без отчетена грешка");
            saveReport();
        }
    }

    private void saveReport() {
        if (siteResults.isEmpty()) return;
        JSONArray all = new JSONArray();
        for (SiteResult item : siteResults) {
            JSONObject obj = new JSONObject();
            try {
                obj.put("url", item.url);
                obj.put("status", item.status);
                obj.put("reason", item.reason);
                obj.put("scrollY", item.scrollY);
                all.put(obj);
            } catch (JSONException ignored) { }
        }
        getPreferences(MODE_PRIVATE).edit().putString(REPORT_STORAGE, all.toString()).apply();
    }

    private void loadReport() {
        String encoded = getPreferences(MODE_PRIVATE).getString(REPORT_STORAGE, "[]");
        try {
            JSONArray saved = new JSONArray(encoded);
            siteResults.clear();
            for (int i = 0; i < Math.min(saved.length(), MAX_URLS); i++) {
                JSONObject entry = saved.optJSONObject(i);
                if (entry == null || !isHttps(entry.optString("url"))) continue;
                SiteResult item = new SiteResult(entry.getString("url"));
                item.status = entry.optString("status", "ОТЛОЖЕН ЗА HA");
                item.reason = entry.optString("reason", "");
                item.scrollY = entry.optInt("scrollY", 0);
                if ("ОЧАКВА".equals(item.status) || "HA · В ПРОЦЕС".equals(item.status)) {
                    item.status = "ОТЛОЖЕН ЗА HA";
                    item.reason = T.t("Прекъсната предишна сесия · ") + item.reason;
                }
                siteResults.add(item);
            }
        } catch (JSONException ignored) { siteResults.clear(); }
    }

    private void finishBatch() {
        running = false;
        captchaPaused = false;
        navigationGeneration++;
        cancelPending();
        mode.setEnabled(true);
        mode.setSelection(1);
        setStatus(T.t("Автоматичният обход приключи. ") + collected + T.t(" записа. Отвори отчета и обработи отложените сайтове последователно в Resume HA."));
        saveReport();
        updateButtons();
        showReport();
    }

    private void searchEngine(String engine) {
        String query = searchInput.getText().toString().trim();
        if (query.isEmpty()) { toast(T.t("Въведи думи за търсене.")); return; }
        if (running) { toast(T.t("Спри текущия обход, преди да търсиш ръчно.")); return; }
        try {
            String q = URLEncoder.encode(query, "UTF-8");
            // This opens a real search result page for human browsing. No automatic SERP scraping.
            openManual(engine.equals("bing") ? "https://www.bing.com/search?q=" + q
                : "https://www.google.com/search?q=" + q);
            setStatus(engine.equals("bing") ? T.t("Bing: прегледай резултатите ръчно и добави подходящия линк.")
                : T.t("Google: прегледай резултатите ръчно и добави директния линк на работодателя."));
        } catch (Exception e) { toast(T.t("Неуспешна заявка за търсене.")); }
    }

    private void addCurrentUrl() {
        String url = browser.getUrl();
        if (!isHttps(url)) { toast(T.t("Няма валидна HTTPS страница.")); return; }
        String previous = urlsInput.getText().toString().trim();
        if (Arrays.asList(previous.split("[\\s,;]+")).contains(url)) {
            toast(T.t("Адресът вече е в списъка.")); return;
        }
        if (previous.split("[\\s,;]+").length >= MAX_URLS) {
            toast(T.t("Достигнати са ") + MAX_URLS + T.t(" адреса.")); return;
        }
        urlsInput.setText(previous.isEmpty() ? url : previous + "\n" + url);
        setStatus(T.t("Добавен адрес. Защитените платформи се разглеждат само в HA."));
    }

    private void showReport() {
        if (siteResults.isEmpty()) { toast(T.t("Няма текущ отчет.")); return; }
        int deferred = 0;
        StringBuilder report = new StringBuilder();
        for (int i = 0; i < siteResults.size(); i++) {
            SiteResult item = siteResults.get(i);
            if (item.status.startsWith("ОТЛОЖЕН") || item.status.startsWith("HA")) deferred++;
            report.append(i + 1).append(". ").append(T.t(item.status)).append("\n")
                .append(item.url).append("\n").append(item.reason).append("\n\n");
        }
        final int deferredCount = deferred;
        // Scrollable report even if hundreds of employer sites were submitted.
        ScrollView scroll = new ScrollView(this);
        TextView content = text(report.toString(), 12, Color.DKGRAY);
        scroll.addView(content);
        new AlertDialog.Builder(this).setTitle(T.t("JOB отчет · ") + siteResults.size() + T.t(" сайта · ") + deferredCount + T.t(" за HA"))
            .setView(scroll)
            .setPositiveButton(T.t("Resume HA · последователно"), (dialog, which) -> resumeQueue())
            .setNeutralButton(T.t("Избери сайт"), (dialog, which) -> showSitePicker())
            .setNegativeButton(T.t("Затвори"), (dialog, which) -> { }).show();
    }

    private void showSitePicker() {
        ArrayList<Integer> indices = new ArrayList<>();
        ArrayList<String> choices = new ArrayList<>();
        for (int i = 0; i < siteResults.size(); i++) {
            SiteResult item = siteResults.get(i);
            if (!item.status.startsWith("ОТЛОЖЕН") && !item.status.startsWith("HA")) continue;
            indices.add(i);
            choices.add(item.url + " · " + item.reason);
        }
        if (indices.isEmpty()) { toast(T.t("Няма отложени сайтове.")); return; }
        new AlertDialog.Builder(this).setTitle(T.t("Resume HA за сайт"))
            .setItems(choices.toArray(new String[0]), (dialog, which) -> startReview(indices.get(which)))
            .setNegativeButton(T.t("Отказ"), (dialog, which) -> { }).show();
    }

    private void resumeQueue() {
        for (int i = 0; i < siteResults.size(); i++) {
            if (siteResults.get(i).status.startsWith("ОТЛОЖЕН")) {
                startReview(i);
                return;
            }
        }
        toast(T.t("Всички отложени сайтове са обработени."));
    }

    private void startReview(int index) {
        if (running) { toast(T.t("Спри активния обход преди Resume HA.")); return; }
        if (reviewingHA && currentReviewIndex >= 0 && currentReviewIndex < siteResults.size()) {
            SiteResult old = siteResults.get(currentReviewIndex);
            old.scrollY = browser.getScrollY();
            old.status = "ОТЛОЖЕН ЗА HA";
            saveReport();
        }
        reviewingHA = true;
        currentReviewIndex = index;
        mode.setSelection(1);
        final SiteResult item = siteResults.get(index);
        item.status = "HA · В ПРОЦЕС";
        saveReport();
        setStatus("Resume HA " + (index + 1) + "/" + siteResults.size() + " · " + item.reason +
            T.t(". Ръчен преглед. Няма автоматичен опит за извличане или преодоляване на блокировки."));
        // Explicit user action only, never an automated retry of a blocked source.
        browser.loadUrl(item.url);
        updateButtons();
    }

    private void reviewNext() {
        if (!reviewingHA) return;
        if (currentReviewIndex >= 0 && currentReviewIndex < siteResults.size()) {
            SiteResult done = siteResults.get(currentReviewIndex);
            done.status = "HA · РЪЧНО ПРЕГЛЕДАН";
            done.reason = T.t("Потвърдено от потребителя; без гаранция, че е налична обява");
            saveReport();
        }
        reviewingHA = false;
        currentReviewIndex = -1;
        updateButtons();
        resumeQueue();
        if (!reviewingHA) showReport();
    }

    private void markReviewUnresolved(String reason) {
        if (!reviewingHA || currentReviewIndex < 0) return;
        SiteResult failed = siteResults.get(currentReviewIndex);
        failed.status = "HA · НЕДОСТЪПЕН";
        failed.reason = reason;
        saveReport();
        reviewingHA = false;
        currentReviewIndex = -1;
        updateButtons();
        resumeQueue();
        if (!reviewingHA) showReport();
    }

    private void markReviewDone() {
        if (!reviewingHA || currentReviewIndex < 0) return;
        SiteResult item = siteResults.get(currentReviewIndex);
        item.status = "HA · РЪЧНО ПРЕГЛЕДАН";
        item.reason = T.t("Ръчно приключен преглед; резултатите не са гарантирани");
        item.scrollY = browser.getScrollY();
        saveReport();
    }

    private void skipDeniedSource() {
        if (!running || !captchaPaused) return;
        cancelPending();
        captchaPaused = false;
        sourceDenied = false;
        pageHandled = true;
        // We remain in HA for any remaining sources. No automatic retry of the denied host.
        setStatus(T.t("Human assisted · Пропускам блокирания/трудния source. Продължавам по разрешения списък."));
        openNext();
    }

    private void resumeAfterCaptcha() {
        if (!running || !captchaPaused) return;
        if (sourceDenied) {
            setStatus(T.t("Отказаният source не може да бъде възобновен автоматично. Пропусни го или спри."));
            return;
        }
        setStatus(T.t("Проверявам дали ръчната проверка е приключила…"));
        checkChallenge(isChallenge -> {
            if (!running) return;
            if (isChallenge) {
                setStatus(T.t("Проверката още е активна. Продължи ръчно или спри."));
                return;
            }
            if (!sameHost(activePage, browser.getUrl())) {
                stop(T.t("Страницата се е пренасочила към друг домейн. Автоматизацията не продължава."));
                return;
            }
            captchaPaused = false;
            pageHandled = true;
            updateButtons();
            if (humanAssisted()) {
                waitingHuman = true;
                setStatus(T.t("Продължаваме в Human assisted. Натисни „Прочети“ или „Следваща“."));
            } else inspect(true, true);
        });
    }

    private interface ChallengeHandler { void done(boolean challenged); }

    // Detection only. Never solve, replay, or suppress verification challenges.
    private static final String CHALLENGE_JS =
        "(function(){var t=(document.body&&document.body.innerText||'').slice(0,4500);" +
        "return !!document.querySelector('iframe[src*=\\\"recaptcha\\\"], iframe[src*=\\\"hcaptcha\\\"]," +
        "[class*=\\\"cf-turnstile\\\"], .g-recaptcha, .h-captcha') ||" +
        "/verify you are human|complete the captcha|security check|checking your browser|" +
        "prove you are human|потвърдете, че сте човек|проверка, че сте човек/i.test(t)})()";

    private void checkChallenge(ChallengeHandler callback) {
        browser.evaluateJavascript(CHALLENGE_JS, reply -> callback.done("true".equals(reply)));
    }

    private void checkCaptchaOnly() {
        checkChallenge(challenged -> {
            if (running && challenged && !captchaPaused) pauseForHuman(T.t("Открита е CAPTCHA / проверка на достъпа."));
        });
    }

    private static final String READ_JS =
        "(function(){" +
        "var nodes=[...document.querySelectorAll('script[type=\\\"application/ld+json\\\"]')];" +
        "var all=[];function add(x){if(Array.isArray(x)){x.forEach(add);return;}" +
        "if(x&&typeof x==='object'){all.push(x);if(x['@graph'])add(x['@graph']);}}" +
        "nodes.forEach(n=>{try{add(JSON.parse(n.textContent));}catch(e){}});" +
        "var job=all.find(x=>String(x['@type']||'').toLowerCase().includes('jobposting'));" +
        "var company=job&&job.hiringOrganization;" +
        "if(typeof company==='object'&&company)company=company.name||'';" +
        "var place=job&&job.jobLocation;" +
        "if(Array.isArray(place))place=place[0];" +
        "if(place&&typeof place==='object'){place=place.address||place.name||'';}" +
        "if(place&&typeof place==='object'){place=[place.addressLocality,place.addressCountry].filter(Boolean).join(', ');}" +
        "var visible=(document.body&&document.body.innerText||'').slice(0,10000);" +
        "return JSON.stringify({url:location.href,structured:!!job," +
        "title:String((job&&job.title)||document.querySelector('h1')?.innerText||document.title||'').slice(0,200)," +
        "company:String(company||'').slice(0,140)," +
        "location:String(place||'').slice(0,140)," +
        "posted:String((job&&job.datePosted)||'').slice(0,40)," +
        "description:String((job&&job.description)||visible).replace(/<[^>]*>/g,' ').slice(0,10000)," +
        "visible:visible.slice(0,2000)});" +
        "})()";

    private void inspect(boolean automatic, boolean fromChallenge) {
        if (readInProgress || captchaPaused || (!automatic && running && !humanAssisted())) return;
        if (running && !sameHost(activePage, browser.getUrl())) {
            pauseForHuman(T.t("Доменът се е променил.")); return;
        }
        readInProgress = true;
        updateButtons();
        final long generation = navigationGeneration;
        checkChallenge(challenged -> {
            if (generation != navigationGeneration) { readInProgress = false; updateButtons(); return; }
            if (challenged) {
                readInProgress = false;
                pauseForHuman(T.t("Страницата изисква CAPTCHA / човешка проверка."));
                return;
            }
            browser.evaluateJavascript(READ_JS, payload -> {
                readInProgress = false;
                updateButtons();
                if (generation != navigationGeneration) return;
                try {
                    // evaluateJavascript encodes a JS string as a JSON string literal.
                    String decoded = new JSONArray("[" + payload + "]").getString(0);
                    JSONObject job = new JSONObject(decoded);
                    processJob(job, automatic);
                } catch (Exception e) {
                    setStatus(T.t("Неуспешно прочитане на страницата. Няма записани лични данни."));
                    if (automatic) deferCurrentSource(T.t("Невалиден отговор при четене на страницата"));
                }
            });
        });
    }

    private void processJob(JSONObject job, boolean automatic) throws JSONException {
        String title = job.optString("title", "").trim();
        String description = job.optString("description", "");
        String visible = job.optString("visible", "");
        boolean structured = job.optBoolean("structured", false);
        // A conservative candidate check: avoid collecting regular webpages as job postings.
        boolean resemblesJob = structured ||
            (title.length() >= 8 && title.length() < 150 &&
              Pattern.compile("(?i)\\b(apply|application|vacancy|job description|responsibilities|qualification|" +
                  "career opportunity|кандидатствай|изисквания)\\b").matcher(visible).find());
        if (!resemblesJob || !isHttps(job.optString("url"))) {
            setStatus(T.t("Тази страница няма разпознаваема обява. ") +
                (automatic ? T.t("Продължавам по списъка.") : T.t("Можеш да разгледаш ръчно.")));
            if (automatic) deferCurrentSource(T.t("Няма потвърдена индивидуална обява; нужен е ръчен преглед на списъка"));
            return;
        }
        int score = Saved.score(title + " " + description);
        job.put("score", score);
        job.put("scoredBy", "local-keywords");
        job.put("capturedAt", System.currentTimeMillis());
        job.remove("visible");
        job.put("description", description.substring(0, Math.min(description.length(), 6000)));
        if (automatic) {
            saved.store(job); collected++;
            markCompleteCurrent();
            setStatus(T.t("Full speed · записано: ") + title + " · " + score + T.t("/100 (ключови думи)"));
            proceedAutomatically();
        } else {
            new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(T.t("Фирма: ") + job.optString("company", T.t("непосочена")) +
                    T.t("\nПредварително съвпадение: ") + score + T.t("/100 (само ключови думи; не е AI)") +
                    "\n\n" + description.substring(0, Math.min(description.length(), 600)))
                .setNegativeButton(T.t("Пропусни"), (d, w) -> setStatus(T.t("Обявата не е запазена.")))
                .setPositiveButton(T.t("Запази"), (d, w) -> {
                    saved.store(job); collected++;
                    setStatus(T.t("Обявата е запазена локално: ") + title);
                }).show();
        }
    }

    private void proceedAutomatically() {
        if (!running || captchaPaused) return;
        // Do not hammer a host. 'Full speed' means no per-page human approvals.
        schedule(this::openNext, Math.max(MIN_INTERVAL_MS, intervalMs));
    }

    private void handleShare(Intent intent) {
        if (intent == null || !Intent.ACTION_SEND.equals(intent.getAction())) return;
        if (String.valueOf(intent.getType()).startsWith("image/")) { reader.shared(intent.getParcelableExtra(Intent.EXTRA_STREAM)); return; }
        String incoming = intent.getStringExtra(Intent.EXTRA_TEXT);
        if (incoming == null) return;
        Matcher m = Pattern.compile("https://[^\\s<>\\\"]+").matcher(incoming);
        if (m.find() && isHttps(m.group())) {
            sharedAddress = m.group();
            openManual(sharedAddress);
            setStatus(T.t("Отворих споделената обява. Зеленият бутон долу я оценява."));
        }
    }

    // ------------------------------------------------------------ live agent
    private void toggleAgent() {
        if (running || quick.running()) { toast(T.t("Първо спри търсенето с ■.")); return; }
        openAgent(() -> agent.start()); // also pauses and resumes
    }

    private void openAgent(Runnable begin) {
        reviewingHA = false;
        fromResults = onResults = false;
        shownPage = RESULTS_URL;   // from now on "JOB" means what the agent reads
        setPanel(false);
        judgeButton.setVisibility(View.GONE);
        reader.hide();
        if (desktopView) desktop(false);
        begin.run();
    }

    @Override public WebView browser() { return browser; }
    @Override public void status(String message) { setStatus(message); }
    @Override public boolean manualOnly(String url) { return manualOnlyHost(url); }
    @Override public android.content.SharedPreferences prefs() { return getPreferences(MODE_PRIVATE); }

    @Override public String asset(String name) throws java.io.IOException {
        try (java.io.InputStream in = getAssets().open(name)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
            return out.toString("UTF-8");
        }
    }

    @Override public void stateChanged() {
        boolean working = agent.active() && !agent.paused();
        Look.caption(agentButton, working ? "❚❚" : "▶", working ? T.t("Пауза") : agent.active() ? T.t("Продължи") : T.t("Агент"));
        agentButton.setContentDescription(working ? T.t("Пауза") : agent.active() ? T.t("Продължи") : T.t("Старт на ИИ агента"));
        int keepOn = android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
        if (working || quick.running()) getWindow().addFlags(keepOn); else if (!running) getWindow().clearFlags(keepOn);
        quickButton.setVisibility(agent.active() ? View.GONE : View.VISIBLE);
        speedButton.setVisibility(agent.active() ? View.VISIBLE : View.GONE);
        Look.caption(speedButton, agent.speed() + "×", T.t("Скорост"));
        Look.caption(quickButton, quick.running() ? "…" : "⚡", quick.running() ? T.t("Търся") : T.t("Търси"));
        updateButtons();
    }

    @Override public void finished(String summary) {
        if (!isFinishing() && !isDestroyed()) showResults(summary);
    }

    /** Results as a page in the browser itself; the back key returns here from an opened advertisement. */
    /** Null while the results page or nothing is open. */
    String openAddress() { return onResults ? null : browser.getUrl(); }
    boolean busy() { return running || agent.active() || quick.running(); }
    /** Our own page that is open now, or "". */
    String shownPage() { return onResults ? shownPage : ""; }
    void editNow() { profileScreens.editProfile(profile()); }
    void leaveTo(String url) { onResults = false; browser.loadUrl(url); }
    void dailyChanged() { quick.allowDaily(); }
    JSONArray found() { return agent.results(); }
    void forget(Profile p) { agent.forget(p); }

    void showResults(String note) {
        try {
            page("results.html", new JSONObject().put("note", note.isEmpty() ? agent.report() : note).put("profile", profile().name).put("jobs", agent.results()), RESULTS_URL);
        } catch (Exception e) { toast(T.t("Не мога да покажа резултатите.")); }
    }

    /** Shows one of our own pages with its data. */
    void page(String name, JSONObject data, String address) throws java.io.IOException {
        String html = T.page(asset(name));
        int from = html.indexOf("/*DATA*/"), to = html.indexOf("/*END*/");
        setPanel(false);
        fromResults = onResults = true;
        shownPage = address;
        browser.loadDataWithBaseURL(address, html.substring(0, from) + data.toString().replace("<", "\\u003c") + html.substring(to), "text/html", "UTF-8", address);
    }

    /** After a change of profile: its own results, whichever it has. */
    void showNow() { setPanel(false); if (quick.any()) quick.show(""); else if (agent.results().length() > 0) showResults(""); }

    private void lastPage() { if (shownPage.equals(Found.PAGE) && quick.any()) quick.show(""); else showResults(""); }

    // ------------------------------------------------------------ profiles
    private final ProfileScreens profileScreens = new ProfileScreens(this);
    private final Saved saved = new Saved(this);

    ArrayList<Profile> profiles() { return new ArrayList<>(Profile.parse(prefs().getString(PROFILES, "[]"))); }

    @Override public Profile profile() {
        String now = prefs().getString(PROFILE_NOW, Profile.MAIN);
        ArrayList<Profile> all = profiles();
        for (Profile p : all) if (p.id.equals(now)) return p;
        return all.get(0);
    }

    void saveProfiles(java.util.List<Profile> all, String now) {
        prefs().edit().putString(PROFILES, Profile.write(all)).putString(PROFILE_NOW, now).apply();
    }

    private void askForResults() {
        if (running) { toast(T.t("Първо спри обхода с ■.")); return; }
        if (!agent.active() && quick.any() && !shownPage.equals(RESULTS_URL)) { quick.show(""); return; }
        if (agent.results().length() == 0) { toast(T.t("Още няма прочетени обяви. Натисни ⚡.")); return; }
        if (agent.active()) agent.stop(T.t("Спрях, за да покажа резултатите. ▶ продължава с останалите."));
        showResults("");
    }

    @Override protected void onStop() {
        super.onStop();
        android.webkit.CookieManager.getInstance().flush(); // a sign-in made by the person survives a restart
        if (agent.active() && !agent.paused()) { pausedByBackground = true; agent.pause(T.t("Пауза, докато приложението е на заден план.")); }
    }

    @Override protected void onStart() {
        super.onStart();
        if (pausedByBackground) { pausedByBackground = false; agent.resume(); }
    }

    void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_LONG).show(); }
    @Override public void onBackPressed() {
        if (panel != null && panel.getVisibility() == View.VISIBLE) { setPanel(false); return; }
        if (running || (agent.active() && !agent.paused())) {
            new AlertDialog.Builder(this).setMessage(T.t("Сканирането е активно. Спри го?"))
                .setPositiveButton(T.t("Стоп"), (d,w) -> stop(T.t("Спряно от теб.")))
                .setNegativeButton(T.t("Остани"), (d,w) -> { }).show();
        } else if (fromResults && !onResults) lastPage();
        else if (!onResults && browser.canGoBack()) browser.goBack();
        else super.onBackPressed();
    }
    @Override protected void onDestroy() {
        stop(T.t("Затворено."));
        agent.shutdown();
        reader.close();
        quick.close();
        browser.destroy();
        super.onDestroy();
    }
}
