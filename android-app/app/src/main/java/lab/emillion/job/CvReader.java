package lab.emillion.job;

import android.net.Uri;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** The words of a CV file. Everything happens on the phone; the PDF is opened by pdf.js in an invisible page without network. */
final class CvReader {
    interface Answer { void text(String text, String error); }

    private static final int MOST = 12_000_000;
    private static final String HOME = "https://job.local/cv/";

    private CvReader() { }

    /** Call and be answered on the main thread. */
    static void read(MainActivity app, Uri file, String name, Answer answer) {
        new Thread(() -> {
            try {
                byte[] all = bytes(app, file);
                String text;
                if (all.length > 4 && all[0] == '%' && all[1] == 'P' && all[2] == 'D') { app.runOnUiThread(() -> pdf(app, all, answer)); return; }
                else if (all.length > 4 && all[0] == 'P' && all[1] == 'K') text = CvText.docx(new ByteArrayInputStream(all));
                else if (all.length > 4 && (all[0] & 0xff) == 0xD0 && (all[1] & 0xff) == 0xCF) throw new IOException(T.t("Старият формат .doc не се чете. Запази CV-то като PDF или .docx."));
                else text = new String(all, java.nio.charset.StandardCharsets.UTF_8);
                app.runOnUiThread(() -> done(answer, text));
            } catch (Exception e) {
                String why = e instanceof IOException && e.getMessage() != null && e.getMessage().contains(".doc ") ? e.getMessage() : T.t("Не мога да прочета файла ") + name + ".";
                app.runOnUiThread(() -> answer.text("", why));
            }
        }).start();
    }

    private static void done(Answer answer, String text) {
        String t = text.replace('\u0000', ' ').replaceAll("[ \\t\\u00a0]+", " ").replaceAll("\\s*\\n\\s*", "\n").trim();
        answer.text(t, t.length() < 150 ? T.t("Във файла почти няма текст. Може да е сканирана снимка. Постави текста на ръка.") : "");
    }

    private static byte[] bytes(MainActivity app, Uri file) throws IOException {
        try (InputStream in = app.getContentResolver().openInputStream(file)) {
            if (in == null) throw new IOException();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[16384];
            for (int n; (n = in.read(buffer)) > 0; ) { out.write(buffer, 0, n); if (out.size() > MOST) throw new IOException(); }
            return out.toByteArray();
        }
    }

    private static final class Bridge {
        final Answer answer;
        Bridge(Answer answer) { this.answer = answer; }
        @JavascriptInterface public void text(String t) { answer.text(t, ""); }
        @JavascriptInterface public void failed(String why) { answer.text("", why); }
    }

    private static void pdf(MainActivity app, byte[] all, Answer answer) {
        final WebView page = new WebView(app);
        final boolean[] over = {false};
        final Answer once = (t, error) -> app.runOnUiThread(() -> {
            if (over[0]) return;
            over[0] = true;
            page.destroy();
            if (error.isEmpty()) done(answer, t);
            else { android.util.Log.w("JOBAgent", "pdf: " + error); answer.text("", T.t("Този PDF не се чете. Опитай с .docx или постави текста.")); }
        });
        page.getSettings().setJavaScriptEnabled(true);
        page.getSettings().setAllowFileAccess(false);
        page.addJavascriptInterface(new Bridge(once), "phone");
        page.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                String url = request.getUrl().toString(), name = request.getUrl().getLastPathSegment();
                try {
                    if (url.equals(HOME + "file")) return new WebResourceResponse("application/pdf", null, new ByteArrayInputStream(all));
                    if (url.startsWith(HOME) && name != null && name.matches("pdf(\\.worker)?\\.min\\.js|cv\\.html")) return new WebResourceResponse(name.endsWith("html") ? "text/html" : "text/javascript", "utf-8", app.getAssets().open(name));
                } catch (IOException ignored) { }
                return new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(new byte[0]));   // nothing leaves the phone
            }
        });
        page.loadUrl(HOME + "cv.html");
        page.postDelayed(() -> once.text("", "timeout"), 45000);
    }
}
