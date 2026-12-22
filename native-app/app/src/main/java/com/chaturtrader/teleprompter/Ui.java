package com.chaturtrader.teleprompter;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Small helpers for building the premium navy + gold interface in code. */
public final class Ui {
    public static final int NAVY = 0xFF0A1628;
    public static final int NAVY2 = 0xFF07112A;
    public static final int PANEL = 0xE60B1733;
    public static final int GOLD = 0xFFF2C14E;
    public static final int GOLD_LIGHT = 0xFFFFF0B8;
    public static final int GOLD_DARK = 0xFFC98A22;
    public static final int WHITE = 0xFFFFFFFF;
    public static final int MUTED = 0xB3FFFFFF;
    public static final int LINE = 0x40F2C14E;
    public static final int RED = 0xFFE53935;

    public static Typeface brand, brandBold, deva;

    public static void init(Context c) {
        try {
            brand = c.getResources().getFont(R.font.montserrat_xb);
            brandBold = c.getResources().getFont(R.font.montserrat_b);
            deva = c.getResources().getFont(R.font.noto_deva_b);
        } catch (Exception e) {
            brand = Typeface.DEFAULT_BOLD;
            brandBold = Typeface.DEFAULT_BOLD;
            deva = Typeface.DEFAULT_BOLD;
        }
    }

    public static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    public static GradientDrawable round(int fill, float radiusPx, int strokeColor, int strokePx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(radiusPx);
        if (strokePx > 0) g.setStroke(strokePx, strokeColor);
        return g;
    }

    public static GradientDrawable goldGradient(float radiusPx) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{GOLD_LIGHT, GOLD, GOLD_DARK});
        g.setCornerRadius(radiusPx);
        return g;
    }

    public static void ripple(View v, android.graphics.drawable.Drawable bg) {
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), bg, bg));
    }

    public static TextView text(Context c, String s, float sp, int color, Typeface tf) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (tf != null) t.setTypeface(tf);
        t.setIncludeFontPadding(false);
        return t;
    }

    public static ImageView icon(Context c, int res, int color, int sizeDp) {
        ImageView i = new ImageView(c);
        i.setImageResource(res);
        i.setImageTintList(ColorStateList.valueOf(color));
        i.setLayoutParams(new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        return i;
    }

    /** Round icon button with a label under it. */
    public static LinearLayout iconButton(Context c, int res, String label) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER);
        int p = dp(c, 4);
        l.setPadding(p, p, p, p);
        ImageView i = icon(c, res, WHITE, 26);
        i.setTag("icon");
        l.addView(i);
        TextView t = text(c, label, 10.5f, MUTED, brandBold);
        t.setTag("label");
        t.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, 5);
        l.addView(t, lp);
        ripple(l, round(Color.TRANSPARENT, dp(c, 14), 0, 0));
        l.setClickable(true);
        return l;
    }

    /** Pill with text, used for small +/- and option chips. */
    public static TextView pill(Context c, String s, boolean selected) {
        TextView t = text(c, s, 14, selected ? NAVY2 : WHITE, brand);
        t.setGravity(Gravity.CENTER);
        int ph = dp(c, 14), pv = dp(c, 9);
        t.setPadding(ph, pv, ph, pv);
        stylePill(c, t, selected);
        t.setClickable(true);
        return t;
    }

    public static void stylePill(Context c, TextView t, boolean selected) {
        t.setTextColor(selected ? NAVY2 : WHITE);
        ripple(t, selected ? goldGradient(dp(c, 50)) : round(0x1AFFFFFF, dp(c, 50), LINE, dp(c, 1)));
    }

    public static FrameLayout.LayoutParams frame(int w, int h, int gravity) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, h);
        lp.gravity = gravity;
        return lp;
    }

    private Ui() { }
}
