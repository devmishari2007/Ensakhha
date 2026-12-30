package com.defha.ensakhha;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pure text logic (no Android imports) so it can be JVM-tested. */
public final class TextTools {
    private TextTools() {}

    private static final Pattern LINK = Pattern.compile(
            "(?i)\\b(?:https?://|www\\.)[^\\s<>\"'()\\[\\]{}]+");
    private static final Pattern EMAIL = Pattern.compile(
            "[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}");
    private static final Pattern PHONE = Pattern.compile(
            "(?<![0-9A-Za-z])\\+?[0-9][0-9\\s\\-()]{6,}[0-9](?![0-9A-Za-z])");
    private static final Pattern NUMBER = Pattern.compile(
            "[0-9٠-٩]+(?:[.,][0-9٠-٩]+)?%?");

    /** Trim each line, drop leading/trailing blanks, collapse 2+ blank lines to one. */
    public static String cleanExtraLines(String text) {
        if (text == null) return "";
        String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        StringBuilder out = new StringBuilder();
        boolean pendingBlank = false;
        for (String raw : lines) {
            String line = raw.trim();
            if (line.isEmpty()) {
                if (out.length() > 0) pendingBlank = true;
                continue;
            }
            if (out.length() > 0) out.append(pendingBlank ? "\n\n" : "\n");
            pendingBlank = false;
            out.append(line);
        }
        return out.toString();
    }

    /** Join wrapped lines into paragraphs; blank line stays a paragraph break. */
    public static String mergeLines(String text) {
        if (text == null) return "";
        String cleaned = cleanExtraLines(text);
        if (cleaned.isEmpty()) return "";
        String[] paras = cleaned.split("\n\n", -1);
        StringBuilder out = new StringBuilder();
        for (String para : paras) {
            if (out.length() > 0) out.append("\n\n");
            out.append(para.replace("\n", " ").replaceAll(" {2,}", " ").trim());
        }
        return out.toString();
    }

    public static List<String> extractLinks(String text) {
        return findAll(LINK, text, true);
    }

    public static List<String> extractEmails(String text) {
        return findAll(EMAIL, text, false);
    }

    public static List<String> extractPhones(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        Matcher m = PHONE.matcher(text);
        while (m.find()) {
            String cand = m.group().trim();
            String digits = cand.replaceAll("[^0-9]", "");
            if (digits.length() >= 7 && digits.length() <= 15 && !out.contains(cand)) {
                out.add(cand);
            }
        }
        return out;
    }

    public static List<String> extractNumbers(String text) {
        return findAll(NUMBER, text, false);
    }

