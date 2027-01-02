package lab.emillion.job;

import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Menus of frosted glass: the page shows through, blurred where the phone can do it, and every choice is a button. */
final class Glass {
    private static final int NOTE = Color.rgb(214, 226, 236), EDGE = 0x3DFFFFFF;
    private static final String ROW = "tiles";

    private Glass() { }

    /** Dark enough for white text even over a white page. Without blur the page must not disturb, so less shows through. */
    private static GradientDrawable pane(Context c, boolean blurred) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR, blurred ? new int[]{0xC4193148, 0xD00A1521} : new int[]{0xF4193148, 0xF80A1521});
        d.setCornerRadius(Look.dp(c, 26));
        d.setStroke(Look.dp(c, 1), EDGE);
        return d;
    }

    private static Drawable button(Context c, int... colors) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR, colors);
        d.setCornerRadius(Look.dp(c, 18));
        d.setStroke(Look.dp(c, 1), EDGE);
        return new RippleDrawable(ColorStateList.valueOf(0x55FFFFFF), d, null);
    }

    private static TextView text(LinearLayout parent, String s, int size, int color, boolean bold, int lines) {
        TextView t = new TextView(parent.getContext());
        t.setText(s); t.setTextSize(size); t.setTextColor(color);
        if (bold) t.setTypeface(null, Typeface.BOLD);
        t.setMaxLines(lines); t.setEllipsize(TextUtils.TruncateAt.END);
        parent.addView(t);
        return t;
    }

    private static LinearLayout box(Context c, int height, Drawable back, View.OnClickListener tap) {
        LinearLayout b = new LinearLayout(c);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setMinimumHeight(Look.dp(c, height));
        b.setPadding(Look.dp(c, 14), Look.dp(c, 10), Look.dp(c, 12), Look.dp(c, 10));
        b.setBackground(back);
        b.setOnClickListener(tap);
        return b;
    }

    private static LinearLayout.LayoutParams room(Context c, int width, int height, float weight) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(width, height, weight);
        int m = Look.dp(c, 4);
        lp.setMargins(m, m, m, m);
        return lp;
    }

    /** Two in a row. A sign, a name and, if any, what it does. Returns the lower text. */
    static TextView tile(LinearLayout parent, String sign, String title, String note, View.OnClickListener tap) {
        Context c = parent.getContext();
        View last = parent.getChildCount() == 0 ? null : parent.getChildAt(parent.getChildCount() - 1);
        LinearLayout row = last != null && ROW.equals(last.getTag()) && ((LinearLayout) last).getChildCount() == 1 ? (LinearLayout) last : null;
        if (row == null) {
            row = new LinearLayout(c);
            row.setTag(ROW);
            row.setBaselineAligned(false);
            parent.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
        LinearLayout b = box(c, 58, button(c, 0x38FFFFFF, 0x1FFFFFFF), tap);
        if (!sign.isEmpty()) b.setGravity(Gravity.TOP);      // the signs of a row stand on one line
        if (!sign.isEmpty()) text(b, sign, 20, Color.WHITE, false, 1);
        text(b, title, 15, Color.WHITE, true, 3);
        TextView does = note == null ? null : text(b, note, 12, NOTE, false, 4);
        row.addView(b, room(c, 0, -1, 1));
        return does;
    }

    /** The one thing to notice: full width, bright, dark letters. */
    static LinearLayout hero(LinearLayout parent, String title, String note, View.OnClickListener tap) {
        Context c = parent.getContext();
        LinearLayout b = box(c, 76, button(c, Color.rgb(255, 221, 92), Color.rgb(255, 176, 32)), tap);
        b.setElevation(Look.dp(c, 6));
        text(b, title, 18, Color.rgb(36, 22, 0), true, 2);
        text(b, note, 14, Color.rgb(66, 42, 0), false, 2);
        parent.addView(b, room(c, -1, -2, 0));
        return b;
    }

    static void note(LinearLayout hero, String note) { ((TextView) hero.getChildAt(1)).setText(note); }

    // ------------------------------------------------------------ the main menu, over the page
    /** Lays the menu over the page; a tap beside it closes it. */
    static View over(FrameLayout stage, LinearLayout panel, Runnable close) {
        Context c = stage.getContext();
        FrameLayout shade = new FrameLayout(c);
        shade.setBackgroundColor(0x66050B12);
        shade.setContentDescription(T.t("Затвори менюто"));
        shade.setOnClickListener(v -> close.run());
        ScrollView scroll = new ScrollView(c);
        scroll.setBackground(pane(c, Build.VERSION.SDK_INT >= 31));
        scroll.setClipToOutline(true);
        scroll.setVerticalScrollBarEnabled(false);
        int p = Look.dp(c, 8);
        panel.setPadding(p, p, p, p);
        scroll.addView(panel);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        lp.setMargins(p, p / 2, p, p);
        shade.addView(scroll, lp);
        stage.addView(shade, new FrameLayout.LayoutParams(-1, -1));
        return shade;
    }

    /** The page behind an open menu: blurred, and silent for a screen reader. */
    static void behind(View page, boolean open) {
        if (page == null) return;
        if (Build.VERSION.SDK_INT >= 31) page.setRenderEffect(open ? RenderEffect.createBlurEffect(36, 36, Shader.TileMode.CLAMP) : null);
        page.setImportantForAccessibility(open ? View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS : View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
    }

    // ------------------------------------------------------------ a list of choices from below
    interface Pick { void at(int i); }

    static final class Sheet {
        private final Dialog box;
        private final LinearLayout list;
        private final Context c;

        Sheet(Context c, String title) {
            this.c = c;
            box = new Dialog(c, android.R.style.Theme_Material_NoActionBar);
            LinearLayout all = new LinearLayout(c);
            all.setOrientation(LinearLayout.VERTICAL);
            int p = Look.dp(c, 12);
            all.setPadding(p, p, p, p);
            TextView head = text(all, title, 20, Color.WHITE, true, 2);
            head.setPadding(Look.dp(c, 6), Look.dp(c, 4), 0, Look.dp(c, 8));
            ScrollView scroll = new ScrollView(c);
            scroll.setVerticalScrollBarEnabled(false);
            list = new LinearLayout(c);
            list.setOrientation(LinearLayout.VERTICAL);
            scroll.addView(list);
            all.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1));
            LinearLayout foot = new LinearLayout(c);
            Glass.tile(foot, "", T.t("Затвори"), null, v -> box.dismiss());
            all.addView(foot, new LinearLayout.LayoutParams(-1, -2));
            box.setContentView(all);
            Window w = box.getWindow();
            WindowManager wm = c.getSystemService(WindowManager.class);
            boolean blur = Build.VERSION.SDK_INT >= 31 && wm.isCrossWindowBlurEnabled();
            all.setBackground(pane(c, blur));
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int edge = Look.dp(c, 8);
            w.getDecorView().setPadding(edge, edge, edge, edge);
            w.setGravity(Gravity.BOTTOM);
            w.setLayout(-1, -2);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.4f);
            if (blur) { w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND); w.getAttributes().setBlurBehindRadius(Look.dp(c, 22)); }
            box.setCanceledOnTouchOutside(true);
        }

        Sheet hero(String title, String note, Runnable tap) { Glass.hero(list, title, note, v -> { box.dismiss(); tap.run(); }); return this; }
        Sheet tile(String sign, String title, Runnable tap) { Glass.tile(list, sign, title, null, v -> { box.dismiss(); tap.run(); }); return this; }
        Sheet tiles(java.util.List<String> names, Pick pick) {
            for (int i = 0; i < names.size(); i++) { final int at = i; tile("", names.get(i), () -> pick.at(at)); }
            return this;
        }
        void show() { box.show(); }
    }
}
