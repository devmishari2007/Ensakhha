package com.defha.ensakhha;

import android.app.DownloadManager;
import android.content.Context;
import android.database.Cursor;
import android.os.Handler;
import android.os.Looper;

import com.google.mlkit.common.model.DownloadConditions;
import com.google.mlkit.common.model.RemoteModelManager;
import com.google.mlkit.nl.translate.TranslateLanguage;
import com.google.mlkit.nl.translate.TranslateRemoteModel;
import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.Translator;
import com.google.mlkit.nl.translate.TranslatorOptions;

import java.util.ArrayList;
import java.util.List;

/**
 * On-device translation via ML Kit. All 59 languages supported by the
 * bundled library are listed (verified against TranslateLanguage in
 * the AAR). Language packs (~30 MB each) download ONLY when the user
 * taps download; after that translation works fully offline and text
 * never leaves the phone. English is ML Kit's pivot language and is
 * always available with no pack.
 */
public final class Translate {
    private Translate() {}

    public static final class Lang {
        public final String code;
        public final String nameAr;
        Lang(String code, String nameAr) { this.code = code; this.nameAr = nameAr; }
    }

    /** Common languages first, then the rest sorted by Arabic name. */
    public static final Lang[] LANGS = {
            new Lang(TranslateLanguage.ARABIC, "العربية"),
            new Lang(TranslateLanguage.ENGLISH, "الإنجليزية"),
            new Lang(TranslateLanguage.TURKISH, "التركية"),
            new Lang(TranslateLanguage.FRENCH, "الفرنسية"),
            new Lang(TranslateLanguage.URDU, "الأردية"),
            new Lang(TranslateLanguage.PERSIAN, "الفارسية"),
            new Lang(TranslateLanguage.INDONESIAN, "الإندونيسية"),
            new Lang(TranslateLanguage.SPANISH, "الإسبانية"),
            new Lang(TranslateLanguage.GERMAN, "الألمانية"),
            new Lang(TranslateLanguage.RUSSIAN, "الروسية"),
            new Lang(TranslateLanguage.HINDI, "الهندية"),
            new Lang(TranslateLanguage.CHINESE, "الصينية"),
            new Lang(TranslateLanguage.UKRAINIAN, "الأوكرانية"),
            new Lang(TranslateLanguage.ITALIAN, "الإيطالية"),
            new Lang(TranslateLanguage.ESTONIAN, "الإستونية"),
            new Lang(TranslateLanguage.ESPERANTO, "الإسبرانتو"),
            new Lang(TranslateLanguage.ALBANIAN, "الألبانية"),
            new Lang(TranslateLanguage.AFRIKAANS, "الأفريكانية"),
            new Lang(TranslateLanguage.IRISH, "الأيرلندية"),
            new Lang(TranslateLanguage.ICELANDIC, "الآيسلندية"),
            new Lang(TranslateLanguage.BULGARIAN, "البلغارية"),
            new Lang(TranslateLanguage.BENGALI, "البنغالية"),
            new Lang(TranslateLanguage.BELARUSIAN, "البيلاروسية"),
            new Lang(TranslateLanguage.THAI, "التايلاندية"),
            new Lang(TranslateLanguage.TAGALOG, "التاغالوغية"),
            new Lang(TranslateLanguage.TAMIL, "التاميلية"),
            new Lang(TranslateLanguage.TELUGU, "التيلوغوية"),
            new Lang(TranslateLanguage.CZECH, "التشيكية"),
            new Lang(TranslateLanguage.GALICIAN, "الجاليكية"),
            new Lang(TranslateLanguage.GEORGIAN, "الجورجية"),
            new Lang(TranslateLanguage.DANISH, "الدنماركية"),
            new Lang(TranslateLanguage.SWAHILI, "السواحيلية"),
            new Lang(TranslateLanguage.SWEDISH, "السويدية"),
            new Lang(TranslateLanguage.SLOVAK, "السلوفاكية"),
            new Lang(TranslateLanguage.SLOVENIAN, "السلوفينية"),
            new Lang(TranslateLanguage.HEBREW, "العبرية"),
            new Lang(TranslateLanguage.GUJARATI, "الغوجاراتية"),
            new Lang(TranslateLanguage.VIETNAMESE, "الفيتنامية"),
            new Lang(TranslateLanguage.FINNISH, "الفنلندية"),
            new Lang(TranslateLanguage.CATALAN, "الكتالانية"),
            new Lang(TranslateLanguage.CROATIAN, "الكرواتية"),
            new Lang(TranslateLanguage.KOREAN, "الكورية"),
            new Lang(TranslateLanguage.LATVIAN, "اللاتفية"),
            new Lang(TranslateLanguage.LITHUANIAN, "الليتوانية"),
            new Lang(TranslateLanguage.MALAY, "الماليزية"),
            new Lang(TranslateLanguage.MALTESE, "المالطية"),
            new Lang(TranslateLanguage.MARATHI, "الماراثية"),
            new Lang(TranslateLanguage.MACEDONIAN, "المقدونية"),
            new Lang(TranslateLanguage.NORWEGIAN, "النرويجية"),
            new Lang(TranslateLanguage.DUTCH, "الهولندية"),
            new Lang(TranslateLanguage.HUNGARIAN, "المجرية"),
            new Lang(TranslateLanguage.HAITIAN_CREOLE, "الهايتية الكريولية"),
            new Lang(TranslateLanguage.WELSH, "الويلزية"),
            new Lang(TranslateLanguage.JAPANESE, "اليابانية"),
            new Lang(TranslateLanguage.GREEK, "اليونانية"),
            new Lang(TranslateLanguage.KANNADA, "الكانادية"),
            new Lang(TranslateLanguage.POLISH, "البولندية"),
            new Lang(TranslateLanguage.PORTUGUESE, "البرتغالية"),
            new Lang(TranslateLanguage.ROMANIAN, "الرومانية"),
    };

