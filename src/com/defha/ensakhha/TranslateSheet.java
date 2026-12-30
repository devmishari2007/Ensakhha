package com.defha.ensakhha;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.speech.tts.TextToSpeech;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * One unified translation sheet used everywhere: home card, lens
 * selection, text detail/history, PROCESS_TEXT. Source/target pickers
 * over all 59 languages with search and «منزّلة» marks, a clear ⇄ swap
 * that swaps languages and texts, last pair remembered, script-based
 * source suggestion (tappable, never forced).
 *
 * Routing, exactly as the user asked:
 * - both packs on device  -> instant offline ML Kit, badge «أوفلاين»;
 * - pack missing + online -> two explicit choices: «ترجمة الآن
 *   بالإنترنت» (sends the text only, only on that tap) or «تنزيل
 *   الحزمة للترجمة أوفلاين» with the existing download progress;
 * - pack missing + no net -> clear Arabic message, download/import.
 * OCR never uses the internet; only this text translation can, and
 * only when the user taps the online button themselves.
 */
public class TranslateSheet extends LinearLayout {
    public interface Listener {
        /** Close button; null hides it (home card). */
        void onClose();
        /** Open the languages screen (import packs); may be null. */
        void onOpenLanguages();
    }

    private final Ui.Palette p;
    private final Prefs prefs;
    private final Listener listener;
    private String src;
    private String dst;
    private final Set<String> downloaded = new HashSet<>();
    private boolean downloadedKnown = false;
    private boolean busy = false;
    private boolean autoTranslateOnReady;

    private Button srcBtn;
    private Button dstBtn;
    private EditText input;
    private TextView suggestionView;
    private TextView routeView;
    private LinearLayout actionRow;
    private TextView outputView;
    private TextView badgeView;
    private LinearLayout outputActions;
    private LinearLayout pickerBox;
    private EditText pickerSearch;
    private LinearLayout pickerList;
    private String pickerFor; // "src" / "dst" / null
    private TextToSpeech tts;
    private boolean ttsReady = false;

    public TranslateSheet(Context ctx, String initialText, Listener listener) {
        super(ctx);
        this.p = Ui.palette(ctx);
        this.prefs = new Prefs(ctx);
        this.listener = listener;
        this.src = prefs.transSrc();
        this.dst = prefs.transDst();
        if (!Translate.isKnown(src)) src = "en";
        if (!Translate.isKnown(dst)) dst = "ar";
        setOrientation(VERTICAL);
        build(initialText == null ? "" : initialText);
        refreshDownloaded(true);
    }

    /** Translate immediately once pack state is known (offline only). */
    public void autoTranslate() {
        autoTranslateOnReady = true;
        if (downloadedKnown) maybeAutoTranslate();
    }

    public void setInputText(String text) {
        input.setText(text == null ? "" : text);
        refreshSuggestion();
        refreshRoute();
    }

