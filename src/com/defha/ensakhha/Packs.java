package com.defha.ensakhha;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Export/import of downloaded ML Kit translation packs so a user can
 * send packs to a friend who has no internet.
 *
 * Storage layout (verified against the bundled ML Kit 17.0.3 code):
 *   getNoBackupFilesDir()/com.google.mlkit.translate.models/
 *     ar_en/<version>/...model files...
 *     en_fr/<version>/...
 * English is the pivot language and has no downloadable pack.
 * Export zips those pair directories plus our manifest with SHA-256
 * per file; import verifies the manifest and every hash BEFORE
 * extracting anything, then the caller verifies each language with
 * ML Kit's isModelDownloaded and a short test translation.
 */
public final class Packs {
    private Packs() {}

    public interface Progress {
        void onProgress(String stage);
        void onDone(boolean ok, String message, String details);
    }

    public interface ImportProgress {
        void onProgress(String stage);
        /** languages = manifest languages extracted (verify them next). */
        void onDone(boolean ok, String message, String details,
                    List<String> languages);
    }

    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    public static final String APP_VERSION = "1.1";

    public static File modelRoot(Context ctx) {
        return new File(ctx.getNoBackupFilesDir(),
                "com.google.mlkit.translate.models");
    }

    public static File packDir(Context ctx, String langCode) {
        String pair = PackLogic.pairDirName(langCode);
        return pair == null ? null : new File(modelRoot(ctx), pair);
    }

    /** True when the pack directory exists with real model files. */
    public static boolean hasPackFiles(Context ctx, String langCode) {
        File dir = packDir(ctx, langCode);
        return dir != null && dir.isDirectory() && dirSize(dir) > 1024 * 1024;
    }

