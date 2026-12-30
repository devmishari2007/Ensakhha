package com.defha.ensakhha;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;

import com.googlecode.tesseract.android.ResultIterator;
import com.googlecode.tesseract.android.TessBaseAPI;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Offline OCR with Tesseract. Arabic (tessdata_best) and English
 * (tessdata_fast) language data ship inside the APK and are copied to
 * private storage on first use, so recognition works with no internet
 * from the first launch. No image ever leaves the device.
 *
 * v1.1 accuracy work (user reported letter errors and missed numbers
 * with the single v1.0 pass): recognition now runs several passes —
 * sparse-text segmentation for scattered screen UI plus automatic
 * segmentation, on a mildly processed copy and on the original colors —
 * and merges the word boxes by confidence (see LensLogic). A third,
 * binarized pass runs only when the first two look weak. Word boxes
 * come from the engine's ResultIterator so the Lens view can draw a
 * tappable box over every line.
 */
public final class Ocr {
    private Ocr() {}

    public interface Callback {
        void onResult(String text);
        void onError(String message, String details);
    }

    public interface LensCallback {
        /** stage is a short Arabic progress label, e.g. "جارٍ التعرف على النص… (١ من ٢)". */
        void onProgress(String stage);
        void onResult(List<LensLogic.Line> lines);
        void onError(String message, String details);
    }

    /** Cancellation handle for a running recognition. */
    public static final class Job {
        volatile boolean cancelled = false;
        volatile TessBaseAPI current;
        public void cancel() {
            cancelled = true;
            TessBaseAPI t = current;
            if (t != null) {
                try { t.stop(); } catch (Throwable ignored) {}
            }
        }
    }

    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public static String langLabel(String lang) {
        if ("ara".equals(lang)) return "عربي";
        if ("eng".equals(lang)) return "إنجليزي";
        return "مختلط";
    }

