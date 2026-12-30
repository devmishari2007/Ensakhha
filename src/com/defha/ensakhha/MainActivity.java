package com.defha.ensakhha;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Main UI: الرئيسية | السجل | اللغات | الإعدادات (Arabic RTL, iOS-like). */
public class MainActivity extends Activity {
    private static final int REQ_OVERLAY = 11;
    private static final int REQ_PROJECTION = 12;
    private static final int REQ_IMAGE = 13;
    private static final int REQ_EXPORT = 14;
    private static final int REQ_NOTIFICATIONS = 15;
    private static final int REQ_PACKS_SAVE = 16;
    private static final int REQ_PACKS_IMPORT = 17;

    private Ui.Palette p;
    private Prefs prefs;
    private Store store;
    private FrameLayout pageHost;
    private LinearLayout tabBar;
    private String currentTab = "home";
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private String pendingExportText;
    private String historyQuery = "";
    private LinearLayout historyListCard;
    // Language-pack screen state (survives row rebuilds while downloading).
    private final Set<String> selectedPacks = new HashSet<>();
    private final Map<String, String> packStatus = new HashMap<>();
    private final Map<String, long[]> packBytes = new HashMap<>();
    private List<String> downloadedCache = new ArrayList<>();
    private String langQuery = "";
    private LinearLayout langListCard;
    private TextView langSummary;
    private LinearLayout overallProgressCard;
    private ProgressBar overallBar;
    private TextView overallLabel;
    private List<String> pendingPackExport;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new Prefs(this);
        store = new Store(this);
        p = Ui.palette(this);
        getWindow().getDecorView().setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(p.bg);

        LinearLayout header = Ui.row(this);
        header.setPadding(Ui.dp(this, 20), Ui.dp(this, 18), Ui.dp(this, 20), Ui.dp(this, 6));
        header.addView(Ui.text(this, p, "انسخها", 28, p.text, true), Ui.weight(1f));
        root.addView(header, Ui.matchWrap());