    public static String nameOf(String code) {
        for (Lang l : LANGS) if (l.code.equals(code)) return l.nameAr;
        return code;
    }

    public static boolean isKnown(String code) {
        for (Lang l : LANGS) if (l.code.equals(code)) return true;
        return false;
    }

    public interface Callback {
        void onResult(String text);
        /** missingLang != null when a language pack must be downloaded first. */
        void onError(String message, String missingLang);
    }

    public interface SimpleCallback {
        void onDone(boolean ok, String message);
    }

    public interface DownloadCallback {
        /** Real bytes from the system DownloadManager (total -1 if unknown yet). */
        void onProgress(long downloadedBytes, long totalBytes);
        void onDone(boolean ok, String message);
    }

    public static void downloadedLanguages(java.util.function.Consumer<List<String>> cb) {
        RemoteModelManager.getInstance()
                .getDownloadedModels(TranslateRemoteModel.class)
                .addOnSuccessListener(models -> {
                    List<String> out = new ArrayList<>();
                    for (TranslateRemoteModel m : models) out.add(m.getLanguage());
                    if (!out.contains("en")) out.add("en");
                    cb.accept(out);
                })
                .addOnFailureListener(e -> cb.accept(new ArrayList<>()));
    }

    public static void isDownloaded(String code,
                                    java.util.function.Consumer<Boolean> cb) {
        if ("en".equals(code)) {
            cb.accept(true);
            return;
        }
        TranslateRemoteModel model = new TranslateRemoteModel.Builder(code).build();
        RemoteModelManager.getInstance().isModelDownloaded(model)
                .addOnSuccessListener(cb::accept)
                .addOnFailureListener(e -> cb.accept(false));
    }

    /**
     * Download one pack with live progress. ML Kit itself exposes no
     * byte progress, but it enqueues through the system DownloadManager
     * from this app, so we poll DownloadManager for the running
     * download's real downloaded/total bytes. If the system reports
     * nothing (some devices), progress stays indeterminate rather than
     * inventing a percentage.
     */
    public static void downloadPack(Context ctx, String code,
                                    DownloadCallback cb) {
        if ("en".equals(code)) {
            cb.onDone(true, "الإنجليزية مضمنة دائمًا ولا تحتاج حزمة");
            return;
        }
        Context app = ctx.getApplicationContext();
        Handler handler = new Handler(Looper.getMainLooper());
        final boolean[] finished = {false};
        Runnable poll = new Runnable() {
            @Override public void run() {
                if (finished[0]) return;
                long[] progress = queryDownloadProgress(app);
                if (progress != null) cb.onProgress(progress[0], progress[1]);
                handler.postDelayed(this, 700);
            }
        };
        handler.postDelayed(poll, 500);
        TranslateRemoteModel model = new TranslateRemoteModel.Builder(code).build();
        DownloadConditions conditions = new DownloadConditions.Builder().build();
        RemoteModelManager.getInstance().download(model, conditions)
                .addOnSuccessListener(v -> {
                    finished[0] = true;
                    handler.removeCallbacks(poll);
                    cb.onDone(true, "تم تنزيل حزمة " + nameOf(code));
                })
                .addOnFailureListener(e -> {
                    finished[0] = true;
                    handler.removeCallbacks(poll);
                    cb.onDone(false,
                            "تعذّر تنزيل حزمة " + nameOf(code)
                                    + ". تحقق من الاتصال وحاول مجددًا.");
                });
    }

