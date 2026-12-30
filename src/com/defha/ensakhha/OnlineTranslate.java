package com.defha.ensakhha;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Online translation fallback via MyMemory, used ONLY when the user
 * taps «ترجمة الآن بالإنترنت» because a language pack is missing.
 * Sends the text alone — never a screenshot or image — split into
 * chunks under the service's 500-byte query limit. Anonymous free
 * limit is 5,000 chars/day (official usage-limits page); longer text
 * is refused up front with a suggestion to download the pack instead
 * of silently truncating.
 */
public final class OnlineTranslate {
    private OnlineTranslate() {}

    public interface Callback {
        void onResult(String text);
        void onError(String messageAr);
    }

    public static boolean isOnline(Context ctx) {
        try {
            ConnectivityManager cm = (ConnectivityManager)
                    ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            if (Build.VERSION.SDK_INT >= 23) {
                Network network = cm.getActiveNetwork();
                if (network == null) return false;
                NetworkCapabilities caps = cm.getNetworkCapabilities(network);
                return caps != null && caps.hasCapability(
                        NetworkCapabilities.NET_CAPABILITY_INTERNET);
            }
            android.net.NetworkInfo info = cm.getActiveNetworkInfo();
            return info != null && info.isConnected();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void translate(String text, String src, String dst,
                                 Callback cb) {
        Handler main = new Handler(Looper.getMainLooper());
        if (text == null || text.trim().isEmpty()) {
            main.post(() -> cb.onError("لا يوجد نص للترجمة."));
            return;
        }
        if (text.length() > TranslateLogic.ONLINE_DAILY_CHAR_LIMIT) {
            main.post(() -> cb.onError(
                    "النص أطول من حد الترجمة المجانية بالإنترنت (نحو "
                            + PackLogic.arabicNumber(
                                    TranslateLogic.ONLINE_DAILY_CHAR_LIMIT)
                            + " حرف في اليوم). نزّل حزمة اللغة مرة واحدة ثم ترجم أوفلاين بلا حد، أو ترجم النص على أجزاء."));
            return;
        }
        new Thread(() -> {
            try {
                List<TranslateLogic.Chunk> chunks = TranslateLogic.splitForOnline(
                        text, TranslateLogic.ONLINE_MAX_BYTES_PER_QUERY);
                StringBuilder out = new StringBuilder();
                for (TranslateLogic.Chunk chunk : chunks) {
                    if (chunk.text.trim().isEmpty()) {
                        out.append(chunk.sepAfter);
                        continue;
                    }
                    String json = fetch(chunk.text, src, dst);
                    TranslateLogic.Parsed parsed =
                            TranslateLogic.parseMyMemory(json, chunk.text, dst);
                    if (!parsed.ok) {
                        main.post(() -> cb.onError(parsed.messageAr));
                        return;
                    }
                    out.append(parsed.text).append(chunk.sepAfter);
                }
                String result = out.toString().trim();
                main.post(() -> cb.onResult(result));
            } catch (Exception e) {
                main.post(() -> cb.onError(
                        "تعذّرت الترجمة بالإنترنت. تحقق من الاتصال وحاول مجددًا، أو نزّل الحزمة للترجمة أوفلاين."));
            }
        }, "ensakhha-online-translate").start();
    }

    private static String fetch(String query, String src, String dst)
            throws Exception {
        String url = "https://api.mymemory.translated.net/get?q="
                + URLEncoder.encode(query, "UTF-8")
                + "&langpair=" + TranslateLogic.myMemoryLang(src)
                + "%7C" + TranslateLogic.myMemoryLang(dst);
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(20000);
        conn.setRequestProperty("User-Agent", "Ensakhha/1.2 (Android)");
        conn.setRequestProperty("Accept", "application/json");
        try {
            int code = conn.getResponseCode();
            InputStream in = code >= 200 && code < 400
                    ? conn.getInputStream() : conn.getErrorStream();
            if (in == null) throw new IllegalStateException("HTTP " + code);
            StringBuilder body = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(in, StandardCharsets.UTF_8))) {
                char[] buf = new char[4096];
                int n;
                while ((n = reader.read(buf)) > 0) body.append(buf, 0, n);
            }
            // Quota/errors arrive inside JSON bodies; the parser decides.
            // A non-JSON error body is surfaced as a service failure.
            String text = body.toString();
            if (!text.trim().startsWith("{")) {
                throw new IllegalStateException("HTTP " + code);
            }
            return text;
        } finally {
            conn.disconnect();
        }
    }
}
