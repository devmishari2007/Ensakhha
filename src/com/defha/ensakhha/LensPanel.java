package com.defha.ensakhha;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * Full-screen Lens panel shared by the floating-button capture and
 * extract-from-image: recognition starts immediately, tappable boxes
 * appear over every line, a bottom bar offers copy-all / select-box /
 * translate / close, and select mode lets the user draw a rectangle
 * as small as one word and recognize just that region.
 */
public class LensPanel extends LinearLayout {
    public interface Listener {
        void onClose();
        /** Open the text in the app for editing (may be null-safe). */
        void onOpenEdit(String text);
        /** Open the languages screen (pack import); optional. */
        default void onOpenLanguages() {}
    }

    private final Ui.Palette p;
    private final Bitmap bitmap;
    private final String source;
    private final Listener listener;
    private final Prefs prefs;

    private LensView lensView;
    private TextView statusView;
    private LinearLayout selectionCard;
    private TextView selectionText;
    private LinearLayout copiedBar;
    private String lastCopiedText = "";
    private ScrollView sheetHost;
    private final android.os.Handler handler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable hideCopiedBar = () -> {
        if (copiedBar != null) copiedBar.setVisibility(GONE);
    };
    private LinearLayout bottomBar;
    private LinearLayout progressRow;
    private TextView progressLabel;
    private Button[] chipBtns;
    private final String[][] langs = {
            {"ara", "عربي"}, {"eng", "إنجليزي"}, {"ara+eng", "مختلط"}};
    private String selectedLang;
    private Ocr.Job currentJob;
    private boolean recognizedOnce = false;
    private boolean autoApplied = false;
    private String lastErrorDetails = "";

    public LensPanel(Context ctx, Bitmap bitmap, String source, Listener listener) {
        super(ctx);
        this.bitmap = bitmap;
        this.source = source;
        this.listener = listener;
        this.p = Ui.palette(ctx);
        this.prefs = new Prefs(ctx);
        this.selectedLang = prefs.ocrLang();
        setOrientation(VERTICAL);
        setBackgroundColor(Color.BLACK);
        build();
    }