    private void build(String initialText) {
        Context ctx = getContext();

        LinearLayout titleRow = Ui.row(ctx);
        titleRow.addView(Ui.text(ctx, p, "ترجمة", 18, p.text, true),
                Ui.weight(1f));
        if (listener != null) {
            Button close = Ui.softButton(ctx, p, "إغلاق");
            close.setOnClickListener(v -> listener.onClose());
            titleRow.addView(close, Ui.wrap());
        }
        addView(titleRow, Ui.matchWrap());
        addView(Ui.spacer(ctx, 10));

        // Language row: [source] [⇄] [target]
        LinearLayout langRow = Ui.row(ctx);
        srcBtn = Ui.softButton(ctx, p, "");
        dstBtn = Ui.softButton(ctx, p, "");
        Button swapBtn = Ui.primaryButton(ctx, p, "⇄ تبديل");
        srcBtn.setOnClickListener(v -> togglePicker("src"));
        dstBtn.setOnClickListener(v -> togglePicker("dst"));
        swapBtn.setOnClickListener(v -> swapLanguages());
        langRow.addView(srcBtn, Ui.weight(1f));
        LinearLayout.LayoutParams swapLp = Ui.wrap();
        swapLp.setMargins(Ui.dp(ctx, 6), 0, Ui.dp(ctx, 6), 0);
        langRow.addView(swapBtn, swapLp);
        langRow.addView(dstBtn, Ui.weight(1f));
        addView(langRow, Ui.matchWrap());

        // Inline language picker (works in overlays too, no dialog).
        pickerBox = new LinearLayout(ctx);
        pickerBox.setOrientation(VERTICAL);
        pickerBox.setVisibility(GONE);
        pickerBox.setPadding(0, Ui.dp(ctx, 10), 0, 0);
        pickerSearch = editField("ابحث عن لغة", 1);
        pickerSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { fillPicker(); }
        });
        pickerBox.addView(pickerSearch, Ui.matchWrap());
        ScrollView pickerScroll = new ScrollView(ctx);
        pickerList = new LinearLayout(ctx);
        pickerList.setOrientation(VERTICAL);
        pickerScroll.addView(pickerList, Ui.matchWrap());
        pickerBox.addView(pickerScroll, new LayoutParams(
                LayoutParams.MATCH_PARENT, Ui.dp(ctx, 300)));
        addView(pickerBox, Ui.matchWrap());
        addView(Ui.spacer(ctx, 10));

        input = editField("اكتب أو الصق النص هنا", 3);
        input.setText(initialText);
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                refreshSuggestion();
            }
        });
        addView(input, Ui.matchWrap());

        suggestionView = Ui.text(ctx, p, "", 14, p.accent, true);
        suggestionView.setVisibility(GONE);
        suggestionView.setPadding(Ui.dp(ctx, 4), Ui.dp(ctx, 10),
                Ui.dp(ctx, 4), Ui.dp(ctx, 2));
        addView(suggestionView, Ui.matchWrap());

        routeView = Ui.text(ctx, p, "", 13, p.sub, false);
        routeView.setPadding(0, Ui.dp(ctx, 8), 0, 0);
        addView(routeView, Ui.matchWrap());

        actionRow = Ui.row(ctx);
        addView(Ui.spacer(ctx, 10));
        addView(actionRow, Ui.matchWrap());

        LinearLayout outHead = Ui.row(ctx);
        outHead.setPadding(0, Ui.dp(ctx, 12), 0, Ui.dp(ctx, 6));
        outHead.addView(Ui.text(ctx, p, "الترجمة", 15, p.text, true),
                Ui.weight(1f));
        badgeView = Ui.text(ctx, p, "", 12, Color.rgb(52, 199, 89), true);
        outHead.addView(badgeView, Ui.wrap());
        addView(outHead, Ui.matchWrap());

        outputView = Ui.text(ctx, p, "", 16, p.text, false);
        outputView.setVisibility(GONE);
        outputView.setBackground(Ui.rounded(p.chip, 14, ctx));
        outputView.setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 12),
                Ui.dp(ctx, 14), Ui.dp(ctx, 12));
        outputView.setTextIsSelectable(true);
        addView(outputView, Ui.matchWrap());

        outputActions = Ui.row(ctx);
        outputActions.setVisibility(GONE);
        Button copyOut = Ui.softButton(ctx, p, "نسخ الترجمة");
        copyOut.setOnClickListener(v -> {
            if (outputView.getText().length() > 0) {
                ClipboardWatch.copyToClipboard(ctx, outputView.getText().toString());
                Toast.makeText(ctx, "نُسخت الترجمة", Toast.LENGTH_SHORT).show();
            }
        });
        Button shareOut = Ui.softButton(ctx, p, "مشاركة");
        shareOut.setOnClickListener(v -> shareText(outputView.getText().toString()));
        Button saveOut = Ui.softButton(ctx, p, "حفظ");
        saveOut.setOnClickListener(v -> {
            String t = outputView.getText().toString();
            if (t.trim().isEmpty()) return;
            Store.Item item = new Store(ctx).add(t, Store.SRC_TRANSLATION);
            Toast.makeText(ctx,
                    item == null ? "الترجمة محفوظة من قبل" : "حُفظت في السجل",
                    Toast.LENGTH_SHORT).show();
        });
        Button speakOut = Ui.softButton(ctx, p, "نطق");
        speakOut.setOnClickListener(v -> speak(outputView.getText().toString()));
        addWeighted(outputActions, copyOut, 1.1f);
        addWeighted(outputActions, shareOut, 0.9f);
        addWeighted(outputActions, saveOut, 0.8f);
        addWeighted(outputActions, speakOut, 0.8f);
        addView(Ui.spacer(ctx, 8));
        addView(outputActions, Ui.matchWrap());

        refreshLangButtons();
        refreshSuggestion();
        refreshRoute();
    }

    // ---- State ----

    private void refreshDownloaded(final boolean first) {
        Translate.downloadedLanguages(list -> {
            downloaded.clear();
            downloaded.addAll(list);
            downloadedKnown = true;
            refreshLangButtons();
            refreshRoute();
            if (pickerFor != null) fillPicker();
            if (first) maybeAutoTranslate();
        });
    }

    private void maybeAutoTranslate() {
        if (!autoTranslateOnReady || busy) return;
        autoTranslateOnReady = false;
        if (input.getText().toString().trim().isEmpty()) return;
        // Only auto-run on-device; online needs the user's own tap.
        if (route() == TranslateLogic.Route.OFFLINE
                || route() == TranslateLogic.Route.SAME_LANGUAGE) {
            translateOffline();
        }
    }

    private TranslateLogic.Route route() {
        return TranslateLogic.decideRoute(src, dst,
                downloaded.contains(src), downloaded.contains(dst),
                OnlineTranslate.isOnline(getContext()));
    }

    private List<String> missing() {
        return TranslateLogic.missingPacks(src, dst,
                downloaded.contains(src), downloaded.contains(dst));
    }

    private void refreshLangButtons() {
        srcBtn.setText(Translate.nameOf(src)
                + (TranslateLogic.packReady(src, downloaded.contains(src))
                        ? "" : " · بلا حزمة"));
        dstBtn.setText(Translate.nameOf(dst)
                + (TranslateLogic.packReady(dst, downloaded.contains(dst))
                        ? "" : " · بلا حزمة"));
    }

    private void refreshSuggestion() {
        String[] suggestion = TranslateLogic.suggestPair(
                input.getText().toString(), src, dst);
        if (suggestion == null) {
            suggestionView.setVisibility(GONE);
            return;
        }
        suggestionView.setVisibility(VISIBLE);
        suggestionView.setText("يبدو النص بـ" + Translate.nameOf(suggestion[0])
                + " — اضغط للترجمة إلى " + Translate.nameOf(suggestion[1]));
        suggestionView.setOnClickListener(v -> {
            src = suggestion[0];
            dst = suggestion[1];
            savePair();
            refreshLangButtons();
            refreshSuggestion();
            refreshRoute();
        });
    }

    private void refreshRoute() {
        Context ctx = getContext();
        actionRow.removeAllViews();
        if (!downloadedKnown) {
            routeView.setText("جارٍ فحص حزم اللغات…");
            ProgressBar bar = new ProgressBar(ctx);
            actionRow.addView(bar, Ui.wrap());
            return;
        }
        TranslateLogic.Route route = route();
        switch (route) {
            case SAME_LANGUAGE:
                routeView.setText("لغة المصدر والهدف واحدة. بدّل إحداهما.");
                break;
            case OFFLINE:
                routeView.setText("حزمتا اللغتين على الجهاز — الترجمة أوفلاين دون أي اتصال.");
                Button offlineBtn = Ui.primaryButton(ctx, p, "ترجمة أوفلاين");
                offlineBtn.setEnabled(!busy);
                offlineBtn.setOnClickListener(v -> translateOffline());
                actionRow.addView(offlineBtn, Ui.weight(1f));
                break;
            case ONLINE_OFFER: {
                routeView.setText("حزمة " + missingNames()
                        + " غير منزّلة. اختر: ترجمة الآن بالإنترنت، أو تنزيل الحزمة مرة واحدة ثم أوفلاين دائمًا."
                        + "\nبالضغط على «ترجمة الآن بالإنترنت» يُرسل النص فقط إلى خدمة MyMemory (لا صورة أبدًا)، وقد تحتفظ الخدمة بالنص؛ لا ترسل نصًا حساسًا.");
                Button onlineBtn = Ui.primaryButton(ctx, p, "ترجمة الآن بالإنترنت");
                onlineBtn.setEnabled(!busy);
                onlineBtn.setOnClickListener(v -> translateOnline());
                Button downloadBtn = Ui.softButton(ctx, p, "تنزيل الحزمة أوفلاين");
                downloadBtn.setEnabled(!busy);
                downloadBtn.setOnClickListener(v -> downloadMissing());
                addWeighted(actionRow, onlineBtn, 1.2f);
                addWeighted(actionRow, downloadBtn, 1f);
                break;
            }
            case NO_PACK_NO_NET: {
                routeView.setText("حزمة " + missingNames()
                        + " غير منزّلة ولا يوجد إنترنت الآن. نزّل الحزمة عند عودة الاتصال، أو استوردها من ملف صديق، ثم تعمل الترجمة أوفلاين.");
                Button downloadBtn2 = Ui.primaryButton(ctx, p, "تنزيل الحزمة");
                downloadBtn2.setEnabled(!busy);
                downloadBtn2.setOnClickListener(v -> downloadMissing());
                addWeighted(actionRow, downloadBtn2, 1f);
                if (listener != null) {
                    Button importBtn = Ui.softButton(ctx, p, "استيراد حزم");
                    importBtn.setOnClickListener(v -> listener.onOpenLanguages());
                    addWeighted(actionRow, importBtn, 1f);
                }
                break;
            }
        }
    }

    private String missingNames() {
        List<String> names = new ArrayList<>();
        for (String code : missing()) names.add(Translate.nameOf(code));
        return String.join(" و", names);
    }

    private void savePair() {
        prefs.setTransSrc(src);
        prefs.setTransDst(dst);
    }

    private void swapLanguages() {
        String[] swapped = TranslateLogic.swapped(src, dst,
                input.getText().toString(), outputView.getText().toString());
        src = swapped[0];
        dst = swapped[1];
        savePair();
        input.setText(swapped[2]);
        if (swapped[3].trim().isEmpty()) {
            outputView.setVisibility(GONE);
            outputActions.setVisibility(GONE);
            badgeView.setText("");
        } else {
            outputView.setVisibility(VISIBLE);
            outputView.setText(swapped[3]);
        }
        pickerFor = null;
        pickerBox.setVisibility(GONE);
        refreshLangButtons();
        refreshSuggestion();
        refreshRoute();
        // On-device swap can re-translate at once; online never auto-sends.
        if (!input.getText().toString().trim().isEmpty()
                && route() == TranslateLogic.Route.OFFLINE) {
            translateOffline();
        }
    }

    // ---- Language picker ----

    private void togglePicker(String which) {
        if (which.equals(pickerFor)) {
            pickerFor = null;
            pickerBox.setVisibility(GONE);
            return;
        }
        pickerFor = which;
        pickerBox.setVisibility(VISIBLE);
        pickerSearch.setText("");
        fillPicker();
    }

    private void fillPicker() {
        if (pickerFor == null) return;
        Context ctx = getContext();
        pickerList.removeAllViews();
        String q = pickerSearch.getText().toString().trim();
        String current = "src".equals(pickerFor) ? src : dst;
        int shown = 0;
        for (Translate.Lang lang : Translate.LANGS) {
            if (!q.isEmpty() && !lang.nameAr.contains(q)
                    && !lang.code.contains(q.toLowerCase(Locale.US))) continue;
            shown++;
            boolean has = TranslateLogic.packReady(
                    lang.code, downloaded.contains(lang.code));
            TextView row = Ui.text(ctx, p,
                    lang.nameAr + (has ? " · منزّلة" : " · غير منزّلة")
                            + (lang.code.equals(current) ? " · الحالية" : ""),
                    16, lang.code.equals(current) ? p.accent : p.text,
                    lang.code.equals(current));
            row.setPadding(Ui.dp(ctx, 8), Ui.dp(ctx, 12),
                    Ui.dp(ctx, 8), Ui.dp(ctx, 12));
            row.setOnClickListener(v -> {
                if ("src".equals(pickerFor)) src = lang.code;
                else dst = lang.code;
                savePair();
                pickerFor = null;
                pickerBox.setVisibility(GONE);
                refreshLangButtons();
                refreshSuggestion();
                refreshRoute();
            });
            pickerList.addView(row, Ui.matchWrap());
        }
        if (shown == 0) {
            pickerList.addView(Ui.text(ctx, p, "لا لغة مطابقة", 15, p.sub, false));
        }
    }

    // ---- Translation actions ----

    private void showBusy(String label) {
        busy = true;
        outputView.setVisibility(VISIBLE);
        outputView.setText(label);
        badgeView.setText("");
        outputActions.setVisibility(GONE);
        refreshRoute();
    }

    private void showResult(String result, boolean offline) {
        busy = false;
        outputView.setVisibility(VISIBLE);
        outputView.setText(result);
        badgeView.setText(offline ? "أوفلاين" : "بالإنترنت");
        badgeView.setTextColor(offline
                ? Color.rgb(52, 199, 89) : p.accent);
        outputActions.setVisibility(VISIBLE);
        refreshRoute();
    }

    private void showError(String message) {
        busy = false;
        outputView.setVisibility(VISIBLE);
        outputView.setText(message);
        badgeView.setText("");
        outputActions.setVisibility(GONE);
        refreshRoute();
    }

    private void translateOffline() {
        String text = input.getText().toString();
        if (text.trim().isEmpty()) {
            Toast.makeText(getContext(), "اكتب أو الصق نصًا أولًا",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        showBusy("جارٍ الترجمة على الجهاز…");
        Translate.translate(text, src, dst, new Translate.Callback() {
            @Override public void onResult(String result) {
                showResult(result, true);
            }
            @Override public void onError(String message, String missingLang) {
                // Pack state changed under us; re-check and re-route.
                refreshDownloaded(false);
                showError(message);
            }
        });
    }

    private void translateOnline() {
        String text = input.getText().toString();
        if (text.trim().isEmpty()) {
            Toast.makeText(getContext(), "اكتب أو الصق نصًا أولًا",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        showBusy("جارٍ الترجمة بالإنترنت… يُرسل النص فقط");
        OnlineTranslate.translate(text, src, dst, new OnlineTranslate.Callback() {
            @Override public void onResult(String result) {
                showResult(result, false);
            }
            @Override public void onError(String messageAr) {
                showError(messageAr);
            }
        });
    }

    /** Downloads missing packs sequentially with the existing progress. */
    private void downloadMissing() {
        List<String> queue = missing();
        if (queue.isEmpty()) {
            refreshRoute();
            return;
        }
        if (!OnlineTranslate.isOnline(getContext())) {
            showError("لا يوجد إنترنت لتنزيل الحزمة الآن. عند عودة الاتصال اضغط «تنزيل الحزمة»، أو استورد الحزم من ملف صديق من شاشة اللغات.");
            return;
        }
        busy = true;
        refreshRoute();
        downloadNext(queue, 0);
    }

    private void downloadNext(List<String> queue, int index) {
        if (index >= queue.size()) {
            busy = false;
            refreshDownloaded(false);
            outputView.setVisibility(VISIBLE);
            outputView.setText("اكتمل تنزيل الحزمة. الترجمة الآن أوفلاين دون نت.");
            badgeView.setText("أوفلاين");
            // Translate right away on-device if there is text waiting.
            if (!input.getText().toString().trim().isEmpty()) {
                postDelayed(this::translateOffline, 350);
            }
            return;
        }
        String code = queue.get(index);
        outputView.setVisibility(VISIBLE);
        outputView.setText("جارٍ تنزيل حزمة " + Translate.nameOf(code)
                + "… (نحو ٣٠ ميغابايت)");
        badgeView.setText("");
        Translate.downloadPack(getContext(), code, new Translate.DownloadCallback() {
            @Override public void onProgress(long done, long total) {
                outputView.setText("تنزيل حزمة " + Translate.nameOf(code)
                        + " · نزل " + PackLogic.mb(done) + " من "
                        + PackLogic.mb(total > 0 ? total
                                : PackLogic.APPROX_PACK_BYTES)
                        + " ميغابايت" + (total > 0 ? "" : " تقريبًا")
                        + " · بقى " + PackLogic.mb(PackLogic.remaining(done, total))
                        + " · " + PackLogic.arabicNumber(
                                PackLogic.percent(done, total)) + "٪");
            }
            @Override public void onDone(boolean ok, String message) {
                if (!ok) {
                    busy = false;
                    refreshDownloaded(false);
                    showError(message);
                    return;
                }
                downloaded.add(code);
                downloadNext(queue, index + 1);
            }
        });
    }

    // ---- Output helpers ----

    private void shareText(String text) {
        if (text == null || text.trim().isEmpty()) return;
        Intent send = new Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, text)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        getContext().startActivity(Intent.createChooser(send, "مشاركة الترجمة")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private void speak(String text) {
        if (text == null || text.trim().isEmpty()) return;
        Runnable speak = () -> {
            int res = tts.setLanguage(new Locale(dst));
            if (res == TextToSpeech.LANG_MISSING_DATA
                    || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                Toast.makeText(getContext(),
                        "نطق هذه اللغة غير متوفر على الجهاز",
                        Toast.LENGTH_SHORT).show();
                return;
            }
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "ensakhha-translate");
        };
        if (tts == null) {
            tts = new TextToSpeech(getContext(), status -> {
                ttsReady = status == TextToSpeech.SUCCESS;
                if (ttsReady) speak.run();
                else Toast.makeText(getContext(),
                        "النطق غير متوفر على هذا الجهاز",
                        Toast.LENGTH_SHORT).show();
            });
        } else if (ttsReady) {
            speak.run();
        }
    }

    private EditText editField(String hint, int minLines) {
        EditText e = new EditText(getContext());
        e.setHint(hint);
        e.setHintTextColor(p.sub);
        e.setTextSize(16);
        e.setTextColor(p.text);
        e.setBackground(Ui.rounded(p.chip, 14, getContext()));
        e.setPadding(Ui.dp(getContext(), 14), Ui.dp(getContext(), 12),
                Ui.dp(getContext(), 14), Ui.dp(getContext(), 12));
        e.setMinLines(minLines);
        e.setGravity(Gravity.TOP | Gravity.START);
        return e;
    }

    private void addWeighted(LinearLayout row, View v, float w) {
        LayoutParams lp = Ui.weight(w);
        lp.setMargins(Ui.dp(getContext(), 4), 0, Ui.dp(getContext(), 4), 0);
        row.addView(v, lp);
    }

    @Override
    protected void onDetachedFromWindow() {
        if (tts != null) {
            tts.stop();
            tts.shutdown();
            tts = null;
            ttsReady = false;
        }
        super.onDetachedFromWindow();
    }
}
