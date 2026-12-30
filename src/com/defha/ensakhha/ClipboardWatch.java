package com.defha.ensakhha;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;

/**
 * Opt-in clipboard history.
 *
 * Android does not allow silent background clipboard monitoring for
 * regular apps, so this only checks the clipboard at moments the user
 * interacts with انسخها: opening the app, tapping the floating button,
 * or when a result card appears. It does nothing at all unless the
 * user enabled «حفظ ما أنسخه» themselves (off by default).
 */
public final class ClipboardWatch {
    private ClipboardWatch() {}

    /** Call when the app itself copies text, so we don't re-save our own copy. */
    public static void markOwnCopy(Context ctx, String text) {
        new Prefs(ctx).setLastClipboardKey(TextTools.dedupeKey(text));
    }

    public static void copyToClipboard(Context ctx, String text) {
        ClipboardManager cm = (ClipboardManager)
                ctx.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("انسخها", text));
        }
        markOwnCopy(ctx, text);
    }

    /**
     * Checks the clipboard once. Saves new text (with dedupe and the
     * sensitive filter) and shows a small «حُفظ في انسخها» card with undo.
     * Returns true when something was saved.
     */
    public static boolean checkNow(Context ctx) {
        Prefs prefs = new Prefs(ctx);
        if (!prefs.saveCopied()) return false;
        ClipboardManager cm = (ClipboardManager)
                ctx.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null || !cm.hasPrimaryClip()) return false;
        ClipData clip = cm.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) return false;
        CharSequence cs = clip.getItemAt(0).coerceToText(ctx);
        if (cs == null) return false;
        String text = cs.toString().trim();
        if (text.isEmpty()) return false;
        String key = TextTools.dedupeKey(text);
        if (key.equals(prefs.lastClipboardKey())) return false;
        prefs.setLastClipboardKey(key);
        if (prefs.sensitiveFilter() && TextTools.isSensitive(text)) return false;
        Store store = new Store(ctx);
        Store.Item item = store.add(text, Store.SRC_COPIED);
        if (item == null) return false;
        OverlayCard.show(ctx, "حُفظ في انسخها", "ترجمة",
                () -> {
                    android.content.Intent i = new android.content.Intent(
                            ctx, MainActivity.class)
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                            .putExtra("open_text", text)
                            .putExtra("open_source", Store.SRC_COPIED)
                            .putExtra("open_translate", true);
                    ctx.startActivity(i);
                },
                "تراجع", () -> new Store(ctx).remove(item.id), 12000);
        return true;
    }
}