        pageHost = new FrameLayout(this);
        root.addView(pageHost, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        tabBar = Ui.row(this);
        tabBar.setBackgroundColor(p.card);
        tabBar.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 12));
        root.addView(tabBar, Ui.matchWrap());
        setContentView(root);

        handleIntent(getIntent());
        showTab(currentTab);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
        showTab(currentTab);
    }

    private boolean lastBubbleRunning = false;

    @Override
    protected void onResume() {
        super.onResume();
        // Opt-in clipboard history check on app open (Android limit).
        boolean saved = ClipboardWatch.checkNow(this);
        if (pageHost != null && (saved || BubbleService.running != lastBubbleRunning)) {
            showTab(currentTab);
        }
        lastBubbleRunning = BubbleService.running;
    }

    @Override
    protected void onDestroy() {
        if (tts != null) { tts.stop(); tts.shutdown(); }
        super.onDestroy();
    }

    private void handleIntent(Intent intent) {
        if (intent == null) return;
        if (intent.hasExtra("open_tab")) {
            currentTab = intent.getStringExtra("open_tab");
        }
        if (intent.getBooleanExtra("start_bubble", false)) {
            intent.removeExtra("start_bubble");
            pageHost.post(this::requestBubbleStart);
        }
        String openText = intent.getStringExtra("open_text");
        if (openText != null && !openText.isEmpty()) {
            String source = intent.getStringExtra("open_source");
            boolean openTranslate = intent.getBooleanExtra("open_translate", false);
            intent.removeExtra("open_text");
            intent.removeExtra("open_translate");
            pageHost.post(() -> {
                showTextDetail(null, openText,
                        source == null ? Store.SRC_MANUAL : source, true);
                if (openTranslate) showTranslateDialog(openText);
            });
            return;
        }
        String action = intent.getAction();
        if (Intent.ACTION_SEND.equals(action)) {
            String type = intent.getType() == null ? "" : intent.getType();
            if (type.startsWith("text/")) {
                String shared = intent.getStringExtra(Intent.EXTRA_TEXT);
                if (shared != null && !shared.trim().isEmpty()) {
                    pageHost.post(() -> showTextDetail(null, shared, Store.SRC_SHARED, true));
                }
            } else if (type.startsWith("image/")) {
                Uri uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
                if (uri != null) pageHost.post(() -> loadImageForLens(uri));
            }
        }
    }

    // ---- Tabs ----

    private void showTab(String tab) {
        currentTab = tab;
        pageHost.removeAllViews();
        View page;
        switch (tab) {
            case "history": page = buildHistoryPage(); break;
            case "languages": page = buildLanguagesPage(); break;
            case "settings": page = buildSettingsPage(); break;
            default: page = buildHomePage(); break;
        }
        pageHost.addView(page, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        buildTabBar();
    }

    private void buildTabBar() {
        tabBar.removeAllViews();
        String[][] tabs = {
                {"home", "الرئيسية"}, {"history", "السجل"},
                {"languages", "اللغات"}, {"settings", "الإعدادات"}};
        for (String[] t : tabs) {
            TextView item = Ui.text(this, p, t[1], 14,
                    t[0].equals(currentTab) ? p.accent : p.sub,
                    t[0].equals(currentTab));
            item.setGravity(Gravity.CENTER);
            item.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
            item.setOnClickListener(v -> showTab(t[0]));
            tabBar.addView(item, Ui.weight(1f));
        }
    }

    private ScrollView scrollPage(LinearLayout content) {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        content.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 24));
        sv.addView(content, Ui.matchWrap());
        return sv;
    }

    private LinearLayout pageContent() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    // ---- Home ----

    private View buildHomePage() {
        LinearLayout content = pageContent();

        // Bubble card
        LinearLayout bubbleCard = Ui.card(this, p);
        LinearLayout titleRow = Ui.row(this);
        titleRow.addView(Ui.text(this, p, "الزر العائم", 18, p.text, true), Ui.weight(1f));
        TextView status = Ui.text(this, p, BubbleService.running ? "يعمل" : "متوقف",
                14, BubbleService.running ? Color.rgb(52, 199, 89) : p.sub, true);
        titleRow.addView(status, Ui.wrap());
        bubbleCard.addView(titleRow, Ui.matchWrap());
        bubbleCard.addView(Ui.spacer(this, 4));
        bubbleCard.addView(Ui.text(this, p,
                "اضغط الزر فوق أي تطبيق، وستظهر مربعات النص على الشاشة مثل العدسة لتنسخ ما تريد. يعمل دون نت.",
                14, p.sub, false));
        bubbleCard.addView(Ui.spacer(this, 12));
        if (BubbleService.running) {
            Button stop = Ui.dangerButton(this, p, "إيقاف الزر");
            stop.setOnClickListener(v -> {
                startService(new Intent(this, BubbleService.class)
                        .setAction(BubbleService.ACTION_STOP));
                pageHost.postDelayed(() -> showTab("home"), 400);
            });
            bubbleCard.addView(stop, Ui.matchWrap());
        } else {
            Button start = Ui.primaryButton(this, p, "تشغيل الزر");
            start.setOnClickListener(v -> requestBubbleStart());
            bubbleCard.addView(start, Ui.matchWrap());
            if (!OverlayCard.canOverlay(this)) {
                bubbleCard.addView(Ui.spacer(this, 8));
                Button perm = Ui.softButton(this, p, "منح إذن الظهور فوق التطبيقات");
                perm.setOnClickListener(v -> requestOverlayPermission());
                bubbleCard.addView(perm, Ui.matchWrap());
            }
        }
        content.addView(bubbleCard);

        // Image card
        LinearLayout imageCard = Ui.card(this, p);
        imageCard.addView(Ui.text(this, p, "استخراج من صورة", 18, p.text, true));
        imageCard.addView(Ui.spacer(this, 4));
        imageCard.addView(Ui.text(this, p,
                "اختر صورة وستظهر مربعات النص عليها لتنسخ ما تريد، دون إنترنت.",
                14, p.sub, false));
        imageCard.addView(Ui.spacer(this, 12));
        Button pick = Ui.primaryButton(this, p, "اختيار صورة");
        pick.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_GET_CONTENT)
                    .setType("image/*")
                    .addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(i, REQ_IMAGE);
        });
        imageCard.addView(pick, Ui.matchWrap());
        content.addView(imageCard);

        // Translate card
        content.addView(buildTranslateCard());

        // Recent items
        List<Store.Item> items = store.all();
        if (!items.isEmpty()) {
            LinearLayout recent = Ui.card(this, p);
            recent.addView(Ui.text(this, p, "أحدث العناصر", 18, p.text, true));
            int count = Math.min(5, items.size());
            for (int i = 0; i < count; i++) {
                recent.addView(itemRow(items.get(i)));
            }
            content.addView(recent);
        }
        return scrollPage(content);
    }

    private LinearLayout buildTranslateCard() {
        LinearLayout card = Ui.card(this, p);
        TranslateSheet sheet = new TranslateSheet(this, "", null);
        card.addView(sheet, Ui.matchWrap());
        return card;
    }

    /** Unified translation sheet as a dialog (detail/history/PROCESS_TEXT). */
    private void showTranslateDialog(String text) {
        ScrollView scroll = new ScrollView(this);
        final AlertDialog[] holder = new AlertDialog[1];
        TranslateSheet sheet = new TranslateSheet(this, text,
                new TranslateSheet.Listener() {
                    @Override public void onClose() {
                        if (holder[0] != null) holder[0].dismiss();
                    }
                    @Override public void onOpenLanguages() {
                        if (holder[0] != null) holder[0].dismiss();
                        showTab("languages");
                    }
                });
        sheet.setPadding(Ui.dp(this, 18), Ui.dp(this, 14),
                Ui.dp(this, 18), Ui.dp(this, 18));
        scroll.addView(sheet, Ui.matchWrap());
        holder[0] = new AlertDialog.Builder(this)
                .setView(scroll)
                .create();
        holder[0].show();
        sheet.autoTranslate();
    }

    // ---- History ----

    private View buildHistoryPage() {
        LinearLayout content = pageContent();
        LinearLayout searchCard = Ui.card(this, p);
        EditText search = editField("بحث في السجل", 1);
        search.setText(historyQuery);
        search.setSelection(search.getText().length());
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                historyQuery = s.toString();
                refreshHistoryList();
            }
        });
        searchCard.addView(search, Ui.matchWrap());
        if (!store.all().isEmpty()) {
            searchCard.addView(Ui.spacer(this, 10));
            Button export = Ui.softButton(this, p, "تصدير الكل ملفًا نصيًا");
            export.setOnClickListener(v -> {
                pendingExportText = store.exportAllText();
                Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                        .setType("text/plain")
                        .addCategory(Intent.CATEGORY_OPENABLE)
                        .putExtra(Intent.EXTRA_TITLE, "ensakhha-history.txt");
                startActivityForResult(i, REQ_EXPORT);
            });
            searchCard.addView(export, Ui.matchWrap());
        }
        content.addView(searchCard);

        historyListCard = Ui.card(this, p);
        content.addView(historyListCard);
        refreshHistoryList();
        return scrollPage(content);
    }

    private void refreshHistoryList() {
        if (historyListCard == null) return;
        historyListCard.removeAllViews();
        List<Store.Item> items = store.search(historyQuery);
        if (items.isEmpty()) {
            historyListCard.addView(Ui.text(this, p,
                    historyQuery.isEmpty()
                            ? "السجل فارغ. النصوص التي تحفظها ستظهر هنا."
                            : "لا نتائج مطابقة للبحث.",
                    15, p.sub, false));
        } else {
            for (Store.Item item : items) historyListCard.addView(itemRow(item));
        }
    }

    private View itemRow(Store.Item item) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
        String preview = item.text.replace("\n", " ");
        if (preview.length() > 110) preview = preview.substring(0, 110) + "…";
        TextView t = Ui.text(this, p, (item.pinned ? "مثبّت · " : "") + preview,
                15, p.text, false);
        t.setMaxLines(2);
        row.addView(t, Ui.matchWrap());
        String when = new SimpleDateFormat("d/M/yyyy HH:mm", Locale.US)
                .format(new Date(item.time));
        LinearLayout metaRow = Ui.row(this);
        metaRow.addView(Ui.text(this, p, item.source + " · " + when, 12, p.sub, false),
                Ui.weight(1f));
        Button rowTranslate = Ui.softButton(this, p, "ترجمة");
        rowTranslate.setOnClickListener(v -> showTranslateDialog(item.text));
        metaRow.addView(rowTranslate, Ui.wrap());
        row.addView(metaRow, Ui.matchWrap());
        row.setOnClickListener(v -> showTextDetail(item.id, item.text, item.source, false));
        View divider = new View(this);
        divider.setBackgroundColor(p.border);
        row.addView(divider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(this, 0.6f))));
        return row;
    }

    // ---- Text detail ----

    private void showTextDetail(Long itemId, String initialText, String source,
                                boolean isNew) {
        LinearLayout content = pageContent();
        LinearLayout card = Ui.card(this, p);
        card.addView(Ui.text(this, p, "النص", 18, p.text, true));
        card.addView(Ui.text(this, p, "المصدر: " + source, 13, p.sub, false));
        card.addView(Ui.spacer(this, 10));
        EditText edit = editField("", 5);
        edit.setText(initialText);
        card.addView(edit, Ui.matchWrap());

        // «نُسخ» bar after copying, with a translate button that stays
        // until closed (12s auto-hide), mirroring the lens panel.
        LinearLayout copiedBar = Ui.row(this);
        copiedBar.setVisibility(View.GONE);
        copiedBar.setPadding(0, Ui.dp(this, 10), 0, 0);
        copiedBar.addView(Ui.text(this, p, "نُسخ النص", 15, p.text, true),
                Ui.weight(1f));
        Button copiedTranslate = Ui.primaryButton(this, p, "ترجمة");
        copiedTranslate.setOnClickListener(v -> {
            copiedBar.setVisibility(View.GONE);
            showTranslateDialog(edit.getText().toString());
        });
        copiedBar.addView(copiedTranslate, Ui.wrap());
        Button copiedClose = Ui.softButton(this, p, "إغلاق");
        copiedClose.setOnClickListener(v -> copiedBar.setVisibility(View.GONE));
        LinearLayout.LayoutParams copiedCloseLp = Ui.wrap();
        copiedCloseLp.setMargins(Ui.dp(this, 6), 0, 0, 0);
        copiedBar.addView(copiedClose, copiedCloseLp);
        card.addView(copiedBar, Ui.matchWrap());

        // Detected links / phones / emails
        LinearLayout detected = new LinearLayout(this);
        detected.setOrientation(LinearLayout.VERTICAL);
        card.addView(detected, Ui.matchWrap());
        Runnable refreshDetected = () -> {
            detected.removeAllViews();
            String text = edit.getText().toString();
            for (String link : TextTools.extractLinks(text)) {
                detected.addView(detectedRow("رابط: " + link, () -> {
                    String url = link.startsWith("www.") ? "https://" + link : link;
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                    } catch (Exception e) { toast("تعذّر فتح الرابط"); }
                }));
            }
            for (String phone : TextTools.extractPhones(text)) {
                detected.addView(detectedRow("اتصال: " + phone, () -> {
                    try {
                        startActivity(new Intent(Intent.ACTION_DIAL,
                                Uri.parse("tel:" + phone.replaceAll("[^0-9+]", ""))));
                    } catch (Exception e) { toast("تعذّر فتح الاتصال"); }
                }));
            }
            for (String email : TextTools.extractEmails(text)) {
                detected.addView(detectedRow("بريد: " + email, () -> {
                    try {
                        startActivity(new Intent(Intent.ACTION_SENDTO,
                                Uri.parse("mailto:" + email)));
                    } catch (Exception e) { toast("تعذّر فتح البريد"); }
                }));
            }
        };
        refreshDetected.run();

        LinearLayout row1 = Ui.row(this);
        Button copy = Ui.primaryButton(this, p, "نسخ");
        copy.setOnClickListener(v -> {
            ClipboardWatch.copyToClipboard(this, edit.getText().toString());
            copiedBar.setVisibility(View.VISIBLE);
            copiedBar.postDelayed(
                    () -> copiedBar.setVisibility(View.GONE), 12000);
        });
        Button share = Ui.softButton(this, p, "مشاركة");
        share.setOnClickListener(v -> shareText(edit.getText().toString()));
        Button translate = Ui.softButton(this, p, "ترجمة");
        translate.setOnClickListener(v ->
                showTranslateDialog(edit.getText().toString()));
        addWeighted(row1, copy); addWeighted(row1, share); addWeighted(row1, translate);
        card.addView(Ui.spacer(this, 12));
        card.addView(row1, Ui.matchWrap());

        LinearLayout row2 = Ui.row(this);
        Button save = Ui.softButton(this, p, itemId == null ? "حفظ في السجل" : "حفظ التعديل");
        save.setOnClickListener(v -> {
            String text = edit.getText().toString();
            if (itemId == null) {
                Store.Item item = store.add(text, source);
                toast(item == null ? "النص محفوظ من قبل" : "حُفظ في السجل");
            } else {
                store.updateText(itemId, text);
                toast("حُفظ التعديل");
            }
            refreshDetected.run();
        });
        Button speak = Ui.softButton(this, p, "نطق");
        speak.setOnClickListener(v -> speakText(edit.getText().toString()));
        Button tools = Ui.softButton(this, p, "أدوات النص");
        tools.setOnClickListener(v -> showTextTools(edit, refreshDetected));
        addWeighted(row2, save); addWeighted(row2, speak); addWeighted(row2, tools);
        card.addView(Ui.spacer(this, 8));
        card.addView(row2, Ui.matchWrap());

        if (itemId != null) {
            LinearLayout row3 = Ui.row(this);
            Button pin = Ui.softButton(this, p, "تثبيت / إلغاء التثبيت");
            pin.setOnClickListener(v -> {
                store.togglePin(itemId);
                toast("تم");
                showTab("history");
            });
            Button delete = Ui.dangerButton(this, p, "حذف");
            delete.setOnClickListener(v -> new AlertDialog.Builder(this)
                    .setTitle("حذف هذا العنصر؟")
                    .setPositiveButton("حذف", (d, w) -> {
                        store.remove(itemId);
                        showTab("history");
                    })
                    .setNegativeButton("إلغاء", null)
                    .show());
            addWeighted(row3, pin); addWeighted(row3, delete);
            card.addView(Ui.spacer(this, 8));
            card.addView(row3, Ui.matchWrap());
        }
        content.addView(card);
        pageHost.removeAllViews();
        pageHost.addView(scrollPage(content), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private View detectedRow(String label, Runnable action) {
        TextView t = Ui.text(this, p, label, 14, p.accent, false);
        t.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 2));
        t.setOnClickListener(v -> action.run());
        return t;
    }

    private void showTextTools(EditText edit, Runnable after) {
        String[] options = {
                "تنظيف الأسطر الزائدة", "دمج الأسطر",
                "استخراج الروابط فقط", "استخراج الأرقام فقط",
                "استخراج أرقام الهواتف فقط", "استخراج البريد فقط"};
        new AlertDialog.Builder(this)
                .setTitle("أدوات النص")
                .setItems(options, (d, which) -> {
                    String text = edit.getText().toString();
                    String result;
                    switch (which) {
                        case 0: result = TextTools.cleanExtraLines(text); break;
                        case 1: result = TextTools.mergeLines(text); break;
                        case 2: result = TextTools.joinLines(TextTools.extractLinks(text)); break;
                        case 3: result = TextTools.joinLines(TextTools.extractNumbers(text)); break;
                        case 4: result = TextTools.joinLines(TextTools.extractPhones(text)); break;
                        default: result = TextTools.joinLines(TextTools.extractEmails(text)); break;
                    }
                    if (result.isEmpty()) toast("لا نتيجة لهذه الأداة");
                    else {
                        edit.setText(result);
                        after.run();
                    }
                })
                .show();
    }

    private void speakText(String text) {
        if (text == null || text.trim().isEmpty()) return;
        Runnable speak = () -> {
            Locale locale = TextTools.containsArabic(text)
                    ? new Locale("ar") : Locale.ENGLISH;
            int res = tts.setLanguage(locale);
            if (res == TextToSpeech.LANG_MISSING_DATA
                    || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                toast("نطق هذه اللغة غير متوفر على الجهاز");
                return;
            }
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "ensakhha");
        };
        if (tts == null) {
            tts = new TextToSpeech(this, status -> {
                ttsReady = status == TextToSpeech.SUCCESS;
                if (ttsReady) speak.run();
                else toast("النطق غير متوفر على هذا الجهاز");
            });
        } else if (ttsReady) {
            speak.run();
        } else {
            toast("النطق غير متوفر على هذا الجهاز");
        }
    }

    // ---- Languages page ----

    private View buildLanguagesPage() {
        LinearLayout content = pageContent();
        LinearLayout card = Ui.card(this, p);
        card.addView(Ui.text(this, p, "حزم لغات الترجمة", 18, p.text, true));
        card.addView(Ui.spacer(this, 4));
        card.addView(Ui.text(this, p,
                "بعد تنزيل حزمتي لغة المصدر والهدف تعمل الترجمة أوفلاين بالكامل داخل الجهاز. كل حزمة نحو ٣٠ ميغابايت، تنزّل مرة واحدة بضغطتك فقط، ولا تنزيل تلقائي أبدًا. الإنجليزية مضمنة دائمًا.",
                14, p.sub, false));
        content.addView(card);

        LinearLayout actions = Ui.card(this, p);
        EditText search = editField("ابحث عن لغة", 1);
        search.setText(langQuery);
        search.setSelection(search.getText().length());
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                langQuery = s.toString();
                refreshLanguagesList();
            }
        });
        actions.addView(search, Ui.matchWrap());
        actions.addView(Ui.spacer(this, 10));
        langSummary = Ui.text(this, p, "", 14, p.sub, false);
        actions.addView(langSummary, Ui.matchWrap());
        actions.addView(Ui.spacer(this, 10));
        LinearLayout row1 = Ui.row(this);
        Button downloadSel = Ui.primaryButton(this, p, "تنزيل المحدد");
        downloadSel.setOnClickListener(v -> confirmDownloadSelected());
        Button exportBtn = Ui.softButton(this, p, "تصدير الحزم");
        exportBtn.setOnClickListener(v -> exportSelectedPacks());
        addWeighted(row1, downloadSel);
        addWeighted(row1, exportBtn);
        actions.addView(row1, Ui.matchWrap());
        actions.addView(Ui.spacer(this, 8));
        Button importBtn = Ui.softButton(this, p, "استيراد حزم من ملف");
        importBtn.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .setType("application/zip")
                    .addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(i, REQ_PACKS_IMPORT);
        });
        actions.addView(importBtn, Ui.matchWrap());
        actions.addView(Ui.spacer(this, 6));
        actions.addView(Ui.text(this, p,
                "حدّد الحزم بالمربعات: غير المنزّلة للتنزيل، والمنزّلة للتصدير ملفًا واحدًا ترسله لصديق ليستورده دون نت.",
                13, p.sub, false));
        content.addView(actions);

        overallProgressCard = Ui.card(this, p);
        overallProgressCard.setVisibility(View.GONE);
        overallLabel = Ui.text(this, p, "", 14, p.text, true);
        overallProgressCard.addView(overallLabel, Ui.matchWrap());
        overallProgressCard.addView(Ui.spacer(this, 8));
        overallBar = new ProgressBar(this, null,
                android.R.attr.progressBarStyleHorizontal);
        overallBar.setMax(100);
        overallProgressCard.addView(overallBar, Ui.matchWrap());
        content.addView(overallProgressCard);

        langListCard = Ui.card(this, p);
        langListCard.addView(Ui.text(this, p, "جارٍ فحص الحزم المنزّلة…", 15, p.sub, false));
        content.addView(langListCard);
        Translate.downloadedLanguages(downloaded -> {
            downloadedCache = downloaded;
            refreshLanguagesList();
        });
        refreshLangSummary();
        return scrollPage(content);
    }

    private void refreshLangSummary() {
        if (langSummary == null) return;
        int toDownload = 0;
        int toExport = 0;
        for (String code : selectedPacks) {
            if (downloadedCache.contains(code)) toExport++;
            else toDownload++;
        }
        if (selectedPacks.isEmpty()) {
            langSummary.setText("لم تحدد حزمًا بعد. المنزّلة الآن: "
                    + PackLogic.arabicNumber(downloadedCache.size())
                    + " من " + PackLogic.arabicNumber(Translate.LANGS.length) + " لغة.");
        } else {
            langSummary.setText("المحدد: " + PackLogic.arabicNumber(selectedPacks.size())
                    + " · للتنزيل " + PackLogic.arabicNumber(toDownload)
                    + " (نحو " + PackLogic.mb(toDownload * PackLogic.APPROX_PACK_BYTES)
                    + " ميغابايت) · للتصدير " + PackLogic.arabicNumber(toExport));
        }
    }

    private void refreshLanguagesList() {
        if (langListCard == null) return;
        refreshLangSummary();
        langListCard.removeAllViews();
        String q = langQuery.trim();
        int shown = 0;
        for (Translate.Lang lang : Translate.LANGS) {
            if (!q.isEmpty() && !lang.nameAr.contains(q)
                    && !lang.code.contains(q.toLowerCase(Locale.US))) continue;
            shown++;
            boolean has = downloadedCache.contains(lang.code);
            String status = packStatus.get(lang.code);
            LinearLayout row = Ui.row(this);
            row.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
            CheckBox check = new CheckBox(this);
            check.setChecked(selectedPacks.contains(lang.code));
            check.setEnabled(!"en".equals(lang.code)
                    && !"downloading".equals(status) && !"queued".equals(status));
            check.setOnCheckedChangeListener((v, on) -> {
                if (on) selectedPacks.add(lang.code);
                else selectedPacks.remove(lang.code);
                refreshLangSummary();
            });
            row.addView(check, Ui.wrap());
            LinearLayout labels = new LinearLayout(this);
            labels.setOrientation(LinearLayout.VERTICAL);
            labels.addView(Ui.text(this, p, lang.nameAr, 16, p.text, false));
            String statusText;
            int statusColor;
            if ("en".equals(lang.code)) {
                statusText = "مضمنة دائمًا · تعمل دون نت";
                statusColor = Color.rgb(52, 199, 89);
            } else if ("downloading".equals(status)) {
                long[] b = packBytes.get(lang.code);
                if (b != null && b[0] > 0) {
                    statusText = "ينزّل الآن · نزل " + PackLogic.mb(b[0])
                            + " من " + PackLogic.mb(b[1] > 0 ? b[1]
                                    : PackLogic.APPROX_PACK_BYTES)
                            + " ميغابايت" + (b[1] > 0 ? "" : " تقريبًا")
                            + " · بقى " + PackLogic.mb(PackLogic.remaining(b[0], b[1]))
                            + " · " + PackLogic.arabicNumber(
                                    PackLogic.percent(b[0], b[1])) + "٪";
                } else {
                    statusText = "ينزّل الآن…";
                }
                statusColor = p.accent;
            } else if ("queued".equals(status)) {
                statusText = "بانتظار التنزيل";
                statusColor = p.sub;
            } else if ("failed".equals(status)) {
                statusText = "فشل التنزيل · اضغط إعادة";
                statusColor = p.danger;
            } else if (has) {
                statusText = "منزّلة · تعمل دون نت";
                statusColor = Color.rgb(52, 199, 89);
            } else {
                statusText = "غير منزّلة · نحو ٣٠ ميغابايت";
                statusColor = p.sub;
            }
            labels.addView(Ui.text(this, p, statusText, 12, statusColor, false));
            if ("downloading".equals(status)) {
                ProgressBar bar = new ProgressBar(this, null,
                        android.R.attr.progressBarStyleHorizontal);
                bar.setMax(100);
                long[] b = packBytes.get(lang.code);
                if (b != null && b[0] > 0) {
                    bar.setProgress(PackLogic.percent(b[0], b[1]));
                } else {
                    bar.setIndeterminate(true);
                }
                LinearLayout.LayoutParams barLp = Ui.matchWrap();
                barLp.setMargins(0, Ui.dp(this, 6), Ui.dp(this, 8), 0);
                labels.addView(bar, barLp);
            }
            row.addView(labels, Ui.weight(1f));
            if (!"en".equals(lang.code)
                    && !"downloading".equals(status) && !"queued".equals(status)) {
                Button btn = has ? Ui.dangerButton(this, p, "حذف")
                        : Ui.primaryButton(this, p,
                                "failed".equals(status) ? "إعادة" : "تنزيل");
                btn.setOnClickListener(v -> {
                    if (has) {
                        new AlertDialog.Builder(this)
                                .setTitle("حذف حزمة " + lang.nameAr + "؟")
                                .setPositiveButton("حذف", (d, w) ->
                                        Translate.deletePack(lang.code, (ok, msg) -> {
                                            toast(msg);
                                            selectedPacks.remove(lang.code);
                                            packStatus.remove(lang.code);
                                            Translate.downloadedLanguages(downloaded -> {
                                                downloadedCache = downloaded;
                                                refreshLanguagesList();
                                            });
                                        }))
                                .setNegativeButton("إلغاء", null)
                                .show();
                    } else {
                        List<String> one = new ArrayList<>();
                        one.add(lang.code);
                        startPackQueue(one);
                    }
                });
                row.addView(btn, Ui.wrap());
            }
            langListCard.addView(row, Ui.matchWrap());
            View divider = new View(this);
            divider.setBackgroundColor(p.border);
            langListCard.addView(divider, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(this, 0.6f))));
        }
        if (shown == 0) {
            langListCard.addView(Ui.text(this, p, "لا لغة مطابقة للبحث", 15, p.sub, false));
        }
    }

    private void confirmDownloadSelected() {
        List<String> queue = new ArrayList<>();
        for (Translate.Lang lang : Translate.LANGS) {
            if (selectedPacks.contains(lang.code)
                    && !downloadedCache.contains(lang.code)) {
                queue.add(lang.code);
            }
        }
        if (queue.isEmpty()) {
            toast("حدّد حزمًا غير منزّلة أولًا");
            return;
        }
        long approx = queue.size() * PackLogic.APPROX_PACK_BYTES;
        if (queue.size() >= 3) {
            new AlertDialog.Builder(this)
                    .setTitle("تنزيل " + PackLogic.arabicNumber(queue.size()) + " حزم؟")
                    .setMessage("كل حزمة نحو ٣٠ ميغابايت، والمجموع التقريبي "
                            + PackLogic.mb(approx)
                            + " ميغابايت. ستنزّل بالتسلسل واحدة بعد الأخرى، وبعدها تعمل دون نت.")
                    .setPositiveButton("تنزيل", (d, w) -> startPackQueue(queue))
                    .setNegativeButton("إلغاء", null)
                    .show();
        } else {
            startPackQueue(queue);
        }
    }

    /** Sequential pack downloads with per-pack and overall progress. */
    private void startPackQueue(List<String> queue) {
        if (queue.isEmpty()) return;
        for (String code : queue) packStatus.put(code, "queued");
        refreshLanguagesList();
        downloadNextPack(new ArrayList<>(queue), 0, queue.size());
    }

    private void downloadNextPack(List<String> queue, int index, int total) {
        if (index >= queue.size()) {
            if (overallProgressCard != null) {
                overallProgressCard.setVisibility(View.GONE);
            }
            Translate.downloadedLanguages(downloaded -> {
                downloadedCache = downloaded;
                refreshLanguagesList();
            });
            toast("انتهى تنزيل الحزم المحددة");
            return;
        }
        String code = queue.get(index);
        packStatus.put(code, "downloading");
        packBytes.remove(code);
        if (overallProgressCard != null) {
            overallProgressCard.setVisibility(View.VISIBLE);
            overallBar.setProgress(index * 100 / total);
            overallLabel.setText("تنزيل الحزم: " + PackLogic.arabicNumber(index + 1)
                    + " من " + PackLogic.arabicNumber(total)
                    + " · " + Translate.nameOf(code));
        }
        refreshLanguagesList();
        Translate.downloadPack(this, code, new Translate.DownloadCallback() {
            @Override public void onProgress(long done, long totalBytes) {
                packBytes.put(code, new long[]{done, totalBytes});
                if (overallBar != null) {
                    int packPct = PackLogic.percent(done, totalBytes);
                    overallBar.setProgress((index * 100 + packPct) / total);
                    overallLabel.setText("تنزيل الحزم: "
                            + PackLogic.arabicNumber(index + 1) + " من "
                            + PackLogic.arabicNumber(total) + " · "
                            + Translate.nameOf(code) + " · نزل "
                            + PackLogic.mb(done) + " من "
                            + PackLogic.mb(totalBytes > 0 ? totalBytes
                                    : PackLogic.APPROX_PACK_BYTES)
                            + " ميغابايت" + (totalBytes > 0 ? "" : " تقريبًا")
                            + " · بقى " + PackLogic.mb(
                                    PackLogic.remaining(done, totalBytes)));
                }
                refreshLanguagesList();
            }
            @Override public void onDone(boolean ok, String message) {
                packStatus.put(code, ok ? "done" : "failed");
                if (ok) {
                    if (!downloadedCache.contains(code)) downloadedCache.add(code);
                } else {
                    toast(message);
                }
                refreshLanguagesList();
                downloadNextPack(queue, index + 1, total);
            }
        });
    }

    private void exportSelectedPacks() {
        List<String> codes = new ArrayList<>();
        for (Translate.Lang lang : Translate.LANGS) {
            if (selectedPacks.contains(lang.code)
                    && downloadedCache.contains(lang.code)
                    && !"en".equals(lang.code)) {
                codes.add(lang.code);
            }
        }
        if (codes.isEmpty()) {
            toast("حدّد حزمًا منزّلة أولًا لتصديرها");
            return;
        }
        pendingPackExport = codes;
        new AlertDialog.Builder(this)
                .setTitle("تصدير " + PackLogic.arabicNumber(codes.size()) + " حزم")
                .setMessage("سينتج ملف واحد Ensakhha-packs.zip فيه الحزم المحددة، يرسل لصديق ليستورده من شاشة اللغات دون نت.")
                .setPositiveButton("مشاركة الملف", (d, w) -> sharePackExport(codes))
                .setNeutralButton("حفظ ملف", (d, w) -> {
                    Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                            .setType("application/zip")
                            .addCategory(Intent.CATEGORY_OPENABLE)
                            .putExtra(Intent.EXTRA_TITLE, "Ensakhha-packs.zip");
                    startActivityForResult(i, REQ_PACKS_SAVE);
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private void sharePackExport(List<String> codes) {
        File outFile = new File(getCacheDir(), "Ensakhha-packs.zip");
        AlertDialog dialog = progressDialog("تصدير الحزم", "جارٍ تجهيز الملف…");
        try {
            OutputStream out = new FileOutputStream(outFile);
            Packs.exportPacks(this, codes, out, new Packs.Progress() {
                @Override public void onProgress(String stage) {
                    setProgressDialogText(dialog, stage);
                }
                @Override public void onDone(boolean ok, String message, String details) {
                    dialog.dismiss();
                    if (!ok) {
                        showPackError("تعذّر التصدير", message, details);
                        return;
                    }
                    try {
                        Uri uri = androidx.core.content.FileProvider.getUriForFile(
                                MainActivity.this,
                                "com.defha.ensakhha.fileprovider", outFile);
                        Intent send = new Intent(Intent.ACTION_SEND)
                                .setType("application/zip")
                                .putExtra(Intent.EXTRA_STREAM, uri)
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        startActivity(Intent.createChooser(send, "إرسال ملف الحزم"));
                    } catch (Exception e) {
                        showPackError("تعذّرت المشاركة",
                                "جرّب «حفظ ملف» بدل المشاركة.",
                                e.getClass().getSimpleName() + ": " + e.getMessage());
                    }
                }
            });
        } catch (Exception e) {
            dialog.dismiss();
            showPackError("تعذّر التصدير", "تعذّر إنشاء ملف الحزم.",
                    e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    private void importPacksFrom(Uri uri) {
        AlertDialog dialog = progressDialog("استيراد الحزم", "جارٍ فحص الملف…");
        InputStream in;
        try {
            in = getContentResolver().openInputStream(uri);
            if (in == null) throw new IllegalStateException("openInputStream null");
        } catch (Exception e) {
            dialog.dismiss();
            showPackError("تعذّر الاستيراد", "تعذّر فتح الملف المحدد.",
                    e.getClass().getSimpleName() + ": " + e.getMessage());
            return;
        }
        Packs.importPacks(this, in, new Packs.ImportProgress() {
            @Override public void onProgress(String stage) {
                setProgressDialogText(dialog, stage);
            }
            @Override public void onDone(boolean ok, String message,
                                         String details, List<String> languages) {
                if (!ok) {
                    dialog.dismiss();
                    showPackError("تعذّر الاستيراد", message, details);
                    return;
                }
                setProgressDialogText(dialog, "جارٍ التحقق أن الحزم تعمل…");
                verifyImportedPacks(languages, 0, new StringBuilder(), dialog);
            }
        });
    }

    /** Verify each imported pack with ML Kit + a short test translation. */
    private void verifyImportedPacks(List<String> languages, int index,
                                     StringBuilder report, AlertDialog dialog) {
        if (index >= languages.size()) {
            dialog.dismiss();
            Translate.downloadedLanguages(downloaded -> {
                downloadedCache = downloaded;
                refreshLanguagesList();
            });
            new AlertDialog.Builder(this)
                    .setTitle("نتيجة استيراد الحزم")
                    .setMessage(report.toString().trim())
                    .setPositiveButton("حسنًا", null)
                    .setNeutralButton("نسخ التفاصيل", (d, w) ->
                            ClipboardWatch.copyToClipboard(this, report.toString()))
                    .show();
            return;
        }
        String code = languages.get(index);
        Translate.isDownloaded(code, downloaded -> {
            if (!downloaded) {
                report.append(Translate.nameOf(code))
                        .append(": لم يتعرف عليها محرك الترجمة بعد.\n");
                verifyImportedPacks(languages, index + 1, report, dialog);
                return;
            }
            // Short real translation test (English pivot -> language).
            Translate.translate("hello", "en", code, new Translate.Callback() {
                @Override public void onResult(String result) {
                    report.append(Translate.nameOf(code))
                            .append(": تعمل دون نت (اختبار: hello ← ")
                            .append(result).append(")\n");
                    verifyImportedPacks(languages, index + 1, report, dialog);
                }
                @Override public void onError(String message, String missingLang) {
                    report.append(Translate.nameOf(code))
                            .append(": معروفة للمحرك لكن اختبار الترجمة فشل: ")
                            .append(message).append('\n');
                    verifyImportedPacks(languages, index + 1, report, dialog);
                }
            });
        });
    }

    private AlertDialog progressDialog(String title, String message) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 20), Ui.dp(this, 12), Ui.dp(this, 20), Ui.dp(this, 4));
        ProgressBar bar = new ProgressBar(this);
        box.addView(bar, Ui.wrap());
        TextView label = Ui.text(this, p, message, 14, p.sub, false);
        label.setTag("progressLabel");
        label.setPadding(0, Ui.dp(this, 10), 0, 0);
        box.addView(label, Ui.matchWrap());
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(box)
                .setCancelable(false)
                .create();
        dialog.show();
        return dialog;
    }

    private void setProgressDialogText(AlertDialog dialog, String text) {
        try {
            View label = dialog.getWindow().getDecorView()
                    .findViewWithTag("progressLabel");
            if (label instanceof TextView) ((TextView) label).setText(text);
        } catch (Exception ignored) {
        }
    }

    private void showPackError(String title, String message, String details) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("حسنًا", null)
                .setNeutralButton("نسخ تفاصيل الخطأ", (d, w) ->
                        ClipboardWatch.copyToClipboard(this, details))
                .show();
    }

    // ---- Settings page ----

    private View buildSettingsPage() {
        LinearLayout content = pageContent();

        LinearLayout copied = Ui.card(this, p);
        copied.addView(Ui.text(this, p, "سجل المنسوخات", 18, p.text, true));
        copied.addView(switchRow("حفظ ما أنسخه", prefs.saveCopied(), v -> {
            prefs.setSaveCopied(v);
            if (v) {
                // Don't immediately save whatever was copied before enabling.
                ClipboardWatch.markOwnCopy(this, currentClipboardText());
            }
        }));
        copied.addView(Ui.text(this, p,
                "عند تفعيله فقط: يُفحص ما نسخته عند فتح التطبيق أو ضغط الزر العائم ويُحفظ في السجل. أندرويد لا يسمح بالمراقبة الصامتة بالخلفية.",
                13, p.sub, false));
        copied.addView(switchRow("مرشح المحتوى الحساس", prefs.sensitiveFilter(),
                prefs::setSensitiveFilter));
        copied.addView(Ui.text(this, p,
                "لا يحفظ ما يبدو رمز تحقق أو كلمة سر أو رقم بطاقة.",
                13, p.sub, false));
        content.addView(copied);

        LinearLayout extract = Ui.card(this, p);
        extract.addView(Ui.text(this, p, "الاستخراج", 18, p.text, true));
        LinearLayout langRow = Ui.row(this);
        langRow.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
        langRow.addView(Ui.text(this, p, "لغة الاستخراج الافتراضية", 15, p.text, false),
                Ui.weight(1f));
        Button langBtn = Ui.softButton(this, p, Ocr.langLabel(prefs.ocrLang()));
        langBtn.setOnClickListener(v -> {
            String[] names = {"عربي", "إنجليزي", "مختلط"};
            String[] codes = {"ara", "eng", "ara+eng"};
            int checked = 2;
            for (int i = 0; i < codes.length; i++) {
                if (codes[i].equals(prefs.ocrLang())) checked = i;
            }
            new AlertDialog.Builder(this)
                    .setTitle("لغة الاستخراج الافتراضية")
                    .setSingleChoiceItems(names, checked, (d, which) -> {
                        prefs.setOcrLang(codes[which]);
                        d.dismiss();
                        showTab("settings");
                    })
                    .show();
        });
        langRow.addView(langBtn, Ui.wrap());
        extract.addView(langRow, Ui.matchWrap());
        extract.addView(switchRow("نسخ تلقائي بعد الاستخراج", prefs.autoCopy(),
                prefs::setAutoCopy));
        extract.addView(switchRow("حفظ تلقائي في السجل", prefs.autoSave(),
                prefs::setAutoSave));
        content.addView(extract);

        LinearLayout bubble = Ui.card(this, p);
        bubble.addView(Ui.text(this, p, "الزر العائم", 18, p.text, true));
        bubble.addView(sliderRow("الحجم", prefs.bubbleSizeDp(), 40, 76, v -> {
            prefs.setBubbleSizeDp(v);
            refreshBubble();
        }));
        bubble.addView(sliderRow("الشفافية", prefs.bubbleAlpha(), 30, 100, v -> {
            prefs.setBubbleAlpha(v);
            refreshBubble();
        }));
        content.addView(bubble);

        LinearLayout appearance = Ui.card(this, p);
        appearance.addView(Ui.text(this, p, "المظهر", 18, p.text, true));
        LinearLayout themeRow = Ui.row(this);
        themeRow.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
        themeRow.addView(Ui.text(this, p, "الوضع", 15, p.text, false), Ui.weight(1f));
        String themeName = "dark".equals(prefs.theme()) ? "داكن"
                : "light".equals(prefs.theme()) ? "فاتح" : "النظام";
        Button themeBtn = Ui.softButton(this, p, themeName);
        themeBtn.setOnClickListener(v -> {
            String[] names = {"النظام", "فاتح", "داكن"};
            String[] codes = {"system", "light", "dark"};
            int checked = 0;
            for (int i = 0; i < codes.length; i++) {
                if (codes[i].equals(prefs.theme())) checked = i;
            }
            new AlertDialog.Builder(this)
                    .setTitle("المظهر")
                    .setSingleChoiceItems(names, checked, (d, which) -> {
                        prefs.setTheme(codes[which]);
                        d.dismiss();
                        recreate();
                    })
                    .show();
        });
        themeRow.addView(themeBtn, Ui.wrap());
        appearance.addView(themeRow, Ui.matchWrap());
        content.addView(appearance);

        LinearLayout about = Ui.card(this, p);
        about.addView(Ui.text(this, p, "عن التطبيق", 18, p.text, true));
        about.addView(Ui.spacer(this, 4));
        about.addView(Ui.text(this, p, "انسخها ١٫٣ — استخراج النص يعمل على الجهاز دون نت دائمًا. الترجمة أوفلاين بحزم اللغات، وإن غابت حزمة يمكنك بضغطتك الترجمة بالإنترنت أو تنزيل الحزمة.",
                14, p.sub, false));
        about.addView(Ui.spacer(this, 10));
        Button devInfo = Ui.softButton(this, p, "معلوماتي");
        devInfo.setOnClickListener(v -> DeveloperInfo.show(this,
                p.accent, p.text, p.sub, p.card));
        about.addView(devInfo, Ui.matchWrap());
        about.addView(Ui.spacer(this, 8));
        Button legal = Ui.softButton(this, p, "الإشعارات القانونية");
        legal.setOnClickListener(v -> showLegalNotices());
        about.addView(legal, Ui.matchWrap());
        content.addView(about);

        return scrollPage(content);
    }

    private String currentClipboardText() {
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager)
                    getSystemService(CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip()
                    && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence cs = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
                return cs == null ? "" : cs.toString();
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    private interface BoolChange { void onChange(boolean v); }
    private interface IntChange { void onChange(int v); }

    private View switchRow(String label, boolean value, BoolChange cb) {
        LinearLayout row = Ui.row(this);
        row.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
        row.addView(Ui.text(this, p, label, 15, p.text, false), Ui.weight(1f));
        Switch sw = new Switch(this);
        sw.setChecked(value);
        sw.setOnCheckedChangeListener((b, checked) -> cb.onChange(checked));
        row.addView(sw, Ui.wrap());
        return row;
    }

    private View sliderRow(String label, int value, int min, int max, IntChange cb) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        LinearLayout row = Ui.row(this);
        row.addView(Ui.text(this, p, label, 15, p.text, false), Ui.weight(1f));
        TextView valueView = Ui.text(this, p, String.valueOf(value), 14, p.sub, false);
        row.addView(valueView, Ui.wrap());
        wrap.addView(row, Ui.matchWrap());
        SeekBar seek = new SeekBar(this);
        seek.setMax(max - min);
        seek.setProgress(value - min);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int progress, boolean fromUser) {
                int v = progress + min;
                valueView.setText(String.valueOf(v));
                if (fromUser) cb.onChange(v);
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        wrap.addView(seek, Ui.matchWrap());
        return wrap;
    }

    private void refreshBubble() {
        if (BubbleService.running) {
            startService(new Intent(this, BubbleService.class)
                    .setAction(BubbleService.ACTION_REFRESH));
        }
    }

    private void showLegalNotices() {
        String text;
        try (InputStream in = getAssets().open("notices.txt")) {
            byte[] data = new byte[in.available()];
            int off = 0;
            while (off < data.length) {
                int n = in.read(data, off, data.length - off);
                if (n < 0) break;
                off += n;
            }
            text = new String(data, StandardCharsets.UTF_8);
        } catch (Exception e) {
            text = "تعذّر قراءة ملف الإشعارات.";
        }
        TextView tv = Ui.text(this, p, text, 13, p.text, false);
        tv.setPadding(Ui.dp(this, 20), Ui.dp(this, 16), Ui.dp(this, 20), Ui.dp(this, 16));
        ScrollView sv = new ScrollView(this);
        sv.addView(tv, Ui.matchWrap());
        new AlertDialog.Builder(this)
                .setTitle("الإشعارات القانونية")
                .setView(sv)
                .setPositiveButton("حسنًا", null)
                .show();
    }

    // ---- Bubble start / permissions ----

    private void requestBubbleStart() {
        if (BubbleService.running) {
            toast("الزر يعمل بالفعل");
            return;
        }
        if (!OverlayCard.canOverlay(this)) {
            new AlertDialog.Builder(this)
                    .setTitle("إذن الظهور فوق التطبيقات")
                    .setMessage("يحتاج الزر العائم إذن الظهور فوق التطبيقات الأخرى. ستفتح صفحة الإعدادات لمنحه مرة واحدة.")
                    .setPositiveButton("فتح الإعدادات", (d, w) -> requestOverlayPermission())
                    .setNegativeButton("إلغاء", null)
                    .show();
            return;
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    REQ_NOTIFICATIONS);
            // Continue regardless: the service notification is minimal.
        }
        MediaProjectionManager mpm = (MediaProjectionManager)
                getSystemService(MEDIA_PROJECTION_SERVICE);
        startActivityForResult(mpm.createScreenCaptureIntent(), REQ_PROJECTION);
    }

    private void requestOverlayPermission() {
        Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName()));
        startActivityForResult(i, REQ_OVERLAY);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_OVERLAY) {
            if (OverlayCard.canOverlay(this)) {
                toast("تم منح الإذن");
                requestBubbleStart();
            } else {
                toast("لم يُمنح الإذن بعد");
                showTab(currentTab);
            }
        } else if (requestCode == REQ_PROJECTION) {
            if (resultCode == RESULT_OK && data != null) {
                Intent service = new Intent(this, BubbleService.class)
                        .setAction(BubbleService.ACTION_START)
                        .putExtra("resultCode", resultCode)
                        .putExtra("data", data);
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(service);
                else startService(service);
                toast("الزر العائم يعمل الآن فوق التطبيقات");
                pageHost.postDelayed(() -> showTab("home"), 500);
            } else {
                toast("لم يتم منح موافقة تصوير الشاشة");
            }
        } else if (requestCode == REQ_IMAGE) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                loadImageForLens(data.getData());
            }
        } else if (requestCode == REQ_PACKS_SAVE) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null
                    && pendingPackExport != null) {
                AlertDialog dialog = progressDialog("تصدير الحزم", "جارٍ كتابة الملف…");
                try {
                    OutputStream out = getContentResolver()
                            .openOutputStream(data.getData());
                    if (out == null) throw new IllegalStateException("openOutputStream null");
                    Packs.exportPacks(this, pendingPackExport, out,
                            new Packs.Progress() {
                                @Override public void onProgress(String stage) {
                                    setProgressDialogText(dialog, stage);
                                }
                                @Override public void onDone(boolean ok, String message,
                                                             String details) {
                                    dialog.dismiss();
                                    if (ok) toast(message);
                                    else showPackError("تعذّر التصدير", message, details);
                                }
                            });
                } catch (Exception e) {
                    dialog.dismiss();
                    showPackError("تعذّر التصدير", "تعذّر فتح مكان الحفظ.",
                            e.getClass().getSimpleName() + ": " + e.getMessage());
                }
                pendingPackExport = null;
            }
        } else if (requestCode == REQ_PACKS_IMPORT) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                importPacksFrom(data.getData());
            }
        } else if (requestCode == REQ_EXPORT) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null
                    && pendingExportText != null) {
                try (OutputStream out = getContentResolver()
                        .openOutputStream(data.getData())) {
                    out.write(pendingExportText.getBytes(StandardCharsets.UTF_8));
                    toast("تم التصدير");
                } catch (Exception e) {
                    toast("تعذّر التصدير");
                }
                pendingExportText = null;
            }
        }
    }

    // ---- Image OCR ----

    private void loadImageForLens(Uri uri) {
        new Thread(() -> {
            try {
                Bitmap bmp;
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    BitmapFactory.Options opts = new BitmapFactory.Options();
                    opts.inSampleSize = 1;
                    bmp = BitmapFactory.decodeStream(in, null, opts);
                }
                if (bmp == null) throw new IllegalStateException("decode null");
                // Downscale very large photos to keep OCR fast and memory safe.
                int maxDim = 3000;
                if (bmp.getWidth() > maxDim || bmp.getHeight() > maxDim) {
                    float scale = (float) maxDim
                            / Math.max(bmp.getWidth(), bmp.getHeight());
                    Bitmap scaled = Bitmap.createScaledBitmap(bmp,
                            Math.round(bmp.getWidth() * scale),
                            Math.round(bmp.getHeight() * scale), true);
                    bmp.recycle();
                    bmp = scaled;
                }
                Bitmap finalBmp = bmp;
                runOnUiThread(() -> showImageLensPage(finalBmp));
            } catch (Exception e) {
                runOnUiThread(() -> toast("تعذّر فتح هذه الصورة"));
            }
        }).start();
    }

    private void showImageLensPage(Bitmap bitmap) {
        LensPanel panel = new LensPanel(this, bitmap, Store.SRC_IMAGE,
                new LensPanel.Listener() {
                    @Override public void onClose() { showTab("home"); }
                    @Override public void onOpenEdit(String text) {
                        showTextDetail(null, text, Store.SRC_IMAGE, true);
                    }
                    @Override public void onOpenLanguages() {
                        showTab("languages");
                    }
                });
        pageHost.removeAllViews();
        pageHost.addView(panel, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
    }

    // ---- Helpers ----

    private EditText editField(String hint, int minLines) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(p.sub);
        e.setTextSize(16);
        e.setTextColor(p.text);
        e.setBackground(Ui.rounded(p.chip, 14, this));
        e.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        e.setMinLines(minLines);
        e.setGravity(Gravity.TOP | Gravity.START);
        return e;
    }

    private void addWeighted(LinearLayout row, View v) {
        LinearLayout.LayoutParams lp = Ui.weight(1f);
        lp.setMargins(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
        row.addView(v, lp);
    }

    private void shareText(String text) {
        Intent send = new Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, text);
        startActivity(Intent.createChooser(send, "مشاركة النص"));
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
