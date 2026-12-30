package com.defha.ensakhha;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Pure translation-routing logic (no Android imports) so it can be
 * JVM-tested: offline/online route choice, language swap, script-based
 * source suggestion, splitting long text for the online service, and
 * parsing that service's JSON (including its quota/error shapes).
 *
 * Online service: MyMemory (api.mymemory.translated.net/get), a public
 * translation-memory API usable without a key. Official limits
 * (mymemory.translated.net/doc/usagelimits.php + spec.php): anonymous
 * free use 5,000 chars/day, max 500 bytes per query. We only ever send
 * text the user explicitly asked to translate online — never images.
 */
public final class TranslateLogic {
    private TranslateLogic() {}

    public static final int ONLINE_MAX_BYTES_PER_QUERY = 450; // < 500 spec
    public static final int ONLINE_DAILY_CHAR_LIMIT = 5000;   // anonymous

    public enum Route {
        /** Both packs on device: translate offline, no connection. */
        OFFLINE,
        /** Pack missing but internet available: offer online or download. */
        ONLINE_OFFER,
        /** Pack missing and no internet: explain, offer download/import. */
        NO_PACK_NO_NET,
        /** Source == target. */
        SAME_LANGUAGE
    }

    /** English is ML Kit's pivot and always counts as downloaded. */
    public static boolean packReady(String code, boolean downloaded) {
        return "en".equals(code) || downloaded;
    }

    public static Route decideRoute(String src, String dst,
                                    boolean srcDownloaded, boolean dstDownloaded,
                                    boolean online) {
        if (src != null && src.equals(dst)) return Route.SAME_LANGUAGE;
        if (packReady(src, srcDownloaded) && packReady(dst, dstDownloaded)) {
            return Route.OFFLINE;
        }
        return online ? Route.ONLINE_OFFER : Route.NO_PACK_NO_NET;
    }

    /** Languages that still need a pack for this pair (never English). */
    public static List<String> missingPacks(String src, String dst,
                                            boolean srcDownloaded,
                                            boolean dstDownloaded) {
        List<String> out = new ArrayList<>();
        if (!packReady(src, srcDownloaded)) out.add(src);
        if (!packReady(dst, dstDownloaded) && !dst.equals(src)) out.add(dst);
        return out;
    }

    /** Swap pair + texts. Returns {src, dst, srcText, dstText}. */
    public static String[] swapped(String src, String dst,
                                   String srcText, String dstText) {
        return new String[]{dst, src,
                dstText == null ? "" : dstText,
                srcText == null ? "" : srcText};
    }

    // ---- Script-based source suggestion (never forced) ----

    /**
     * Suggests a {src, dst} pair from the text's dominant script, or
     * null when the current pair already fits. The UI shows this as a
     * tappable suggestion only; it never changes languages by itself.
     */
    public static String[] suggestPair(String text, String curSrc, String curDst) {
        String detected = detectScriptLanguage(text);
        if (detected == null || detected.equals(curSrc)) return null;
        // Arabic-script text while source is another Arabic-script
        // language (fa/ur) is plausible as-is; don't nag.
        if ("ar".equals(detected)
                && ("fa".equals(curSrc) || "ur".equals(curSrc))) return null;
        String dst = curDst;
        if (detected.equals(dst)) {
            // Flip to the previous source if sensible, else ar<->en.
            dst = (curSrc != null && !curSrc.equals(detected))
                    ? curSrc
                    : ("ar".equals(detected) ? "en" : "ar");
        }
        if (detected.equals(dst)) dst = "ar".equals(detected) ? "en" : "ar";
        return new String[]{detected, dst};
    }

