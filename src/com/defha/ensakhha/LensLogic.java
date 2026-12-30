package com.defha.ensakhha;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Pure logic for the Lens mode (no Android imports) so it can be
 * JVM-tested: word filtering, grouping words into lines, merging the
 * results of several OCR passes, reading order, and safe letter
 * corrections that never guess at meaning.
 */
public final class LensLogic {
    private LensLogic() {}

    /** One recognized word with its box in source-image pixels. */
    public static final class Word {
        public final String text;
        public final int left, top, right, bottom;
        public final float conf; // 0..100

        public Word(String text, int left, int top, int right, int bottom, float conf) {
            this.text = text == null ? "" : text;
            this.left = left; this.top = top; this.right = right; this.bottom = bottom;
            this.conf = conf;
        }

        public int width() { return Math.max(0, right - left); }
        public int height() { return Math.max(0, bottom - top); }
        public float centerX() { return (left + right) / 2f; }
        public float centerY() { return (top + bottom) / 2f; }
    }

    /** One line of text (a tappable Lens box) in source-image pixels. */
    public static final class Line {
        public final String text;
        public final int left, top, right, bottom;
        public final float conf; // mean word confidence
        public final int wordCount;

        public Line(String text, int left, int top, int right, int bottom,
                    float conf, int wordCount) {
            this.text = text;
            this.left = left; this.top = top; this.right = right; this.bottom = bottom;
            this.conf = conf;
            this.wordCount = wordCount;
        }

        public int width() { return Math.max(0, right - left); }
        public int height() { return Math.max(0, bottom - top); }
        public float centerX() { return (left + right) / 2f; }
        public float centerY() { return (top + bottom) / 2f; }
    }

    // ------------------------------------------------------------------
    // Filtering
    // ------------------------------------------------------------------

    /**
     * Drop empty/punctuation-only boxes and very-low-confidence noise,
     * but never drop a short number (phone/price/code) just for being
     * short: numeric tokens survive at a lower confidence bar.
     */
    public static List<Word> filterWords(List<Word> words) {
        List<Word> out = new ArrayList<>();
        if (words == null) return out;
        for (Word w : words) {
            String t = w.text.trim();
            if (t.isEmpty()) continue;
            if (w.width() <= 2 || w.height() <= 2) continue;
            if (!hasLetterOrDigit(t)) continue;
            boolean numeric = isMostlyNumeric(t);
            float bar = numeric ? 18f : 32f;
            // A long word at modest confidence is usually real text;
            // a 1-2 letter fragment needs to be surer.
            if (!numeric && t.length() <= 2) bar = 45f;
            if (w.conf < bar) continue;
            out.add(new Word(fixWord(t), w.left, w.top, w.right, w.bottom, w.conf));
        }
        return out;
    }

