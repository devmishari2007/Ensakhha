package com.defha.ensakhha;

import android.content.Context;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** Small transient card shown over other apps (e.g. "حُفظ في انسخها"). */
public final class OverlayCard {
    private OverlayCard() {}

    public static boolean canOverlay(Context ctx) {
        return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(ctx);
    }

    public static int overlayType() {
        return Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
    }

    /**
     * Shows a small card at the bottom with an optional action button.
     * Falls back to a Toast when overlay permission is missing.
     */
    public static void show(Context ctx, String message, String actionLabel,
                            Runnable action) {
        show(ctx, message, actionLabel, action, null, null, 8000);
    }

    /**
     * Card with up to two action buttons and a manual close, staying
     * durationMs so the user has time to tap (e.g. «نُسخ» + ترجمة).
     */
    public static void show(Context ctx, String message, String actionLabel,
                            Runnable action, String secondLabel,
                            Runnable secondAction, long durationMs) {
        if (!canOverlay(ctx)) {
            Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show();
            return;
        }
        Context app = ctx.getApplicationContext();
        Ui.Palette p = Ui.palette(app);
        WindowManager wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
        LinearLayout card = new LinearLayout(app);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(Ui.rounded(p.card, 16, app));
        card.setPadding(Ui.dp(app, 16), Ui.dp(app, 10), Ui.dp(app, 10), Ui.dp(app, 10));
        card.setElevation(Ui.dp(app, 8));

        TextView label = Ui.text(app, p, message, 14, p.text, false);
        card.addView(label, Ui.weight(1f));

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.x = 0;
        lp.y = Ui.dp(app, 32);
        // Side margins via width reduction is awkward in overlays; use padding trick:
        lp.width = app.getResources().getDisplayMetrics().widthPixels - Ui.dp(app, 32);

        Handler handler = new Handler(Looper.getMainLooper());
        Runnable dismiss = () -> {
            try { wm.removeView(card); } catch (Exception ignored) {}
        };
        if (actionLabel != null && action != null) {
            TextView btn = Ui.text(app, p, actionLabel, 14, p.accent, true);
            btn.setPadding(Ui.dp(app, 12), Ui.dp(app, 8), Ui.dp(app, 8), Ui.dp(app, 8));
            btn.setOnClickListener(v -> {
                handler.removeCallbacks(dismiss);
                dismiss.run();
                action.run();
            });
            card.addView(btn, Ui.wrap());
        }
        if (secondLabel != null && secondAction != null) {
            TextView btn2 = Ui.text(app, p, secondLabel, 14, p.sub, true);
            btn2.setPadding(Ui.dp(app, 12), Ui.dp(app, 8), Ui.dp(app, 8), Ui.dp(app, 8));
            btn2.setOnClickListener(v -> {
                handler.removeCallbacks(dismiss);
                dismiss.run();
                secondAction.run();
            });
            card.addView(btn2, Ui.wrap());
        }
        TextView closeBtn = Ui.text(app, p, "إغلاق", 14, p.sub, false);
        closeBtn.setPadding(Ui.dp(app, 12), Ui.dp(app, 8), Ui.dp(app, 8), Ui.dp(app, 8));
        closeBtn.setOnClickListener(v -> {
            handler.removeCallbacks(dismiss);
            dismiss.run();
        });
        card.addView(closeBtn, Ui.wrap());
        try {
            wm.addView(card, lp);
            handler.postDelayed(dismiss, durationMs);
        } catch (Exception e) {
            Toast.makeText(app, message, Toast.LENGTH_SHORT).show();
        }
    }
}