    /** Newest running/paused download of this app: {downloaded, total} or null. */
    private static long[] queryDownloadProgress(Context ctx) {
        try {
            DownloadManager dm = (DownloadManager)
                    ctx.getSystemService(Context.DOWNLOAD_SERVICE);
            if (dm == null) return null;
            DownloadManager.Query query = new DownloadManager.Query()
                    .setFilterByStatus(DownloadManager.STATUS_RUNNING
                            | DownloadManager.STATUS_PENDING
                            | DownloadManager.STATUS_PAUSED);
            Cursor cursor = dm.query(query);
            if (cursor == null) return null;
            long bestId = -1;
            long[] best = null;
            try {
                int idIdx = cursor.getColumnIndex(DownloadManager.COLUMN_ID);
                int doneIdx = cursor.getColumnIndex(
                        DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR);
                int totalIdx = cursor.getColumnIndex(
                        DownloadManager.COLUMN_TOTAL_SIZE_BYTES);
                while (cursor.moveToNext()) {
                    long id = idIdx >= 0 ? cursor.getLong(idIdx) : 0;
                    long done = doneIdx >= 0 ? cursor.getLong(doneIdx) : 0;
                    long total = totalIdx >= 0 ? cursor.getLong(totalIdx) : -1;
                    if (id >= bestId) {
                        bestId = id;
                        best = new long[]{Math.max(0, done), total};
                    }
                }
            } finally {
                cursor.close();
            }
            return best;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static void downloadPack(String code, SimpleCallback cb) {
        TranslateRemoteModel model = new TranslateRemoteModel.Builder(code).build();
        DownloadConditions conditions = new DownloadConditions.Builder().build();
        RemoteModelManager.getInstance().download(model, conditions)
                .addOnSuccessListener(v -> cb.onDone(true, "تم تنزيل حزمة " + nameOf(code)))
                .addOnFailureListener(e -> cb.onDone(false,
                        "تعذّر التنزيل. تحقق من الاتصال وحاول مجددًا."));
    }

    public static void deletePack(String code, SimpleCallback cb) {
        TranslateRemoteModel model = new TranslateRemoteModel.Builder(code).build();
        RemoteModelManager.getInstance().deleteDownloadedModel(model)
                .addOnSuccessListener(v -> cb.onDone(true, "حُذفت حزمة " + nameOf(code)))
                .addOnFailureListener(e -> cb.onDone(false, "تعذّر حذف الحزمة."));
    }

    /** Translates only when both packs are already on the device. */
    public static void translate(String text, String src, String dst, Callback cb) {
        if (text == null || text.trim().isEmpty()) {
            cb.onError("لا يوجد نص للترجمة.", null);
            return;
        }
        if (src.equals(dst)) {
            cb.onResult(text);
            return;
        }
        downloadedLanguages(downloaded -> {
            if (!downloaded.contains(src)) {
                cb.onError("حزمة " + nameOf(src) + " غير منزّلة بعد.", src);
                return;
            }
            if (!downloaded.contains(dst)) {
                cb.onError("حزمة " + nameOf(dst) + " غير منزّلة بعد.", dst);
                return;
            }
            TranslatorOptions options = new TranslatorOptions.Builder()
                    .setSourceLanguage(src)
                    .setTargetLanguage(dst)
                    .build();
            Translator translator = Translation.getClient(options);
            translator.translate(text)
                    .addOnSuccessListener(result -> {
                        translator.close();
                        cb.onResult(result);
                    })
                    .addOnFailureListener(e -> {
                        translator.close();
                        cb.onError("تعذّرت الترجمة على الجهاز.", null);
                    });
        });
    }
}