    private void build() {
        Context ctx = getContext();
        statusView = Ui.text(ctx, p,
                "اضغط أي مربع لتحديده، أو انسخ الكل من الأسفل",
                14, Color.WHITE, true);
        statusView.setGravity(Gravity.CENTER);
        statusView.setPadding(Ui.dp(ctx, 16), Ui.dp(ctx, 12),
                Ui.dp(ctx, 16), Ui.dp(ctx, 8));
        addView(statusView, Ui.matchWrap());

        lensView = new LensView(ctx);
        lensView.setBitmap(bitmap);
        lensView.setListener(new LensView.Listener() {
            @Override public void onSelectionChanged() { refreshSelectionCard(); }
            @Override public void onRectChanged(boolean hasRect) {
                refreshBottomBar();
            }
        });
        addView(lensView, new LayoutParams(
                LayoutParams.MATCH_PARENT, 0, 1f));

        // Selection card (appears when at least one box is tapped).
        selectionCard = new LinearLayout(ctx);
        selectionCard.setOrientation(VERTICAL);
        selectionCard.setBackgroundColor(p.card);
        selectionCard.setPadding(Ui.dp(ctx, 16), Ui.dp(ctx, 10),
                Ui.dp(ctx, 16), Ui.dp(ctx, 10));
        selectionCard.setVisibility(GONE);
        selectionText = Ui.text(ctx, p, "", 15, p.text, false);
        selectionText.setMaxLines(3);
        ScrollView selScroll = new ScrollView(ctx);
        selScroll.addView(selectionText, Ui.matchWrap());
        selectionCard.addView(selScroll, Ui.matchWrap());
        LinearLayout selActions = Ui.row(ctx);
        Button copySel = Ui.primaryButton(ctx, p, "نسخ المحدد");
        copySel.setOnClickListener(v -> copyText(selectedTextOrAll(), "نُسخ المحدد"));
        Button translateSel = Ui.softButton(ctx, p, "ترجمة المحدد");
        translateSel.setOnClickListener(v -> openTranslateSheet(selectedTextOrAll()));
        Button saveSel = Ui.softButton(ctx, p, "حفظ");
        saveSel.setOnClickListener(v -> saveText(selectedTextOrAll()));
        Button editSel = Ui.softButton(ctx, p, "تحرير");
        editSel.setOnClickListener(v -> {
            if (listener != null) listener.onOpenEdit(selectedTextOrAll());
        });
        addWeighted(selActions, copySel, 1.1f);
        addWeighted(selActions, translateSel, 1.1f);
        addWeighted(selActions, saveSel, 0.7f);
        addWeighted(selActions, editSel, 0.7f);
        selectionCard.addView(Ui.spacer(ctx, 8));
        selectionCard.addView(selActions, Ui.matchWrap());
        addView(selectionCard, Ui.matchWrap());

        // «نُسخ» card after copying, with a translate button that stays
        // long enough to tap (manual close, 12s auto-hide).
        copiedBar = Ui.row(ctx);
        copiedBar.setBackgroundColor(p.card);
        copiedBar.setPadding(Ui.dp(ctx, 16), Ui.dp(ctx, 8),
                Ui.dp(ctx, 16), Ui.dp(ctx, 8));
        copiedBar.setVisibility(GONE);
        copiedBar.addView(Ui.text(ctx, p, "نُسخ النص", 15, p.text, true),
                Ui.weight(1f));
        Button copiedTranslate = Ui.primaryButton(ctx, p, "ترجمة");
        copiedTranslate.setOnClickListener(v -> {
            handler.removeCallbacks(hideCopiedBar);
            copiedBar.setVisibility(GONE);
            openTranslateSheet(lastCopiedText);
        });
        copiedBar.addView(copiedTranslate, Ui.wrap());
        Button copiedClose = Ui.softButton(ctx, p, "إغلاق");
        copiedClose.setOnClickListener(v -> {
            handler.removeCallbacks(hideCopiedBar);
            copiedBar.setVisibility(GONE);
        });
        LinearLayout.LayoutParams copiedCloseLp = Ui.wrap();
        copiedCloseLp.setMargins(Ui.dp(ctx, 6), 0, 0, 0);
        copiedBar.addView(copiedClose, copiedCloseLp);
        addView(copiedBar, Ui.matchWrap());

        // Unified translation sheet host (hidden until translate tapped).
        sheetHost = new ScrollView(ctx);
        sheetHost.setBackgroundColor(p.card);
        sheetHost.setVisibility(GONE);
        addView(sheetHost, new LayoutParams(
                LayoutParams.MATCH_PARENT, 0, 1.1f));

        // Progress row with cancel.
        progressRow = Ui.row(ctx);
        progressRow.setBackgroundColor(p.card);
        progressRow.setPadding(Ui.dp(ctx, 16), Ui.dp(ctx, 10),
                Ui.dp(ctx, 16), Ui.dp(ctx, 10));
        ProgressBar bar = new ProgressBar(ctx);
        progressRow.addView(bar, Ui.wrap());
        progressLabel = Ui.text(ctx, p, "جارٍ التعرف على النص…", 15, p.text, true);
        progressLabel.setPadding(Ui.dp(ctx, 12), 0, Ui.dp(ctx, 12), 0);
        progressRow.addView(progressLabel, Ui.weight(1f));
        Button cancelBtn = Ui.softButton(ctx, p, "إلغاء");
        cancelBtn.setOnClickListener(v -> {
            if (currentJob != null) currentJob.cancel();
            currentJob = null;
            progressRow.setVisibility(GONE);
            statusView.setText("أُلغي التعرف. اختر لغة أو حدّد مربعًا أو أغلق.");
            refreshBottomBar();
        });
        progressRow.addView(cancelBtn, Ui.wrap());
        addView(progressRow, Ui.matchWrap());

        // Language chips + bottom actions.
        LinearLayout bottom = new LinearLayout(ctx);
        bottom.setOrientation(VERTICAL);
        bottom.setBackgroundColor(p.card);
        bottom.setPadding(Ui.dp(ctx, 16), Ui.dp(ctx, 10),
                Ui.dp(ctx, 16), Ui.dp(ctx, 14));
        LinearLayout chips = Ui.row(ctx);
        chips.setGravity(Gravity.CENTER);
        chipBtns = new Button[langs.length];
        for (int i = 0; i < langs.length; i++) {
            final int idx = i;
            Button chip = Ui.softButton(ctx, p, langs[i][1]);
            chipBtns[i] = chip;
            chip.setOnClickListener(v -> {
                if (!langs[idx][0].equals(selectedLang)) {
                    selectedLang = langs[idx][0];
                    refreshChips();
                    startRecognition(bitmap, false, 0, 0);
                }
            });
            addWeighted(chips, chip, 1f);
        }
        refreshChips();
        bottom.addView(chips, Ui.matchWrap());
        bottom.addView(Ui.spacer(ctx, 8));
        bottomBar = Ui.row(ctx);
        bottom.addView(bottomBar, Ui.matchWrap());
        addView(bottom, Ui.matchWrap());

        refreshBottomBar();
        startRecognition(bitmap, false, 0, 0);
    }