    /** Dominant-script language guess, or null when unclear/too short. */
    public static String detectScriptLanguage(String text) {
        if (text == null) return null;
        int arabic = 0, latin = 0, cyrillic = 0, hebrew = 0, greek = 0;
        int cjk = 0, kana = 0, hangul = 0, devanagari = 0, thai = 0, georgian = 0;
        int bengali = 0, tamil = 0, telugu = 0, kannada = 0, gujarati = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= 0x0600 && c <= 0x06FF) arabic++;
            else if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')
                    || (c >= 0x00C0 && c <= 0x024F)) latin++;
            else if (c >= 0x0400 && c <= 0x04FF) cyrillic++;
            else if (c >= 0x0590 && c <= 0x05FF) hebrew++;
            else if (c >= 0x0370 && c <= 0x03FF) greek++;
            else if (c >= 0x3040 && c <= 0x30FF) kana++;
            else if (c >= 0xAC00 && c <= 0xD7AF) hangul++;
            else if (c >= 0x4E00 && c <= 0x9FFF) cjk++;
            else if (c >= 0x0900 && c <= 0x097F) devanagari++;
            else if (c >= 0x0E00 && c <= 0x0E7F) thai++;
            else if (c >= 0x10A0 && c <= 0x10FF) georgian++;
            else if (c >= 0x0980 && c <= 0x09FF) bengali++;
            else if (c >= 0x0B80 && c <= 0x0BFF) tamil++;
            else if (c >= 0x0C00 && c <= 0x0C7F) telugu++;
            else if (c >= 0x0C80 && c <= 0x0CFF) kannada++;
            else if (c >= 0x0A80 && c <= 0x0AFF) gujarati++;
        }
        int[] counts = {arabic, latin, cyrillic, hebrew, greek, kana, hangul,
                cjk, devanagari, thai, georgian, bengali, tamil, telugu,
                kannada, gujarati};
        String[] codes = {"ar", "en", "ru", "he", "el", "ja", "ko",
                "zh", "hi", "th", "ka", "bn", "ta", "te", "kn", "gu"};
        int best = -1, bestCount = 0, total = 0;
        for (int i = 0; i < counts.length; i++) {
            total += counts[i];
            if (counts[i] > bestCount) { bestCount = counts[i]; best = i; }
        }
        if (best < 0 || bestCount < 3 || bestCount * 2 < total) return null;
        return codes[best];
    }

    // ---- Splitting long text for the online service ----

    public static final class Chunk {
        public final String text;
        /** Separator to re-attach after this chunk's translation. */
        public final String sepAfter;
        Chunk(String text, String sepAfter) {
            this.text = text;
            this.sepAfter = sepAfter;
        }
    }

    /**
     * Splits text into chunks of at most maxBytes UTF-8 bytes, preferring
     * paragraph, then sentence, then word boundaries. Joining chunk texts
     * with their separators reproduces the input (modulo trimmed spaces
     * at split points, which the separator preserves).
     */
    public static List<Chunk> splitForOnline(String text, int maxBytes) {
        List<Chunk> out = new ArrayList<>();
        if (text == null || text.trim().isEmpty()) return out;
        // First split keeping paragraph separators.
        List<Chunk> paras = splitKeeping(text, "\n");
        for (Chunk para : paras) {
            splitPiece(para.text, para.sepAfter, maxBytes, out);
        }
        return out;
    }

    private static List<Chunk> splitKeeping(String text, String sep) {
        List<Chunk> out = new ArrayList<>();
        int start = 0;
        while (true) {
            int idx = text.indexOf(sep, start);
            if (idx < 0) {
                out.add(new Chunk(text.substring(start), ""));
                break;
            }
            out.add(new Chunk(text.substring(start, idx), sep));
            start = idx + sep.length();
        }
        return out;
    }

    private static void splitPiece(String piece, String sepAfter,
                                   int maxBytes, List<Chunk> out) {
        if (piece.trim().isEmpty()) {
            if (!out.isEmpty()) {
                Chunk last = out.remove(out.size() - 1);
                out.add(new Chunk(last.text, last.sepAfter + piece + sepAfter));
            } else if (!piece.isEmpty() || !sepAfter.isEmpty()) {
                // Leading blank lines: attach to next chunk via a marker
                // chunk with empty text is confusing; keep as separator of
                // a zero-length chunk the caller skips when translating.
                out.add(new Chunk("", piece + sepAfter));
            }
            return;
        }
        if (utf8Bytes(piece) <= maxBytes) {
            out.add(new Chunk(piece, sepAfter));
            return;
        }
        // Sentence split.
        List<Chunk> sentences = splitSentences(piece);
        if (sentences.size() > 1) {
            for (int i = 0; i < sentences.size(); i++) {
                Chunk s = sentences.get(i);
                String sep = s.sepAfter + (i == sentences.size() - 1 ? sepAfter : "");
                splitPiece(s.text, sep, maxBytes, out);
            }
            return;
        }
        // Word split, packing greedily.
        String[] words = piece.split(" ", -1);
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < words.length; i++) {
            String word = words[i];
            String candidate = cur.length() == 0 ? word : cur + " " + word;
            if (utf8Bytes(candidate) <= maxBytes) {
                cur.setLength(0);
                cur.append(candidate);
            } else {
                if (cur.length() > 0) {
                    out.add(new Chunk(cur.toString(), " "));
                    cur.setLength(0);
                }
                if (utf8Bytes(word) <= maxBytes) {
                    cur.append(word);
                } else {
                    // One huge word: hard-split by code points.
                    List<String> parts = hardSplit(word, maxBytes);
                    for (int j = 0; j < parts.size() - 1; j++) {
                        out.add(new Chunk(parts.get(j), ""));
                    }
                    cur.append(parts.get(parts.size() - 1));
                }
            }
        }
        if (cur.length() > 0) out.add(new Chunk(cur.toString(), sepAfter));
    }

    private static List<Chunk> splitSentences(String piece) {
        List<Chunk> out = new ArrayList<>();
        int start = 0;
        for (int i = 0; i < piece.length(); i++) {
            char c = piece.charAt(i);
            if (c == '.' || c == '!' || c == '?' || c == '؟' || c == '۔'
                    || c == ';' || c == '؛') {
                int end = i + 1;
                int sepEnd = end;
                while (sepEnd < piece.length() && piece.charAt(sepEnd) == ' ') sepEnd++;
                if (sepEnd > end || end == piece.length()) {
                    out.add(new Chunk(piece.substring(start, end),
                            piece.substring(end, sepEnd)));
                    start = sepEnd;
                    i = sepEnd - 1;
                }
            }
        }
        if (start < piece.length()) {
            out.add(new Chunk(piece.substring(start), ""));
        } else if (out.isEmpty()) {
            out.add(new Chunk(piece, ""));
        }
        return out;
    }

    private static List<String> hardSplit(String word, int maxBytes) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        int curBytes = 0;
        for (int i = 0; i < word.length();) {
            int cp = word.codePointAt(i);
            int n = Character.charCount(cp);
            int b = utf8Bytes(new String(Character.toChars(cp)));
            if (curBytes + b > maxBytes && cur.length() > 0) {
                out.add(cur.toString());
                cur.setLength(0);
                curBytes = 0;
            }
            cur.appendCodePoint(cp);
            curBytes += b;
            i += n;
        }
        if (cur.length() > 0) out.add(cur.toString());
        return out;
    }

    public static int utf8Bytes(String s) {
        return s == null ? 0 : s.getBytes(StandardCharsets.UTF_8).length;
    }

    // ---- MyMemory response parsing ----

    public static final class Parsed {
        public final boolean ok;
        public final String text;        // translation when ok
        public final String errorKind;   // QUOTA / INVALID / SERVICE / EMPTY
        public final String messageAr;   // user-facing Arabic message
        private Parsed(boolean ok, String text, String kind, String msg) {
            this.ok = ok;
            this.text = text;
            this.errorKind = kind;
            this.messageAr = msg;
        }
        static Parsed ok(String text) { return new Parsed(true, text, null, null); }
        static Parsed err(String kind, String msg) {
            return new Parsed(false, null, kind, msg);
        }
    }

    /** ML Kit code -> MyMemory langpair code. */
    public static String myMemoryLang(String code) {
        if (code == null) return "";
        if ("zh".equals(code)) return "zh-CN";
        return code;
    }

    /**
     * Parses a MyMemory /get JSON body. The service reports quota and
     * errors inside HTTP 200 bodies, and its responseData pick can be a
     * poor translation-memory match, so candidates from matches[] are
     * scored by match, quality, exact segment, and expected script.
     */
    public static Parsed parseMyMemory(String json, String query, String dst) {
        if (json == null || json.trim().isEmpty()) {
            return Parsed.err("SERVICE",
                    "لم ترد خدمة الترجمة. تحقق من الاتصال وحاول مجددًا، أو نزّل الحزمة للترجمة أوفلاين.");
        }
        String status = jsonString(json, "responseStatus");
        if (status == null) {
            // responseStatus may be a bare number.
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("\"responseStatus\"\\s*:\\s*(\\d+)").matcher(json);
            if (m.find()) status = m.group(1);
        }
        boolean quota = json.contains("\"quotaFinished\":true")
                || json.contains("\"quotaFinished\": true");
        String responseText = jsonString(json, "translatedText");
        String upper = (responseText == null ? "" : responseText).toUpperCase();
        if (quota || "429".equals(status)
                || upper.contains("YOU USED ALL AVAILABLE FREE TRANSLATIONS")
                || upper.contains("QUERY LENGTH LIMIT")) {
            return Parsed.err("QUOTA",
                    "انتهى حد الترجمة المجانية بالإنترنت لهذا اليوم. نزّل حزمة اللغة مرة واحدة ثم ترجم أوفلاين بلا حد.");
        }
        if ("403".equals(status) || upper.contains("INVALID EMAIL")
                || upper.contains("INVALID LANGUAGE")) {
            return Parsed.err("INVALID",
                    "رفضت خدمة الترجمة هذا الطلب. جرّب لغة أخرى، أو نزّل الحزمة للترجمة أوفلاين.");
        }
        if (status != null && !"200".equals(status)) {
            return Parsed.err("SERVICE",
                    "تعذّرت الترجمة بالإنترنت الآن. حاول لاحقًا، أو نزّل الحزمة للترجمة أوفلاين.");
        }

        String best = null;
        double bestScore = -1e9;
        for (String obj : jsonObjects(json, "matches")) {
            String translation = jsonString(obj, "translation");
            if (translation == null || translation.trim().isEmpty()) continue;
            String target = jsonString(obj, "target");
            if (target != null && !targetBaseMatches(target, dst)) continue;
            double match = jsonNumber(obj, "match", 0);
            double quality = jsonNumber(obj, "quality", 0);
            String segment = jsonString(obj, "segment");
            double score = match * 100 + quality * 0.3;
            if (segment != null && query != null
                    && normalize(segment).equals(normalize(query))) score += 20;
            int script = scriptScore(translation, dst);
            score += script;
            if (quality <= 0 && match < 1.0) score -= 25; // junk TM entries
            if (score > bestScore) {
                bestScore = score;
                best = translation;
            }
        }
        if (best != null && bestScore > 0) return Parsed.ok(cleanResult(best));
        if (responseText != null && !responseText.trim().isEmpty()
                && scriptScore(responseText, dst) >= 0) {
            return Parsed.ok(cleanResult(responseText));
        }
        if (best != null) return Parsed.ok(cleanResult(best));
        return Parsed.err("EMPTY",
                "لم تجد خدمة الترجمة نتيجة لهذا النص. نزّل حزمة اللغة للترجمة أوفلاين.");
    }

    private static boolean targetBaseMatches(String target, String dst) {
        String base = target.split("-")[0].toLowerCase();
        String want = myMemoryLang(dst).split("-")[0].toLowerCase();
        if (base.equals(want)) return true;
        // Legacy Hebrew code.
        return ("iw".equals(base) && "he".equals(want))
                || ("he".equals(base) && "iw".equals(want));
    }

    /** +15 when the text uses the target script, -60 when it clearly doesn't. */
    static int scriptScore(String text, String dst) {
        String expected = expectedScript(dst);
        if (expected == null) return 0;
        String detected = detectScriptLanguage(text);
        if (detected == null) {
            // Numbers/short text: neutral unless letters of another script.
            return 0;
        }
        if (expected.equals(detected)) return 15;
        // Arabic-script languages share the script.
        if ("ar".equals(expected) && "ar".equals(detected)) return 15;
        return -60;
    }

    private static String expectedScript(String dst) {
        if (dst == null) return null;
        switch (dst) {
            case "ar": case "fa": case "ur": return "ar";
            case "he": return "he";
            case "ru": case "uk": case "bg": case "mk": case "be": return "ru";
            case "el": return "el";
            case "zh": return "zh";
            case "ja": return "ja";
            case "ko": return "ko";
            case "hi": case "mr": return "hi";
            case "th": return "th";
            case "ka": return "ka";
            case "bn": return "bn";
            case "ta": return "ta";
            case "te": return "te";
            case "kn": return "kn";
            case "gu": return "gu";
            default: return null; // Latin-script and others: no check
        }
    }

    private static String normalize(String s) {
        return s.trim().replaceAll("\\s+", " ").toLowerCase();
    }

    private static String cleanResult(String s) {
        String t = s.trim();
        // TM entries sometimes carry surrounding quotes from corpora.
        if (t.length() > 2
                && ((t.startsWith("\"") && t.endsWith("\""))
                        || (t.startsWith("'") && t.endsWith("'")))) {
            t = t.substring(1, t.length() - 1).trim();
        }
        return t;
    }

    // Minimal JSON field extraction (enough for this API's shape).

    static String jsonString(String json, String key) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\"" + key + "\"\\s*:\\s*\"").matcher(json);
        if (!m.find()) return null;
        StringBuilder out = new StringBuilder();
        int i = m.end();
        while (i < json.length()) {
            char c = json.charAt(i);
            if (c == '\\' && i + 1 < json.length()) {
                char e = json.charAt(i + 1);
                switch (e) {
                    case 'n': out.append('\n'); i += 2; break;
                    case 't': out.append('\t'); i += 2; break;
                    case 'r': out.append('\r'); i += 2; break;
                    case 'b': out.append('\b'); i += 2; break;
                    case 'f': out.append('\f'); i += 2; break;
                    case 'u':
                        if (i + 5 < json.length()) {
                            try {
                                out.append((char) Integer.parseInt(
                                        json.substring(i + 2, i + 6), 16));
                            } catch (NumberFormatException ex) {
                                out.append('?');
                            }
                            i += 6;
                        } else {
                            i = json.length();
                        }
                        break;
                    default: out.append(e); i += 2; break;
                }
            } else if (c == '"') {
                return out.toString();
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    static double jsonNumber(String json, String key, double fallback) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\"" + key + "\"\\s*:\\s*\"?(-?[0-9]+(?:\\.[0-9]+)?)\"?")
                .matcher(json);
        if (!m.find()) return fallback;
        try {
            return Double.parseDouble(m.group(1));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** Top-level objects inside the named JSON array. */
    static List<String> jsonObjects(String json, String arrayKey) {
        List<String> out = new ArrayList<>();
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\"" + arrayKey + "\"\\s*:\\s*\\[").matcher(json);
        if (!m.find()) return out;
        int i = m.end();
        while (i < json.length()) {
            char c = json.charAt(i);
            if (c == ']') break;
            if (c == '{') {
                int depth = 0;
                boolean inStr = false;
                int start = i;
                while (i < json.length()) {
                    char ch = json.charAt(i);
                    if (inStr) {
                        if (ch == '\\') i++;
                        else if (ch == '"') inStr = false;
                    } else if (ch == '"') inStr = true;
                    else if (ch == '{') depth++;
                    else if (ch == '}') {
                        depth--;
                        if (depth == 0) { i++; break; }
                    }
                    i++;
                }
                out.add(json.substring(start, Math.min(i, json.length())));
            } else {
                i++;
            }
        }
        return out;
    }
}