    static boolean hasLetterOrDigit(String t) {
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (Character.isLetter(c) || Character.isDigit(c)) return true;
        }
        return false;
    }

    /** True when at least 60% of the meaningful chars are digits. */
    public static boolean isMostlyNumeric(String t) {
        int digits = 0, letters = 0;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (isDigitAny(c)) digits++;
            else if (Character.isLetter(c)) letters++;
        }
        return digits > 0 && digits >= letters * 1.5;
    }

    static boolean isDigitAny(char c) {
        return (c >= '0' && c <= '9') || (c >= '٠' && c <= '٩')
                || (c >= '۰' && c <= '۹');
    }

    // ------------------------------------------------------------------
    // Safe corrections (no meaning guessing)
    // ------------------------------------------------------------------

    /**
     * Fix only unambiguous OCR letter confusions inside a token whose
     * nature is already clear: digit look-alikes inside a mostly-digit
     * token, and digit intruders inside a mostly-letter token. Arabic
     * letter shapes (ة/ه, ي/ى, ...) are never "corrected" — that would
     * be guessing at meaning.
     */
    public static String fixWord(String t) {
        if (t == null) return "";
        String s = t.trim()
                .replace("�", "")
                .replaceAll("[\\u0000-\\u001F\\u007F]", "");
        if (s.isEmpty()) return s;
        if (isMostlyNumeric(s)) {
            StringBuilder sb = new StringBuilder(s.length());
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                switch (c) {
                    case 'O': case 'o': case 'Q': case 'D': sb.append('0'); break;
                    case 'l': case 'I': case '|': case '!': sb.append('1'); break;
                    case 'Z': sb.append('2'); break;
                    case 'S': case '$': sb.append('5'); break;
                    case 'G': sb.append('6'); break;
                    case 'B': sb.append('8'); break;
                    case 'g': case 'q': sb.append('9'); break;
                    default: sb.append(c);
                }
            }
            return sb.toString();
        }
        // Mostly letters: a 0/1 squeezed between letters is o/l.
        int letters = 0;
        for (int i = 0; i < s.length(); i++) {
            if (Character.isLetter(s.charAt(i))) letters++;
        }
        if (letters >= 3) {
            char[] ch = s.toCharArray();
            for (int i = 0; i < ch.length; i++) {
                if (ch[i] != '0' && ch[i] != '1') continue;
                // Letter on both sides of this digit run (e.g. He11o).
                boolean letterBefore = i > 0 && Character.isLetter(ch[i - 1]);
                int j = i;
                while (j < ch.length && (ch[j] == '0' || ch[j] == '1')) j++;
                boolean letterAfter = j < ch.length && Character.isLetter(ch[j]);
                if (letterBefore && letterAfter) {
                    ch[i] = ch[i] == '0' ? 'o' : 'l';
                }
            }
            s = new String(ch);
        }
        return s;
    }

    /** Join words of a line: single spaces, no space before punctuation. */
    static String joinWords(List<Word> words) {
        StringBuilder sb = new StringBuilder();
        for (Word w : words) {
            String t = w.text.trim();
            if (t.isEmpty()) continue;
            if (sb.length() > 0 && !startsWithClosingPunct(t)) sb.append(' ');
            sb.append(t);
        }
        return sb.toString().replaceAll(" +", " ").trim();
    }

    private static boolean startsWithClosingPunct(String t) {
        char c = t.charAt(0);
        return ".,;:!?؟،؛%)]}»".indexOf(c) >= 0;
    }

    // ------------------------------------------------------------------
    // Grouping words into lines
    // ------------------------------------------------------------------

    /**
     * Cluster words into lines by vertical overlap, then order each
     * line right-to-left when it is mostly Arabic, left-to-right
     * otherwise. Lines come back in reading order (top to bottom;
     * side-by-side lines follow the dominant script direction).
     */
    public static List<Line> groupIntoLines(List<Word> words) {
        List<Line> lines = new ArrayList<>();
        if (words == null || words.isEmpty()) return lines;
        List<Word> sorted = new ArrayList<>(words);
        Collections.sort(sorted, new Comparator<Word>() {
            @Override public int compare(Word a, Word b) {
                int c = Float.compare(a.centerY(), b.centerY());
                return c != 0 ? c : Integer.compare(a.left, b.left);
            }
        });
        List<List<Word>> clusters = new ArrayList<>();
        for (Word w : sorted) {
            List<Word> best = null;
            float bestOverlap = 0f;
            for (List<Word> cluster : clusters) {
                int top = Integer.MAX_VALUE, bottom = Integer.MIN_VALUE;
                for (Word o : cluster) {
                    top = Math.min(top, o.top);
                    bottom = Math.max(bottom, o.bottom);
                }
                int overlap = Math.min(bottom, w.bottom) - Math.max(top, w.top);
                float ratio = overlap / (float) Math.max(1,
                        Math.min(bottom - top, w.height()));
                // Also require the word not to be far below the cluster.
                if (ratio > bestOverlap && ratio >= 0.4f) {
                    bestOverlap = ratio;
                    best = cluster;
                }
            }
            if (best == null) {
                best = new ArrayList<>();
                clusters.add(best);
            }
            best.add(w);
        }
        for (List<Word> cluster : clusters) {
            lines.add(makeLine(cluster));
        }
        return sortReadingOrder(lines);
    }

    private static Line makeLine(List<Word> cluster) {
        boolean rtl = isMostlyArabic(cluster);
        List<Word> ordered = new ArrayList<>(cluster);
        Collections.sort(ordered, new Comparator<Word>() {
            @Override public int compare(Word a, Word b) {
                return rtl ? Integer.compare(b.left, a.left)
                        : Integer.compare(a.left, b.left);
            }
        });
        int left = Integer.MAX_VALUE, top = Integer.MAX_VALUE;
        int right = Integer.MIN_VALUE, bottom = Integer.MIN_VALUE;
        float confSum = 0f;
        for (Word w : cluster) {
            left = Math.min(left, w.left);
            top = Math.min(top, w.top);
            right = Math.max(right, w.right);
            bottom = Math.max(bottom, w.bottom);
            confSum += w.conf;
        }
        return new Line(joinWords(ordered), left, top, right, bottom,
                cluster.isEmpty() ? 0f : confSum / cluster.size(), cluster.size());
    }

    static boolean isMostlyArabic(List<Word> words) {
        int arabic = 0, latin = 0;
        for (Word w : words) {
            for (int i = 0; i < w.text.length(); i++) {
                char c = w.text.charAt(i);
                if (c >= '؀' && c <= 'ۿ') arabic++;
                else if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')) latin++;
            }
        }
        return arabic > latin;
    }

    /** Top-to-bottom; lines sharing a row follow script direction. */
    public static List<Line> sortReadingOrder(List<Line> lines) {
        List<Line> out = new ArrayList<>(lines);
        Collections.sort(out, new Comparator<Line>() {
            @Override public int compare(Line a, Line b) {
                int overlap = Math.min(a.bottom, b.bottom) - Math.max(a.top, b.top);
                float ratio = overlap / (float) Math.max(1,
                        Math.min(a.height(), b.height()));
                if (ratio >= 0.5f) {
                    // Same visual row: Arabic reads right first.
                    boolean rtl = TextTools.containsArabic(a.text)
                            || TextTools.containsArabic(b.text);
                    return rtl ? Float.compare(b.centerX(), a.centerX())
                            : Float.compare(a.centerX(), b.centerX());
                }
                return Float.compare(a.centerY(), b.centerY());
            }
        });
        return out;
    }

    // ------------------------------------------------------------------
    // Merging several OCR passes
    // ------------------------------------------------------------------

    /**
     * Merge word boxes from several passes. Overlapping boxes are the
     * same word seen twice: keep the better one (confidence, with a
     * small bonus for a longer reading). Non-overlapping words from
     * any pass survive, which is how numbers missed by one pass get
     * recovered by another.
     */
    public static List<Word> mergeWords(List<List<Word>> passes) {
        List<Word> kept = new ArrayList<>();
        if (passes == null) return kept;
        for (List<Word> pass : passes) {
            if (pass == null) continue;
            for (Word cand : pass) {
                int clash = -1;
                float clashIou = 0f;
                for (int i = 0; i < kept.size(); i++) {
                    float iou = iou(cand, kept.get(i));
                    if (iou > clashIou) { clashIou = iou; clash = i; }
                }
                if (clash >= 0 && clashIou >= 0.3f) {
                    if (score(cand) > score(kept.get(clash))) {
                        kept.set(clash, cand);
                    }
                } else {
                    kept.add(cand);
                }
            }
        }
        return kept;
    }

    private static float score(Word w) {
        // Confidence dominates; a slightly longer reading of the same
        // box (e.g. "250" vs "25") wins ties.
        return w.conf + Math.min(12, w.text.trim().length() * 2);
    }

    static float iou(Word a, Word b) {
        int l = Math.max(a.left, b.left);
        int t = Math.max(a.top, b.top);
        int r = Math.min(a.right, b.right);
        int bo = Math.min(a.bottom, b.bottom);
        if (r <= l || bo <= t) return 0f;
        float inter = (float) (r - l) * (bo - t);
        float union = (float) a.width() * a.height()
                + (float) b.width() * b.height() - inter;
        return union <= 0 ? 0f : inter / union;
    }

    /** Full pipeline: filter each pass, merge, group into lines. */
    public static List<Line> linesFromPasses(List<List<Word>> passes) {
        List<List<Word>> filtered = new ArrayList<>();
        if (passes != null) {
            for (List<Word> pass : passes) filtered.add(filterWords(pass));
        }
        return groupIntoLines(mergeWords(filtered));
    }

    /** All lines as plain text in reading order. */
    public static String linesToText(List<Line> lines) {
        StringBuilder sb = new StringBuilder();
        if (lines != null) {
            for (Line l : lines) {
                if (l.text.trim().isEmpty()) continue;
                if (sb.length() > 0) sb.append('\n');
                sb.append(l.text.trim());
            }
        }
        return sb.toString();
    }

    /** Text of the selected line indexes, in reading order. */
    public static String selectedText(List<Line> lines, boolean[] selected) {
        StringBuilder sb = new StringBuilder();
        if (lines != null && selected != null) {
            for (int i = 0; i < lines.size() && i < selected.length; i++) {
                if (!selected[i]) continue;
                if (sb.length() > 0) sb.append('\n');
                sb.append(lines.get(i).text.trim());
            }
        }
        return sb.toString();
    }

    public static float meanConfidence(List<Line> lines) {
        if (lines == null || lines.isEmpty()) return 0f;
        float sum = 0f;
        int words = 0;
        for (Line l : lines) {
            sum += l.conf * Math.max(1, l.wordCount);
            words += Math.max(1, l.wordCount);
        }
        return words == 0 ? 0f : sum / words;
    }
}