    /** Copy bundled traineddata to filesDir/tessdata if needed. Returns datapath. */
    static synchronized String ensureData(Context ctx) throws Exception {
        File dir = new File(ctx.getFilesDir(), "tessdata");
        if (!dir.exists()) dir.mkdirs();
        for (String name : new String[]{"ara.traineddata", "eng.traineddata"}) {
            File dest = new File(dir, name);
            long assetSize = -1;
            try (InputStream in = ctx.getAssets().open("tessdata/" + name)) {
                assetSize = in.available();
            } catch (Exception ignored) {
            }
            if (dest.exists() && dest.length() > 0
                    && (assetSize <= 0 || dest.length() == assetSize)) continue;
            try (InputStream in = ctx.getAssets().open("tessdata/" + name);
                 FileOutputStream out = new FileOutputStream(dest)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
        }
        return ctx.getFilesDir().getAbsolutePath();
    }

    // ------------------------------------------------------------------
    // Image preparation variants
    // ------------------------------------------------------------------

    private static final class Prepared {
        Bitmap bitmap;
        float scale;   // prepared px per source px
        int border;    // white border added around, in prepared px
    }

    /**
     * Scale factor for OCR: never shrink a screenshot, upscale small
     * crops 2-3x, aim for ~1700px wide on full screens (Tesseract
     * reads ~30px-tall glyphs best; phone UI text is far smaller).
     */
    static float ocrScale(int w, int h, boolean region) {
        float target = region ? 1500f : 1700f;
        float scale = target / Math.max(1, w);
        float maxScale = region ? 3.5f : 2.2f;
        scale = Math.max(1f, Math.min(maxScale, scale));
        // Keep the working image bounded for memory/speed.
        if (w * scale > 2400) scale = 2400f / w;
        if (h * scale > 4200) scale = Math.min(scale, 4200f / h);
        return Math.max(0.5f, scale);
    }

    private enum Variant { GRAY, COLOR, BINARIZED }

    private static Prepared prepare(Bitmap src, boolean region, Variant variant) {
        int w = src.getWidth(), h = src.getHeight();
        float scale = ocrScale(w, h, region);
        int nw = Math.max(1, Math.round(w * scale));
        int nh = Math.max(1, Math.round(h * scale));
        int border = Math.round(18 * Math.max(1f, scale));
        Bitmap out = Bitmap.createBitmap(nw + border * 2, nh + border * 2,
                Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        canvas.drawColor(Color.WHITE);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        boolean dark = isDarkBackground(src);
        if (variant == Variant.GRAY || variant == Variant.BINARIZED) {
            ColorMatrix cm = new ColorMatrix();
            cm.setSaturation(0f);
            if (dark) cm.postConcat(invertMatrix());
            // Mild contrast only: v1.0's stronger curve crushed light
            // gray and colored text (links, prices) into the background.
            ColorMatrix contrast = new ColorMatrix(new float[]{
                    1.08f, 0, 0, 0, -10,
                    0, 1.08f, 0, 0, -10,
                    0, 0, 1.08f, 0, -10,
                    0, 0, 0, 1, 0});
            cm.postConcat(contrast);
            paint.setColorFilter(new ColorMatrixColorFilter(cm));
        } else if (dark) {
            // Keep the colors (they separate text from background) but
            // flip light-on-dark so the engine sees dark-on-light.
            paint.setColorFilter(new ColorMatrixColorFilter(invertMatrix()));
        }
        Bitmap scaled = (nw == w && nh == h) ? src
                : Bitmap.createScaledBitmap(src, nw, nh, true);
        canvas.drawBitmap(scaled, border, border, paint);
        if (scaled != src) scaled.recycle();
        if (variant == Variant.BINARIZED) binarizeOtsu(out);
        Prepared p = new Prepared();
        p.bitmap = out;
        p.scale = scale;
        p.border = border;
        return p;
    }

    private static ColorMatrix invertMatrix() {
        return new ColorMatrix(new float[]{
                -1, 0, 0, 0, 255,
                0, -1, 0, 0, 255,
                0, 0, -1, 0, 255,
                0, 0, 0, 1, 0});
    }

    /** Otsu threshold to pure black/white (third pass only). */
    private static void binarizeOtsu(Bitmap bmp) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        int[] px = new int[w * h];
        bmp.getPixels(px, 0, w, 0, 0, w, h);
        int[] hist = new int[256];
        for (int p : px) hist[(p >> 8) & 0xFF]++; // green channel ~ luminance here
        long total = px.length;
        long sum = 0;
        for (int i = 0; i < 256; i++) sum += (long) i * hist[i];
        long sumB = 0;
        long wB = 0;
        double maxVar = -1;
        int threshold = 128;
        for (int i = 0; i < 256; i++) {
            wB += hist[i];
            if (wB == 0) continue;
            long wF = total - wB;
            if (wF == 0) break;
            sumB += (long) i * hist[i];
            double mB = (double) sumB / wB;
            double mF = (double) (sum - sumB) / wF;
            double var = (double) wB * wF * (mB - mF) * (mB - mF);
            if (var > maxVar) { maxVar = var; threshold = i; }
        }
        for (int i = 0; i < px.length; i++) {
            int g = (px[i] >> 8) & 0xFF;
            px[i] = g > threshold ? 0xFFFFFFFF : 0xFF000000;
        }
        bmp.setPixels(px, 0, w, 0, 0, w, h);
    }

    /**
     * Dark-background detection by median luminance of a sample grid.
     * v1.0 used the mean, which icons/photos skewed into wrong
     * inversions on mixed screens.
     */
    private static boolean isDarkBackground(Bitmap bmp) {
        int cols = 16, rows = 24;
        int[] lum = new int[cols * rows];
        int i = 0;
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                int x = Math.min(bmp.getWidth() - 1,
                        (int) ((c + 0.5f) * bmp.getWidth() / cols));
                int y = Math.min(bmp.getHeight() - 1,
                        (int) ((r + 0.5f) * bmp.getHeight() / rows));
                int px = bmp.getPixel(x, y);
                lum[i++] = (Color.red(px) * 3 + Color.green(px) * 6
                        + Color.blue(px)) / 10;
            }
        }
        java.util.Arrays.sort(lum);
        return lum[lum.length / 2] < 110;
    }

    // ------------------------------------------------------------------
    // Recognition passes
    // ------------------------------------------------------------------

    private static final class PassSpec {
        final Variant variant;
        final int psm;
        final String lang;
        PassSpec(Variant v, int psm, String lang) {
            this.variant = v; this.psm = psm; this.lang = lang;
        }
    }

    private static List<PassSpec> passPlan(String lang, boolean region,
                                           int bmpW, int bmpH) {
        List<PassSpec> plan = new ArrayList<>();
        if (region) {
            // A tight crop: sparse finds scattered labels/numbers,
            // single-block reads a paragraph as connected lines.
            plan.add(new PassSpec(Variant.GRAY,
                    TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT, lang));
            plan.add(new PassSpec(Variant.COLOR,
                    TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK, lang));
        } else {
            // Full screen / photo: sparse first (screen UI is scattered
            // text, not a document — v1.0's PSM_AUTO alone missed
            // labels and numbers), then automatic on original colors.
            plan.add(new PassSpec(Variant.GRAY,
                    TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT, lang));
            plan.add(new PassSpec(Variant.COLOR,
                    TessBaseAPI.PageSegMode.PSM_AUTO, lang));
        }
        return plan;
    }

    /** Third pass, only when the first two look weak. */
    private static PassSpec rescuePass(String lang, boolean region,
                                       int bmpW, int bmpH) {
        // A wide, short crop is probably one line: read it as one line
        // on a binarized upscale. Otherwise binarized sparse text,
        // preferring the Arabic model alone in mixed mode (the mixed
        // model sometimes forces Arabic words into Latin shapes).
        if (region && bmpW > bmpH * 3) {
            return new PassSpec(Variant.BINARIZED,
                    TessBaseAPI.PageSegMode.PSM_SINGLE_LINE, lang);
        }
        String rescueLang = "ara+eng".equals(lang) ? "ara" : lang;
        return new PassSpec(Variant.BINARIZED,
                TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT, rescueLang);
    }

    private static List<LensLogic.Word> runPass(String dataPath, Bitmap src,
                                                boolean region, PassSpec spec,
                                                Job job) throws Exception {
        Prepared prepared = prepare(src, region, spec.variant);
        TessBaseAPI tess = new TessBaseAPI();
        job.current = tess;
        try {
            if (!tess.init(dataPath, spec.lang)) {
                throw new IllegalStateException(
                        "TessBaseAPI.init returned false for " + spec.lang);
            }
            tess.setPageSegMode(spec.psm);
            tess.setVariable("user_defined_dpi", "300");
            tess.setVariable("preserve_interword_spaces", "1");
            tess.setImage(prepared.bitmap);
            // Triggers recognition; word boxes come from the iterator.
            tess.getUTF8Text();
            List<LensLogic.Word> words = new ArrayList<>();
            ResultIterator it = tess.getResultIterator();
            if (it != null) {
                try {
                    it.begin();
                    int level = TessBaseAPI.PageIteratorLevel.RIL_WORD;
                    do {
                        String text = it.getUTF8Text(level);
                        Rect r = it.getBoundingRect(level);
                        float conf = it.confidence(level);
                        if (text != null && r != null && !text.trim().isEmpty()) {
                            // Map prepared-image coords back to source px.
                            int l = Math.round((r.left - prepared.border) / prepared.scale);
                            int t = Math.round((r.top - prepared.border) / prepared.scale);
                            int rr = Math.round((r.right - prepared.border) / prepared.scale);
                            int bb = Math.round((r.bottom - prepared.border) / prepared.scale);
                            l = clamp(l, 0, src.getWidth());
                            t = clamp(t, 0, src.getHeight());
                            rr = clamp(rr, 0, src.getWidth());
                            bb = clamp(bb, 0, src.getHeight());
                            if (rr > l && bb > t) {
                                words.add(new LensLogic.Word(
                                        text.trim(), l, t, rr, bb, conf));
                            }
                        }
                    } while (it.next(level));
                } finally {
                    it.delete();
                }
            }
            return words;
        } finally {
            job.current = null;
            try { tess.recycle(); } catch (Throwable ignored) {}
            if (prepared.bitmap != src) prepared.bitmap.recycle();
        }
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static String arabicDigit(int n) {
        return String.valueOf(n).replace('0', '٠').replace('1', '١')
                .replace('2', '٢').replace('3', '٣').replace('4', '٤')
                .replace('5', '٥').replace('6', '٦').replace('7', '٧')
                .replace('8', '٨').replace('9', '٩');
    }

    /**
     * Recognize with merged multi-pass OCR and return tappable lines.
     * Runs in the background; progress and result arrive on the main
     * thread. The returned Job cancels between/inside passes.
     */
    public static Job recognizeLens(Context ctx, Bitmap bitmap, String lang,
                                    boolean region, LensCallback cb) {
        Context app = ctx.getApplicationContext();
        Job job = new Job();
        EXEC.execute(() -> {
            try {
                String dataPath = ensureData(app);
                List<PassSpec> plan = passPlan(lang, region,
                        bitmap.getWidth(), bitmap.getHeight());
                List<List<LensLogic.Word>> passes = new ArrayList<>();
                for (int i = 0; i < plan.size(); i++) {
                    if (job.cancelled) return;
                    final int idx = i;
                    MAIN.post(() -> cb.onProgress("جارٍ التعرف على النص… ("
                            + arabicDigit(idx + 1) + " من "
                            + arabicDigit(plan.size()) + ")"));
                    passes.add(runPass(dataPath, bitmap, region, plan.get(i), job));
                }
                if (job.cancelled) return;
                List<LensLogic.Line> lines = LensLogic.linesFromPasses(passes);
                boolean weak = lines.isEmpty()
                        || LensLogic.meanConfidence(lines) < 55f
                        || totalWords(lines) < 3;
                if (weak && !job.cancelled) {
                    MAIN.post(() -> cb.onProgress("جارٍ تحسين التعرف…"));
                    passes.add(runPass(dataPath, bitmap, region,
                            rescuePass(lang, region,
                                    bitmap.getWidth(), bitmap.getHeight()), job));
                    if (job.cancelled) return;
                    lines = LensLogic.linesFromPasses(passes);
                }
                List<LensLogic.Line> result = lines;
                MAIN.post(() -> cb.onResult(result));
            } catch (Throwable e) {
                if (job.cancelled) return;
                String details = e.getClass().getSimpleName() + ": " + e.getMessage()
                        + "\nlang=" + lang
                        + "\nbitmap=" + bitmap.getWidth() + "x" + bitmap.getHeight();
                MAIN.post(() -> cb.onError("تعذّر استخراج النص من هذه الصورة.", details));
            }
        });
        return job;
    }

    private static int totalWords(List<LensLogic.Line> lines) {
        int n = 0;
        for (LensLogic.Line l : lines) n += l.wordCount;
        return n;
    }

    /** Plain-text recognition (kept for simple callers). */
    public static void recognize(Context ctx, Bitmap bitmap, String lang, Callback cb) {
        recognizeLens(ctx, bitmap, lang, false, new LensCallback() {
            @Override public void onProgress(String stage) {}
            @Override public void onResult(List<LensLogic.Line> lines) {
                cb.onResult(TextTools.cleanExtraLines(LensLogic.linesToText(lines)));
            }
            @Override public void onError(String message, String details) {
                cb.onError(message, details);
            }
        });
    }
}