    private void refreshChips() {
        for (int i = 0; i < chipBtns.length; i++) {
            boolean on = langs[i][0].equals(selectedLang);
            chipBtns[i].setBackground(Ui.rounded(on ? p.accent : p.chip, 14, getContext()));
            chipBtns[i].setTextColor(on ? p.accentText : p.accent);
        }
    }

    private void refreshBottomBar() {
        Context ctx = getContext();
        bottomBar.removeAllViews();
        if (lensView.getMode() == LensView.Mode.SELECT) {
            Button recognize = Ui.primaryButton(ctx, p, "تعرف على المحدد");
            recognize.setOnClickListener(v -> {
                Bitmap cropped = lensView.croppedBitmap();
                int[] r = lensView.rectInBitmap();
                if (cropped == null || r == null) {
                    Toast.makeText(ctx, "ارسم مربعًا حول النص أولًا",
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                lensView.setMode(LensView.Mode.LENS);
                refreshBottomBar();
                startRecognition(cropped, true, r[0], r[1]);
            });
            Button full = Ui.softButton(ctx, p, "الشاشة كاملة");
            full.setOnClickListener(v -> {
                lensView.setMode(LensView.Mode.LENS);
                refreshBottomBar();
                startRecognition(bitmap, false, 0, 0);
            });
            Button redraw = Ui.softButton(ctx, p, "إعادة رسم");
            redraw.setOnClickListener(v -> lensView.clearRect());
            Button cancel = Ui.softButton(ctx, p, "إلغاء");
            cancel.setOnClickListener(v -> {
                lensView.setMode(LensView.Mode.LENS);
                refreshBottomBar();
            });
            addWeighted(bottomBar, recognize, 1.3f);
            addWeighted(bottomBar, full, 1f);
            addWeighted(bottomBar, redraw, 0.9f);
            addWeighted(bottomBar, cancel, 0.7f);
        } else {
            Button copyAll = Ui.primaryButton(ctx, p, "نسخ الكل");
            copyAll.setOnClickListener(v -> {
                String all = LensLogic.linesToText(lensView.getLines());
                if (all.trim().isEmpty()) {
                    Toast.makeText(ctx, "لا نص متعرفًا عليه بعد",
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                copyText(all, "نُسخ كل النص");
            });
            Button selectBox = Ui.softButton(ctx, p, "تحديد مربع");
            selectBox.setOnClickListener(v -> {
                lensView.setMode(LensView.Mode.SELECT);
                statusView.setText("اسحب حول النص، ولو كلمة واحدة، ثم كبّر أو صغّر من الزوايا");
                refreshBottomBar();
            });
            Button translate = Ui.softButton(ctx, p, "ترجمة");
            translate.setOnClickListener(v -> translateCurrent());
            Button close = Ui.softButton(ctx, p, "إغلاق");
            close.setOnClickListener(v -> {
                if (currentJob != null) currentJob.cancel();
                if (listener != null) listener.onClose();
            });
            addWeighted(bottomBar, copyAll, 1f);
            addWeighted(bottomBar, selectBox, 1f);
            addWeighted(bottomBar, translate, 0.9f);
            addWeighted(bottomBar, close, 0.7f);
        }
    }

    private void startRecognition(final Bitmap target, final boolean region,
                                  final int offsetX, final int offsetY) {
        if (currentJob != null) currentJob.cancel();
        progressRow.setVisibility(VISIBLE);
        progressLabel.setText("جارٍ التعرف على النص…");
        statusView.setText(region
                ? "جارٍ التعرف على المنطقة المحددة…"
                : "جارٍ التعرف على النص…");
        currentJob = Ocr.recognizeLens(getContext(), target, selectedLang, region,
                new Ocr.LensCallback() {
                    @Override public void onProgress(String stage) {
                        progressLabel.setText(stage);
                    }

                    @Override public void onResult(List<LensLogic.Line> lines) {
                        currentJob = null;
                        progressRow.setVisibility(GONE);
                        List<LensLogic.Line> placed = offsetLines(lines, offsetX, offsetY);
                        lensView.setLines(placed);
                        if (placed.isEmpty()) {
                            statusView.setText("لم يُعثر على نص واضح. جرّب تحديد مربع حول النص، أو غيّر اللغة من الأسفل.");
                            selectionCard.setVisibility(GONE);
                        } else {
                            statusView.setText("اضغط أي مربع لتحديده، أو انسخ الكل من الأسفل");
                            if (region) {
                                // Select everything found in the region.
                                boolean[] all = new boolean[placed.size()];
                                java.util.Arrays.fill(all, true);
                                lensView.selectIndexes(all);
                            }
                            if (!recognizedOnce && !region) {
                                recognizedOnce = true;
                                applyAutoActions(
                                        LensLogic.linesToText(placed));
                            }
                        }
                        refreshSelectionCard();
                        refreshBottomBar();
                    }

                    @Override public void onError(String message, String details) {
                        currentJob = null;
                        progressRow.setVisibility(GONE);
                        lastErrorDetails = details;
                        statusView.setText(message + " جرّب تحديد مربع أو لغة أخرى.");
                        Toast.makeText(getContext(), message,
                                Toast.LENGTH_LONG).show();
                        refreshBottomBar();
                    }
                });
    }

    private List<LensLogic.Line> offsetLines(List<LensLogic.Line> lines,
                                             int dx, int dy) {
        if (dx == 0 && dy == 0) return lines;
        List<LensLogic.Line> out = new ArrayList<>();
        for (LensLogic.Line l : lines) {
            out.add(new LensLogic.Line(l.text, l.left + dx, l.top + dy,
                    l.right + dx, l.bottom + dy, l.conf, l.wordCount));
        }
        return out;
    }

    private void applyAutoActions(String allText) {
        if (autoApplied || allText.trim().isEmpty()) return;
        autoApplied = true;
        if (prefs.autoCopy()) {
            ClipboardWatch.copyToClipboard(getContext(), allText);
            Toast.makeText(getContext(), "نُسخ النص", Toast.LENGTH_SHORT).show();
        }
        if (prefs.autoSave()) {
            new Store(getContext()).add(allText, source);
        }
        ClipboardWatch.checkNow(getContext());
    }

    private String selectedTextOrAll() {
        String sel = LensLogic.selectedText(lensView.getLines(),
                lensView.getSelected());
        return sel.trim().isEmpty()
                ? LensLogic.linesToText(lensView.getLines()) : sel;
    }

    private void refreshSelectionCard() {
        int count = lensView.selectedCount();
        if (count == 0) {
            selectionCard.setVisibility(GONE);
            return;
        }
        selectionCard.setVisibility(VISIBLE);
        selectionText.setText(LensLogic.selectedText(
                lensView.getLines(), lensView.getSelected()));
    }

    private void translateCurrent() {
        String text = selectedTextOrAll();
        if (text.trim().isEmpty()) {
            Toast.makeText(getContext(), "لا نص لترجمته بعد",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        openTranslateSheet(text);
    }

    /** Opens the unified translation sheet over the lower panel area. */
    private void openTranslateSheet(String text) {
        if (text == null || text.trim().isEmpty()) return;
        Context ctx = getContext();
        TranslateSheet sheet = new TranslateSheet(ctx, text,
                new TranslateSheet.Listener() {
                    @Override public void onClose() {
                        sheetHost.setVisibility(GONE);
                        sheetHost.removeAllViews();
                    }
                    @Override public void onOpenLanguages() {
                        if (listener != null) listener.onOpenLanguages();
                    }
                });
        sheet.setPadding(Ui.dp(ctx, 16), Ui.dp(ctx, 12),
                Ui.dp(ctx, 16), Ui.dp(ctx, 16));
        sheetHost.removeAllViews();
        sheetHost.addView(sheet, Ui.matchWrap());
        sheetHost.setVisibility(VISIBLE);
        sheet.autoTranslate();
    }

    private void copyText(String text, String toast) {
        if (text == null || text.trim().isEmpty()) return;
        ClipboardWatch.copyToClipboard(getContext(), text);
        lastCopiedText = text;
        copiedBar.setVisibility(VISIBLE);
        handler.removeCallbacks(hideCopiedBar);
        handler.postDelayed(hideCopiedBar, 12000);
        ClipboardWatch.checkNow(getContext());
    }

    private void saveText(String text) {
        if (text == null || text.trim().isEmpty()) return;
        Store.Item item = new Store(getContext()).add(text, source);
        Toast.makeText(getContext(),
                item == null ? "النص محفوظ من قبل" : "حُفظ في السجل",
                Toast.LENGTH_SHORT).show();
    }

    private void addWeighted(LinearLayout row, android.view.View v, float w) {
        LayoutParams lp = Ui.weight(w);
        lp.setMargins(Ui.dp(getContext(), 4), 0, Ui.dp(getContext(), 4), 0);
        row.addView(v, lp);
    }

    public String lastErrorDetails() { return lastErrorDetails; }

    @Override
    protected void onDetachedFromWindow() {
        if (currentJob != null) currentJob.cancel();
        super.onDetachedFromWindow();
    }
}
