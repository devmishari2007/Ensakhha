package com.defha.ensakhha;

import android.content.Context;
import android.content.SharedPreferences;

/** All user settings in one place. */
public final class Prefs {
    private final SharedPreferences sp;

    public Prefs(Context ctx) {
        sp = ctx.getSharedPreferences("ensakhha", Context.MODE_PRIVATE);
    }

    // Opt-in clipboard history: OFF by default, only the user enables it.
    public boolean saveCopied() { return sp.getBoolean("saveCopied", false); }
    public void setSaveCopied(boolean v) { sp.edit().putBoolean("saveCopied", v).apply(); }

    // Sensitive filter inside clipboard history: ON by default.
    public boolean sensitiveFilter() { return sp.getBoolean("sensitiveFilter", true); }
    public void setSensitiveFilter(boolean v) { sp.edit().putBoolean("sensitiveFilter", v).apply(); }

    // Default OCR language: "ara", "eng" or "ara+eng".
    public String ocrLang() { return sp.getString("ocrLang", "ara+eng"); }
    public void setOcrLang(String v) { sp.edit().putString("ocrLang", v).apply(); }

    public boolean autoCopy() { return sp.getBoolean("autoCopy", false); }
    public void setAutoCopy(boolean v) { sp.edit().putBoolean("autoCopy", v).apply(); }

    public boolean autoSave() { return sp.getBoolean("autoSave", false); }
    public void setAutoSave(boolean v) { sp.edit().putBoolean("autoSave", v).apply(); }

    public int bubbleSizeDp() { return sp.getInt("bubbleSizeDp", 56); }
    public void setBubbleSizeDp(int v) { sp.edit().putInt("bubbleSizeDp", v).apply(); }

    public int bubbleAlpha() { return sp.getInt("bubbleAlpha", 92); } // percent
    public void setBubbleAlpha(int v) { sp.edit().putInt("bubbleAlpha", v).apply(); }

    public int bubbleX() { return sp.getInt("bubbleX", -1); }
    public int bubbleY() { return sp.getInt("bubbleY", -1); }
    public void setBubblePos(int x, int y) { sp.edit().putInt("bubbleX", x).putInt("bubbleY", y).apply(); }

    // Theme: "system", "light", "dark".
    public String theme() { return sp.getString("theme", "system"); }
    public void setTheme(String v) { sp.edit().putString("theme", v).apply(); }

    // Translation languages (ML Kit codes).
    public String transSrc() { return sp.getString("transSrc", "en"); }
    public String transDst() { return sp.getString("transDst", "ar"); }
    public void setTransSrc(String v) { sp.edit().putString("transSrc", v).apply(); }
    public void setTransDst(String v) { sp.edit().putString("transDst", v).apply(); }

    // Hash of the last clipboard text we already handled (dedupe).
    public String lastClipboardKey() { return sp.getString("lastClipboardKey", ""); }
    public void setLastClipboardKey(String v) { sp.edit().putString("lastClipboardKey", v).apply(); }
}
