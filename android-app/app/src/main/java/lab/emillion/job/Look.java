package lab.emillion.job;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.AbsoluteSizeSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** How buttons look. Every one is at least 48dp high (a finger) and grows with its text, so nothing is cut off. */
final class Look {
    static final int GREEN = Color.rgb(55, 235, 167), ON_GREEN = Color.rgb(6, 40, 27);
    private static final int CARD = Color.rgb(27, 45, 63), NOTE = Color.rgb(168, 186, 202);

    private Look() { }

    static int dp(Context c, int v) { return Math.round(c.getResources().getDisplayMetrics().density * v); }

    private static Drawable shape(Context c, int color) {
        GradientDrawable box = new GradientDrawable();
        box.setColor(color);
        box.setCornerRadius(dp(c, 10));
        return new RippleDrawable(ColorStateList.valueOf(0x55FFFFFF), box, null);
    }

    private static Button plain(Context c, boolean main) {
        Button b = new Button(c);
        b.setAllCaps(false);
        b.setStateListAnimator(null);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setTextColor(main ? ON_GREEN : Color.WHITE);
        b.setBackground(shape(c, main ? GREEN : CARD));
        return b;
    }

    private static LinearLayout.LayoutParams cell(Context c) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1);
        lp.setMargins(dp(c, 3), dp(c, 3), dp(c, 3), dp(c, 3));
        return lp;
    }

    /** A button of the main bar: a sign with a word under it. */
    static Button bar(LinearLayout parent, boolean main) {
        Context c = parent.getContext();
        Button b = plain(c, main);
        b.setPadding(0, dp(c, 4), 0, dp(c, 4));
        b.setMinimumHeight(dp(c, 54));
        b.setMaxLines(2);
        parent.addView(b, cell(c));
        return b;
    }

    /** The word is set in dp, not sp: with a huge system font it must still fit in a quarter of the screen. */
    static void caption(Button b, String sign, String word) {
        SpannableString s = new SpannableString(sign + "\n" + word);
        s.setSpan(new AbsoluteSizeSpan(18, true), 0, sign.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        s.setSpan(new AbsoluteSizeSpan(dp(b.getContext(), 12)), sign.length() + 1, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        b.setText(s);
    }

    /** A button in a row of two or three. */
    static Button small(LinearLayout parent, String caption) {
        Context c = parent.getContext();
        Button b = plain(c, false);
        b.setText(caption);
        b.setTextSize(14);
        b.setPadding(dp(c, 8), dp(c, 8), dp(c, 8), dp(c, 8));
        b.setMinimumHeight(dp(c, 50));
        parent.addView(b, cell(c));
        return b;
    }

    static Button wide(Context c, String caption) {
        Button b = plain(c, true);
        b.setText(caption);
        b.setTextSize(16);
        b.setTypeface(null, Typeface.BOLD);
        b.setMinimumHeight(dp(c, 54));
        return b;
    }

    /** A line of the menu: what it is and, below, what it does. Returns the lower text. */
    static TextView item(LinearLayout parent, String title, String note, View.OnClickListener tap) {
        Context c = parent.getContext();
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setMinimumHeight(dp(c, 58));
        box.setPadding(dp(c, 14), dp(c, 8), dp(c, 14), dp(c, 8));
        box.setBackground(shape(c, CARD));
        box.setOnClickListener(tap);
        TextView name = new TextView(c), does = new TextView(c);
        name.setText(title);
        name.setTextSize(16);
        name.setTextColor(Color.WHITE);
        name.setTypeface(null, Typeface.BOLD);
        does.setText(note);
        does.setTextSize(13);
        does.setTextColor(NOTE);
        does.setMaxLines(2);
        does.setEllipsize(TextUtils.TruncateAt.END);
        box.addView(name);
        box.addView(does);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(dp(c, 6), dp(c, 3), dp(c, 6), dp(c, 3));
        parent.addView(box, lp);
        return does;
    }

    static void enable(Button b, boolean on) { b.setEnabled(on); b.setAlpha(on ? 1f : 0.4f); }
}
