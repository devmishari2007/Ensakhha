package com.defha.ensakhha;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** iOS-like palette and small programmatic view helpers. */
public final class Ui {
    private Ui() {}

    public static final class Palette {
        public final boolean dark;
        public final int bg, card, text, sub, accent, accentText, border, danger, chip;
        Palette(boolean dark) {
            this.dark = dark;
            if (dark) {
                bg = Color.rgb(0, 0, 0);
                card = Color.rgb(28, 28, 30);
                text = Color.WHITE;
                sub = Color.rgb(152, 152, 159);
                accent = Color.rgb(10, 132, 255);
                accentText = Color.WHITE;
                border = Color.rgb(56, 56, 58);
                danger = Color.rgb(255, 69, 58);
                chip = Color.rgb(44, 44, 46);
            } else {
                bg = Color.rgb(242, 242, 247);
                card = Color.WHITE;
                text = Color.rgb(0, 0, 0);
                sub = Color.rgb(110, 110, 115);
                accent = Color.rgb(0, 122, 255);
                accentText = Color.WHITE;
                border = Color.rgb(220, 220, 225);
                danger = Color.rgb(255, 59, 48);
                chip = Color.rgb(232, 232, 238);
            }
        }
    }

    public static Palette palette(Context ctx) {
        String theme = new Prefs(ctx).theme();
        boolean dark;
        if ("dark".equals(theme)) dark = true;
        else if ("light".equals(theme)) dark = false;
        else {
            int mode = ctx.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK;
            dark = mode == Configuration.UI_MODE_NIGHT_YES;
        }
        return new Palette(dark);
    }

    public static int dp(Context ctx, float v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }

    public static GradientDrawable rounded(int color, float radiusDp, Context ctx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(ctx, radiusDp));
        return d;
    }

    public static GradientDrawable roundedStroke(int color, int strokeColor,
                                                 float radiusDp, Context ctx) {
        GradientDrawable d = rounded(color, radiusDp, ctx);
        d.setStroke(Math.max(1, dp(ctx, 0.7f)), strokeColor);
        return d;
    }

    public static TextView text(Context ctx, Palette p, String s, float sizeSp,
                                int color, boolean bold) {
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTextSize(sizeSp);
        t.setTextColor(color);
        if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setLineSpacing(dp(ctx, 3), 1f);
        return t;
    }

    public static Button primaryButton(Context ctx, Palette p, String s) {
        Button b = baseButton(ctx, s);
        b.setBackground(rounded(p.accent, 14, ctx));
        b.setTextColor(p.accentText);
        return b;
    }

    public static Button softButton(Context ctx, Palette p, String s) {
        Button b = baseButton(ctx, s);
        b.setBackground(rounded(p.chip, 14, ctx));
        b.setTextColor(p.accent);
        return b;
    }

    public static Button dangerButton(Context ctx, Palette p, String s) {
        Button b = baseButton(ctx, s);
        b.setBackground(rounded(p.chip, 14, ctx));
        b.setTextColor(p.danger);
        return b;
    }

    private static Button baseButton(Context ctx, String s) {
        Button b = new Button(ctx);
        b.setText(s);
        b.setTextSize(15);
        b.setAllCaps(false);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(ctx, 14), dp(ctx, 10), dp(ctx, 14), dp(ctx, 10));
        b.setMinHeight(dp(ctx, 46));
        b.setStateListAnimator(null);
        return b;
    }

    public static LinearLayout card(Context ctx, Palette p) {
        LinearLayout l = new LinearLayout(ctx);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(rounded(p.card, 18, ctx));
        l.setPadding(dp(ctx, 16), dp(ctx, 14), dp(ctx, 16), dp(ctx, 14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(ctx, 16), dp(ctx, 6), dp(ctx, 16), dp(ctx, 6));
        l.setLayoutParams(lp);
        return l;
    }

    public static LinearLayout row(Context ctx) {
        LinearLayout l = new LinearLayout(ctx);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    public static View spacer(Context ctx, int heightDp) {
        View v = new View(ctx);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(ctx, heightDp)));
        return v;
    }

    public static LinearLayout.LayoutParams weight(float w) {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, w);
    }

    public static LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    public static LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }
}
