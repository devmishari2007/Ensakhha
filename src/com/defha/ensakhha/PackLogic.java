package com.defha.ensakhha;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure logic for translation-pack download progress and the
 * export/import manifest (no Android imports) so it can be JVM-tested.
 *
 * Manifest format (manifest.txt inside Ensakhha-packs.zip):
 *   ENSAKHHA-PACKS 1
 *   app=1.1
 *   lang=ar
 *   file=models/ar_en/25/merged_dict_ar_en_both.bin|12345678|sha256hex
 *   lang=tr
 *   file=...
 */
public final class PackLogic {
    private PackLogic() {}

    /** Approximate size of one ML Kit translate pack. */
    public static final long APPROX_PACK_BYTES = 30L * 1024 * 1024;

    public static final class FileEntry {
        public final String lang;
        public final String path;   // zip entry path
        public final long size;
        public final String sha256; // lowercase hex

        public FileEntry(String lang, String path, long size, String sha256) {
            this.lang = lang;
            this.path = path;
            this.size = size;
            this.sha256 = sha256;
        }
    }

    public static final class Manifest {
        public String appVersion = "";
        public final List<String> languages = new ArrayList<>();
        public final List<FileEntry> files = new ArrayList<>();

        public List<FileEntry> filesFor(String lang) {
            List<FileEntry> out = new ArrayList<>();
            for (FileEntry f : files) if (f.lang.equals(lang)) out.add(f);
            return out;
        }

        public long totalBytes() {
            long n = 0;
            for (FileEntry f : files) n += f.size;
            return n;
        }
    }

    public static String buildManifest(String appVersion, List<FileEntry> files) {
        StringBuilder sb = new StringBuilder();
        sb.append("ENSAKHHA-PACKS 1\n");
        sb.append("app=").append(appVersion).append('\n');
        String currentLang = null;
        for (FileEntry f : files) {
            if (!f.lang.equals(currentLang)) {
                currentLang = f.lang;
                sb.append("lang=").append(currentLang).append('\n');
            }
            sb.append("file=").append(f.path).append('|')
                    .append(f.size).append('|').append(f.sha256).append('\n');
        }
        return sb.toString();
    }

    /** Parse and validate a manifest; throws IllegalArgumentException. */
    public static Manifest parseManifest(String text) {
        if (text == null) throw new IllegalArgumentException("empty manifest");
        String[] lines = text.replace("\r\n", "\n").split("\n");
        if (lines.length == 0 || !"ENSAKHHA-PACKS 1".equals(lines[0].trim())) {
            throw new IllegalArgumentException("bad header");
        }
        Manifest m = new Manifest();
        String lang = null;
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("app=")) {
                m.appVersion = line.substring(4).trim();
            } else if (line.startsWith("lang=")) {
                lang = line.substring(5).trim();
                if (!lang.matches("[a-z]{2,3}")) {
                    throw new IllegalArgumentException("bad lang: " + lang);
                }
                if (!m.languages.contains(lang)) m.languages.add(lang);
            } else if (line.startsWith("file=")) {
                if (lang == null) throw new IllegalArgumentException("file before lang");
                String[] parts = line.substring(5).split("\\|", -1);
                if (parts.length != 3) throw new IllegalArgumentException("bad file line");
                String path = parts[0].trim();
                if (!isSafeEntryPath(path)) {
                    throw new IllegalArgumentException("unsafe path: " + path);
                }
                long size;
                try {
                    size = Long.parseLong(parts[1].trim());
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("bad size");
                }
                String sha = parts[2].trim().toLowerCase();
                if (size <= 0 || !sha.matches("[0-9a-f]{64}")) {
                    throw new IllegalArgumentException("bad size/hash");
                }
                m.files.add(new FileEntry(lang, path, size, sha));
            } else {
                throw new IllegalArgumentException("unknown line: " + line);
            }
        }
        if (m.languages.isEmpty() || m.files.isEmpty()) {
            throw new IllegalArgumentException("no packs in manifest");
        }
        for (String l : m.languages) {
            if (m.filesFor(l).isEmpty()) {
                throw new IllegalArgumentException("lang without files: " + l);
            }
        }
        return m;
    }

    /** Zip entry must stay inside models/ and never escape upward. */
    public static boolean isSafeEntryPath(String path) {
        if (path == null || path.isEmpty()) return false;
        if (path.startsWith("/") || path.contains("\\")) return false;
        if (!path.startsWith("models/")) return false;
        for (String seg : path.split("/")) {
            if (seg.equals("..") || seg.equals(".") || seg.isEmpty()) return false;
        }
        return true;
    }

    /**
     * ML Kit stores each non-English pack as an English-pair model
     * directory, e.g. Arabic -> "ar_en", French -> "en_fr"
     * (alphabetically sorted pair; Hebrew uses legacy "iw").
     */
    public static String pairDirName(String langCode) {
        if (langCode == null || "en".equals(langCode)) return null;
        String other = "he".equals(langCode) ? "iw" : langCode;
        return other.compareTo("en") < 0 ? other + "_en" : "en_" + other;
    }

    // ------------------------------------------------------------------
    // Progress math
    // ------------------------------------------------------------------

    /** Percent 0..100; uses the real total when known, else the ~30MB estimate. */
    public static int percent(long downloaded, long total) {
        long denom = total > 0 ? total : APPROX_PACK_BYTES;
        if (downloaded <= 0) return 0;
        long pct = downloaded * 100 / denom;
        if (pct > 99 && total <= 0) pct = 99; // estimate: never claim done
        return (int) Math.max(0, Math.min(100, pct));
    }

    public static long remaining(long downloaded, long total) {
        long denom = total > 0 ? total : APPROX_PACK_BYTES;
        return Math.max(0, denom - Math.max(0, downloaded));
    }

    /** "12.4" style megabytes with one decimal, Arabic-Indic digits. */
    public static String mb(long bytes) {
        double v = Math.max(0, bytes) / (1024.0 * 1024.0);
        String s = String.format(java.util.Locale.US, "%.1f", v);
        return arabicDigits(s);
    }

    public static String arabicDigits(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '0' && c <= '9') sb.append((char) ('٠' + (c - '0')));
            else if (c == '.') sb.append('٫');
            else sb.append(c);
        }
        return sb.toString();
    }

    public static String arabicNumber(long n) {
        return arabicDigits(String.valueOf(n));
    }
}