    public static long dirSize(File f) {
        if (f == null || !f.exists()) return 0;
        if (f.isFile()) return f.length();
        long n = 0;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) n += dirSize(k);
        return n;
    }

    private static void collectFiles(File dir, File base, List<File> out) {
        File[] kids = dir.listFiles();
        if (kids == null) return;
        List<File> sorted = new ArrayList<>();
        Collections.addAll(sorted, kids);
        Collections.sort(sorted, (a, b) -> a.getName().compareTo(b.getName()));
        for (File k : sorted) {
            if (k.isDirectory()) collectFiles(k, base, out);
            else if (k.length() > 0) out.add(k);
        }
    }

    private static String relativePath(File base, File f) {
        String basePath = base.getAbsolutePath();
        String path = f.getAbsolutePath();
        if (path.startsWith(basePath)) {
            path = path.substring(basePath.length());
            if (path.startsWith("/")) path = path.substring(1);
        }
        return path;
    }

    static String sha256Hex(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new BufferedInputStream(new FileInputStream(f))) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        return hex(md.digest());
    }

    static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) sb.append(String.format("%02x", b & 0xFF));
        return sb.toString();
    }

    /**
     * Write Ensakhha-packs.zip content for the given languages to out.
     * Runs in the background; out is closed by this method.
     */
    public static void exportPacks(Context ctx, List<String> langCodes,
                                   OutputStream out, Progress cb) {
        Context app = ctx.getApplicationContext();
        EXEC.execute(() -> {
            try {
                List<PackLogic.FileEntry> entries = new ArrayList<>();
                List<File> files = new ArrayList<>();
                List<String> missing = new ArrayList<>();
                for (String code : langCodes) {
                    if ("en".equals(code)) continue; // pivot, no pack
                    File dir = packDir(app, code);
                    if (dir == null || !dir.isDirectory()
                            || dirSize(dir) <= 1024 * 1024) {
                        missing.add(Translate.nameOf(code));
                        continue;
                    }
                    MAIN.post(() -> cb.onProgress(
                            "جارٍ تجهيز حزمة " + Translate.nameOf(code) + "…"));
                    List<File> packFiles = new ArrayList<>();
                    collectFiles(dir, dir, packFiles);
                    String pair = PackLogic.pairDirName(code);
                    for (File f : packFiles) {
                        String entryPath = "models/" + pair + "/"
                                + relativePath(dir, f);
                        entries.add(new PackLogic.FileEntry(code, entryPath,
                                f.length(), sha256Hex(f)));
                        files.add(f);
                    }
                }
                if (entries.isEmpty()) {
                    closeQuietly(out);
                    MAIN.post(() -> cb.onDone(false,
                            "لا حزم منزّلة محددة للتصدير. نزّل حزمة أولًا ثم صدّرها.",
                            "missing=" + missing));
                    return;
                }
                String manifest = PackLogic.buildManifest(APP_VERSION, entries);
                ZipOutputStream zip = new ZipOutputStream(out);
                zip.setLevel(1); // model data barely compresses; stay fast
                zip.putNextEntry(new ZipEntry("manifest.txt"));
                zip.write(manifest.getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
                byte[] buf = new byte[64 * 1024];
                for (int i = 0; i < files.size(); i++) {
                    MAIN.post(() -> cb.onProgress("جارٍ كتابة ملف الحزم…"));
                    zip.putNextEntry(new ZipEntry(entries.get(i).path));
                    try (InputStream in = new BufferedInputStream(
                            new FileInputStream(files.get(i)))) {
                        int n;
                        while ((n = in.read(buf)) > 0) zip.write(buf, 0, n);
                    }
                    zip.closeEntry();
                }
                zip.finish();
                zip.close();
                String note = missing.isEmpty() ? ""
                        : "\nلم تُصدَّر (غير منزّلة): " + joinNames(missing);
                MAIN.post(() -> cb.onDone(true,
                        "تم تصدير الحزم بنجاح." + note,
                        "files=" + entries.size()));
            } catch (Throwable e) {
                closeQuietly(out);
                MAIN.post(() -> cb.onDone(false,
                        "تعذّر تصدير الحزم.",
                        e.getClass().getSimpleName() + ": " + e.getMessage()));
            }
        });
    }

    /**
     * Import packs from a zip stream. Two passes over a temp copy:
     * first read the manifest and verify every file's size and SHA-256
     * without extracting; only then extract into ML Kit's model root.
     */
    public static void importPacks(Context ctx, InputStream in,
                                   ImportProgress cb) {
        Context app = ctx.getApplicationContext();
        EXEC.execute(() -> {
            File temp = null;
            try {
                MAIN.post(() -> cb.onProgress("جارٍ فحص ملف الحزم…"));
                temp = File.createTempFile("ensakhha-packs", ".zip",
                        app.getCacheDir());
                try (OutputStream fos = new FileOutputStream(temp)) {
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
                } finally {
                    closeQuietly(in);
                }

                // Pass 1: manifest.
                String manifestText = null;
                try (ZipInputStream zip = new ZipInputStream(
                        new BufferedInputStream(new FileInputStream(temp)))) {
                    ZipEntry e;
                    while ((e = zip.getNextEntry()) != null) {
                        if ("manifest.txt".equals(e.getName())) {
                            manifestText = new String(readAll(zip, 1024 * 1024),
                                    StandardCharsets.UTF_8);
                            break;
                        }
                    }
                }
                if (manifestText == null) {
                    throw new IllegalArgumentException(
                            "لا يوجد بيان (manifest.txt) في الملف. تأكد أنه ملف حزم صدّره تطبيق انسخها.");
                }
                PackLogic.Manifest manifest;
                try {
                    manifest = PackLogic.parseManifest(manifestText);
                } catch (IllegalArgumentException bad) {
                    throw new IllegalArgumentException(
                            "بيان الحزم غير صالح (" + bad.getMessage()
                                    + "). الملف تالف أو ليس ملف حزم انسخها.");
                }

                // Pass 2: verify sizes + hashes, extract nothing yet.
                MAIN.post(() -> cb.onProgress("جارٍ التحقق من سلامة الملفات…"));
                java.util.Map<String, PackLogic.FileEntry> byPath =
                        new java.util.HashMap<>();
                for (PackLogic.FileEntry f : manifest.files) byPath.put(f.path, f);
                java.util.Set<String> verified = new java.util.HashSet<>();
                try (ZipInputStream zip = new ZipInputStream(
                        new BufferedInputStream(new FileInputStream(temp)))) {
                    ZipEntry e;
                    byte[] buf = new byte[64 * 1024];
                    while ((e = zip.getNextEntry()) != null) {
                        PackLogic.FileEntry expected = byPath.get(e.getName());
                        if (expected == null) continue;
                        MessageDigest md = MessageDigest.getInstance("SHA-256");
                        long size = 0;
                        int n;
                        while ((n = zip.read(buf)) > 0) {
                            md.update(buf, 0, n);
                            size += n;
                        }
                        if (size != expected.size
                                || !hex(md.digest()).equals(expected.sha256)) {
                            throw new IllegalArgumentException(
                                    "ملف تالف أو ناقص داخل الحزم: " + e.getName()
                                            + " — لم يُستخرج شيء. أعد إرسال الملف كاملًا.");
                        }
                        verified.add(e.getName());
                    }
                }
                if (verified.size() != manifest.files.size()) {
                    throw new IllegalArgumentException(
                            "الملف ناقص: وُجد " + verified.size() + " من "
                                    + manifest.files.size()
                                    + " ملفات. لم يُستخرج شيء.");
                }

                // Pass 3: extract into ML Kit's model root.
                MAIN.post(() -> cb.onProgress("جارٍ تركيب الحزم…"));
                File root = modelRoot(app);
                if (!root.exists()) root.mkdirs();
                try (ZipInputStream zip = new ZipInputStream(
                        new BufferedInputStream(new FileInputStream(temp)))) {
                    ZipEntry e;
                    byte[] buf = new byte[64 * 1024];
                    while ((e = zip.getNextEntry()) != null) {
                        PackLogic.FileEntry expected = byPath.get(e.getName());
                        if (expected == null) continue;
                        String rel = e.getName().substring("models/".length());
                        File dest = new File(root, rel);
                        // Belt and braces against path escape.
                        if (!dest.getCanonicalPath().startsWith(
                                root.getCanonicalPath() + File.separator)) {
                            throw new IllegalArgumentException(
                                    "مسار غير آمن في الملف: " + e.getName());
                        }
                        File parent = dest.getParentFile();
                        if (parent != null && !parent.exists()) parent.mkdirs();
                        try (OutputStream fos = new FileOutputStream(dest)) {
                            int n;
                            while ((n = zip.read(buf)) > 0) fos.write(buf, 0, n);
                        }
                    }
                }
                List<String> langs = new ArrayList<>(manifest.languages);
                MAIN.post(() -> cb.onDone(true,
                        "استُخرجت الحزم. جارٍ التحقق أنها تعمل…",
                        "languages=" + langs, langs));
            } catch (IllegalArgumentException bad) {
                String msg = bad.getMessage();
                MAIN.post(() -> cb.onDone(false, msg,
                        "import rejected: " + msg, new ArrayList<>()));
            } catch (Throwable e) {
                MAIN.post(() -> cb.onDone(false,
                        "تعذّر استيراد الحزم.",
                        e.getClass().getSimpleName() + ": " + e.getMessage(),
                        new ArrayList<>()));
            } finally {
                if (temp != null) temp.delete();
            }
        });
    }

    private static byte[] readAll(InputStream in, int maxBytes) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
            if (out.size() > maxBytes) throw new IllegalArgumentException("manifest too large");
        }
        return out.toByteArray();
    }

    private static String joinNames(List<String> names) {
        StringBuilder sb = new StringBuilder();
        for (String s : names) {
            if (sb.length() > 0) sb.append("، ");
            sb.append(s);
        }
        return sb.toString();
    }

    private static void closeQuietly(java.io.Closeable c) {
        if (c != null) {
            try { c.close(); } catch (Exception ignored) {}
        }
    }
}