    private static List<String> findAll(Pattern p, String text, boolean trimPunct) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        Matcher m = p.matcher(text);
        while (m.find()) {
            String v = m.group().trim();
            if (trimPunct) {
                while (!v.isEmpty() && ".,;:!?؟،".indexOf(v.charAt(v.length() - 1)) >= 0) {
                    v = v.substring(0, v.length() - 1);
                }
            }
            if (!v.isEmpty() && !out.contains(v)) out.add(v);
        }
        return out;
    }

    public static String joinLines(List<String> items) {
        StringBuilder sb = new StringBuilder();
        for (String s : items) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(s);
        }
        return sb.toString();
    }

    /**
     * Sensitive-content filter for the opt-in clipboard history.
     * True when the text looks like a verification code, a password,
     * or a payment-card number. Deliberately conservative: normal
     * sentences and phone numbers are not blocked.
     */
    public static boolean isSensitive(String text) {
        if (text == null) return false;
        String t = text.trim();
        if (t.isEmpty()) return false;
        // Pure short numeric code (4-8 digits, optionally spaced/dashed).
        String compact = t.replaceAll("[\\s\\-]", "");
        if (compact.matches("[0-9]{4,8}")) return true;
        // Card-like: 13-19 digits grouped, passes Luhn.
        if (compact.matches("[0-9]{13,19}") && luhn(compact)) return true;
        String lower = t.toLowerCase();
        // Mentions a code/password and carries a short token with digits.
        boolean mentionsSecret = lower.contains("رمز التحقق") || lower.contains("رمز التأكيد")
                || lower.contains("كلمة السر") || lower.contains("كلمة المرور")
                || lower.contains("verification code") || lower.contains("otp")
                || lower.contains("password") || lower.contains("passcode");
        if (mentionsSecret && Pattern.compile("[0-9]{4,}").matcher(t).find()) return true;
        boolean mentionsPassword = lower.contains("كلمة السر") || lower.contains("كلمة المرور")
                || lower.contains("password") || lower.contains("passcode");
        if (mentionsPassword && Pattern.compile("[0-9]").matcher(t).find()) return true;
        // Single token that looks like a password: 8-64 chars, no spaces,
        // mixing letters, digits and a symbol.
        if (!t.contains(" ") && !t.contains("\n") && t.length() >= 8 && t.length() <= 64) {
            boolean letter = Pattern.compile("[A-Za-z]").matcher(t).find();
            boolean digit = Pattern.compile("[0-9]").matcher(t).find();
            boolean symbol = Pattern.compile("[^A-Za-z0-9]").matcher(t).find();
            if (letter && digit && symbol) return true;
        }
        return false;
    }

    static boolean luhn(String digits) {
        int sum = 0;
        boolean alt = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int d = digits.charAt(i) - '0';
            if (alt) {
                d *= 2;
                if (d > 9) d -= 9;
            }
            sum += d;
            alt = !alt;
        }
        return sum % 10 == 0;
    }

    /** Normalized key used to avoid saving the same copied text twice. */
    public static String dedupeKey(String text) {
        if (text == null) return "";
        return text.trim().replaceAll("\\s+", " ").toLowerCase();
    }

    public static boolean containsArabic(String text) {
        if (text == null) return false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= '\u0600' && c <= '\u06FF') return true;
        }
        return false;
    }

    /**
     * Map a selection rectangle drawn over a fit-center preview back to
     * bitmap pixel coordinates. Returns {left, top, right, bottom}
     * clamped to the bitmap, or null when the selection is unusable.
     */
    public static int[] mapSelectionToBitmap(float selLeft, float selTop,
                                             float selRight, float selBottom,
                                             int viewW, int viewH,
                                             int bmpW, int bmpH) {
        if (viewW <= 0 || viewH <= 0 || bmpW <= 0 || bmpH <= 0) return null;
        float scale = Math.min((float) viewW / bmpW, (float) viewH / bmpH);
        float drawnW = bmpW * scale;
        float drawnH = bmpH * scale;
        float offX = (viewW - drawnW) / 2f;
        float offY = (viewH - drawnH) / 2f;
        float l = Math.min(selLeft, selRight);
        float r = Math.max(selLeft, selRight);
        float t = Math.min(selTop, selBottom);
        float b = Math.max(selTop, selBottom);
        int bl = clamp(Math.round((l - offX) / scale), 0, bmpW);
        int bt = clamp(Math.round((t - offY) / scale), 0, bmpH);
        int br = clamp(Math.round((r - offX) / scale), 0, bmpW);
        int bb = clamp(Math.round((b - offY) / scale), 0, bmpH);
        if (br - bl < 8 || bb - bt < 8) return null;
        return new int[]{bl, bt, br, bb};
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    /** True when a captured frame is (nearly) all black: protected screen. */
    public static boolean isMostlyBlack(int[] samplePixels) {
        if (samplePixels == null || samplePixels.length == 0) return true;
        int dark = 0;
        for (int p : samplePixels) {
            int r = (p >> 16) & 0xFF;
            int g = (p >> 8) & 0xFF;
            int b = p & 0xFF;
            if (r < 12 && g < 12 && b < 12) dark++;
        }
        return dark >= samplePixels.length * 0.98;
    }
}
