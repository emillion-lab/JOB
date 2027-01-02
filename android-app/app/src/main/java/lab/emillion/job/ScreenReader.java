package lab.emillion.job;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapRegionDecoder;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.PixelCopy;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Photographs what the person sees while they scroll a job list, and reads the words of the pictures on the phone.
 * It starts and stops with a tap, never scrolls, taps or asks the site for anything, and keeps no picture.
 */
final class ScreenReader {
    interface Count { void now(int ads); }
    interface Done { void with(List<ScreenAds.Ad> ads); }

    private static final int EVERY_MS = 450;
    private final MainActivity app;
    private final Handler screen = new Handler(Looper.getMainLooper());
    private final TextRecognizer eyes = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
    private ScreenAds ads = new ScreenAds();
    private boolean on, reading, copying;
    private int round;                 // pictures of an earlier round are thrown away
    private long lastLook;
    private Count count;

    ScreenReader(MainActivity app) { this.app = app; }

    boolean on() { return on; }

    // ------------------------------------------------------------ the button under the page
    private Button button;

    void button(LinearLayout root) {
        button = Look.wide(app, T.t("Чети списъка, докато скролвам"));
        button.setContentDescription(T.t("Четене на списъка"));
        button.setOnClickListener(v -> toggle());
        button.setVisibility(View.GONE);
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(-1, -2);
        place.topMargin = app.dp(4);
        root.addView(button, place);
    }

    void show() { button.setVisibility(View.VISIBLE); }

    void hide() {
        if (on) cancel();
        button.setText(T.t("Чети списъка, докато скролвам"));
        button.setVisibility(View.GONE);
    }

    private void toggle() {
        if (on) { button.setVisibility(View.GONE); finish(ads -> { if (ads.isEmpty()) show(); scanned(ads); }); return; }
        if (app.busy()) { app.toast(T.t("Първо спри търсенето със ■ Стоп.")); return; }
        app.setPanel(false);
        app.judge(false);
        button.setText(T.t("■ Готово") + " · 0");
        app.status(T.t("Скролвай спокойно надолу. Чета снимките на екрана на телефона ти и ги изтривам веднага."));
        start(n -> button.setText(T.t("■ Готово") + " · " + n));
    }

    private void scanned(List<ScreenAds.Ad> ads) {
        button.setText(T.t("Чети списъка, докато скролвам"));
        if (ads == null || ads.isEmpty()) {
            if (ads != null && !on) app.status(T.t("Не разпознах обяви. Отвори списъка с обяви и скролвай по-бавно.")); else app.status(T.t("Не можах да отворя снимката."));
            return;
        }
        app.quick().fromScreen(ads);
    }

    void shared(Uri image) {
        if (image == null) { scanned(null); return; }
        if (app.busy()) { app.toast(T.t("Първо спри търсенето със ■ Стоп.")); return; }
        app.status(T.t("Чета снимката…"));
        picture(image, n -> app.status(T.t("Чета снимката…") + " " + n), this::scanned);
    }

    // ------------------------------------------------------------ pictures
    void close() { on = false; round++; screen.removeCallbacksAndMessages(null); eyes.close(); }

    void start(Count count) {
        ads = new ScreenAds(); this.count = count; on = true; round++; lastLook = 0; reading = copying = false;
        look(round);
    }

    void cancel() { on = false; round++; }

    /** The last picture may still be in reading: it is waited for, but not longer than three seconds. */
    void finish(Done done) {
        on = false;
        final int mine = round;
        final long until = System.currentTimeMillis() + 3000;
        screen.post(new Runnable() {
            @Override public void run() {
                if (mine != round) return;
                if ((reading || copying) && System.currentTimeMillis() < until) { screen.postDelayed(this, 100); return; }
                round++;
                done.with(ads.all());
            }
        });
    }

    private void look(int mine) {
        if (!on || mine != round) return;
        screen.postDelayed(() -> look(mine), EVERY_MS);
        View page = app.browser();
        if (reading || copying || page.getWidth() < 50 || page.getHeight() < 50 || !page.isShown()) return;
        int[] at = new int[2];
        page.getLocationInWindow(at);
        final Bitmap picture = Bitmap.createBitmap(page.getWidth(), page.getHeight(), Bitmap.Config.ARGB_8888);
        copying = true;
        try {
            PixelCopy.request(app.getWindow(), new Rect(at[0], at[1], at[0] + page.getWidth(), at[1] + page.getHeight()), picture, result -> {
                copying = false;
                if (mine != round || result != PixelCopy.SUCCESS) { picture.recycle(); return; }
                long look = print(picture);
                if (look == lastLook) { picture.recycle(); return; }     // nothing moved since the last one
                lastLook = look;
                read(picture, mine, null);
            }, screen);
        } catch (IllegalArgumentException e) { copying = false; picture.recycle(); }   // the window is not on the screen now
    }

    /** A coarse fingerprint: equal while the page stands still. */
    private static long print(Bitmap b) {
        long h = 17;
        for (int y = 8; y < b.getHeight(); y += Math.max(1, b.getHeight() / 90)) for (int x = 8; x < b.getWidth(); x += Math.max(1, b.getWidth() / 24)) h = h * 31 + b.getPixel(x, y);
        return h;
    }

    private void read(Bitmap picture, int mine, Runnable next) {
        reading = true;
        final int width = picture.getWidth();
        eyes.process(InputImage.fromBitmap(picture, 0)).addOnSuccessListener(text -> {
            if (mine != round) return;
            List<ScreenAds.Line> lines = new ArrayList<>();
            for (Text.TextBlock block : text.getTextBlocks()) for (Text.Line line : block.getLines()) {
                Rect r = line.getBoundingBox();
                if (r != null) lines.add(new ScreenAds.Line(line.getText(), r.left, r.top, r.bottom));
            }
            ads.add(lines, width);
            if (count != null) count.now(ads.size());
        }).addOnFailureListener(e -> android.util.Log.w("JOBAgent", "screen not read", e)).addOnCompleteListener(t -> {
            picture.recycle();
            if (mine != round) return;
            reading = false;
            if (next != null) next.run();
        });
    }

    /** A long screenshot that the person shares from the gallery, read piece by piece. */
    void picture(Uri file, Count count, Done done) {
        ads = new ScreenAds(); this.count = count; on = false; round++;
        final int mine = round;
        try (InputStream in = app.getContentResolver().openInputStream(file)) {
            if (in == null) { done.with(null); return; }
            piece(BitmapRegionDecoder.newInstance(in, false), 0, mine, done);
        } catch (java.io.IOException | SecurityException | IllegalArgumentException e) { done.with(null); }
    }

    private void piece(BitmapRegionDecoder all, int top, int mine, Done done) {
        if (mine != round) { all.recycle(); return; }
        int width = all.getWidth(), height = all.getHeight(), tall = Math.min(height, Math.max(1200, width * 2));
        if (top >= height || width < 50) { all.recycle(); round++; done.with(ads.all()); return; }
        Bitmap part = all.decodeRegion(new Rect(0, top, width, Math.min(height, top + tall)), new BitmapFactory.Options());
        if (part == null) { all.recycle(); round++; done.with(ads.all()); return; }
        if (width < 900) part = Bitmap.createScaledBitmap(part, 1080, Math.round(part.getHeight() * 1080f / width), true);
        boolean last = top + tall >= height;
        read(part, mine, () -> piece(all, last ? height : top + tall * 3 / 5, mine, done));
    }
}
