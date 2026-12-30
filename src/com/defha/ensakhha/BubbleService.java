package com.defha.ensakhha;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.nio.ByteBuffer;

/**
 * Floating button + one-shot screen capture via MediaProjection.
 * The projection is granted by the system consent dialog per session;
 * we only keep the latest frame so a tap can freeze it for region
 * selection. Protected screens come back black and are reported,
 * never bypassed.
 */
public class BubbleService extends Service {
    public static final String ACTION_START = "com.defha.ensakhha.START_BUBBLE";
    public static final String ACTION_STOP = "com.defha.ensakhha.STOP_BUBBLE";
    public static final String ACTION_REFRESH = "com.defha.ensakhha.REFRESH_BUBBLE";
    public static volatile boolean running = false;

    private WindowManager wm;
    private View bubble;
    private WindowManager.LayoutParams bubbleLp;
    private MediaProjection projection;
    private VirtualDisplay virtualDisplay;
    private ImageReader imageReader;
    private HandlerThread readerThread;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Bitmap latestFrame;
    private final Object frameLock = new Object();
    private View currentOverlay;
    private boolean capturing = false;

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_REFRESH.equals(action)) {
            applyBubbleAppearance();
            return START_STICKY;
        }
        if (ACTION_START.equals(action) && projection == null) {
            int resultCode = intent.getIntExtra("resultCode", 0);
            Intent data = intent.getParcelableExtra("data");
            startForegroundWithType();
            try {
                MediaProjectionManager mpm = (MediaProjectionManager)
                        getSystemService(MEDIA_PROJECTION_SERVICE);
                projection = mpm.getMediaProjection(resultCode, data);
                if (projection == null) throw new IllegalStateException("projection null");
                // Callback must be registered before createVirtualDisplay (Android 14+).
                projection.registerCallback(new MediaProjection.Callback() {
                    @Override public void onStop() {
                        main.post(() -> stopSelf());
                    }
                }, main);
                setupCapture();
                showBubble();
                running = true;
            } catch (Throwable e) {
                Toast.makeText(this, "تعذّر بدء التقاط الشاشة.", Toast.LENGTH_LONG).show();
                stopSelf();
            }
        }
        return START_STICKY;
    }

    private void startForegroundWithType() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(
                    "bubble", "الزر العائم", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        Intent stopIntent = new Intent(this, BubbleService.class).setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 1, stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent openIntent = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent openPi = PendingIntent.getActivity(this, 2, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, "bubble")
                : new Notification.Builder(this);
        Notification n = b.setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("انسخها")
                .setContentText("الزر العائم يعمل")
                .setContentIntent(openPi)
                .addAction(0, "إيقاف", stopPi)
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        } else {
            startForeground(7, n);
        }
    }

    private void setupCapture() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int w = dm.widthPixels, h = dm.heightPixels;
        readerThread = new HandlerThread("ensakhha-frames");
        readerThread.start();
        Handler readerHandler = new Handler(readerThread.getLooper());
        imageReader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2);
        imageReader.setOnImageAvailableListener(reader -> {
            Image image = null;
            try {
                image = reader.acquireLatestImage();
                if (image == null) return;
                Bitmap bmp = imageToBitmap(image);
                if (bmp != null) {
                    synchronized (frameLock) {
                        if (latestFrame != null) latestFrame.recycle();
                        latestFrame = bmp;
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                if (image != null) image.close();
            }
        }, readerHandler);
        virtualDisplay = projection.createVirtualDisplay(
                "ensakhha", w, h, dm.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                imageReader.getSurface(), null, readerHandler);
    }

    private Bitmap imageToBitmap(Image image) {
        Image.Plane plane = image.getPlanes()[0];
        ByteBuffer buffer = plane.getBuffer();
        int pixelStride = plane.getPixelStride();
        int rowStride = plane.getRowStride();
        int rowPadding = rowStride - pixelStride * image.getWidth();
        int bmpWidth = image.getWidth() + rowPadding / pixelStride;
        Bitmap bmp = Bitmap.createBitmap(bmpWidth, image.getHeight(),
                Bitmap.Config.ARGB_8888);
        bmp.copyPixelsFromBuffer(buffer);
        if (bmpWidth != image.getWidth()) {
            Bitmap cropped = Bitmap.createBitmap(bmp, 0, 0,
                    image.getWidth(), image.getHeight());
            bmp.recycle();
            return cropped;
        }
        return bmp;
    }

    // ---- Floating button ----

    private void showBubble() {
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        Prefs prefs = new Prefs(this);
        int size = Ui.dp(this, prefs.bubbleSizeDp());
        FrameLayout frame = new FrameLayout(this);
        frame.setBackground(Ui.rounded(Ui.palette(this).accent, 999, this));
        frame.setElevation(Ui.dp(this, 6));
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_copy_white);
        int pad = Ui.dp(this, 14);
        icon.setPadding(pad, pad, pad, pad);
        frame.addView(icon, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        frame.setAlpha(prefs.bubbleAlpha() / 100f);
        bubble = frame;

        bubbleLp = new WindowManager.LayoutParams(
                size, size, OverlayCard.overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        bubbleLp.gravity = Gravity.TOP | Gravity.LEFT;
        DisplayMetrics dm = getResources().getDisplayMetrics();
        bubbleLp.x = prefs.bubbleX() >= 0 ? prefs.bubbleX() : dm.widthPixels - size - Ui.dp(this, 8);
        bubbleLp.y = prefs.bubbleY() >= 0 ? prefs.bubbleY() : dm.heightPixels / 3;

        frame.setOnTouchListener(new BubbleTouch());
        wm.addView(bubble, bubbleLp);
    }

    private void applyBubbleAppearance() {
        if (bubble == null || wm == null) return;
        Prefs prefs = new Prefs(this);
        int size = Ui.dp(this, prefs.bubbleSizeDp());
        bubbleLp.width = size;
        bubbleLp.height = size;
        bubble.setAlpha(prefs.bubbleAlpha() / 100f);
        try { wm.updateViewLayout(bubble, bubbleLp); } catch (Exception ignored) {}
    }

    private class BubbleTouch implements View.OnTouchListener {
        private float downX, downY;
        private int startLpX, startLpY;
        private long downTime;
        private boolean moved;
        private final Runnable longPress = () -> {
            if (!moved) showBubbleMenu();
        };

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX(); downY = e.getRawY();
                    startLpX = bubbleLp.x; startLpY = bubbleLp.y;
                    downTime = System.currentTimeMillis();
                    moved = false;
                    main.postDelayed(longPress, 550);
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dx = e.getRawX() - downX;
                    float dy = e.getRawY() - downY;
                    if (Math.abs(dx) > Ui.dp(BubbleService.this, 8)
                            || Math.abs(dy) > Ui.dp(BubbleService.this, 8)) {
                        moved = true;
                        main.removeCallbacks(longPress);
                    }
                    if (moved) {
                        bubbleLp.x = startLpX + Math.round(dx);
                        bubbleLp.y = startLpY + Math.round(dy);
                        clampBubble();
                        try { wm.updateViewLayout(bubble, bubbleLp); }
                        catch (Exception ignored) {}
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    main.removeCallbacks(longPress);
                    if (moved) {
                        snapToEdge();
                    } else if (System.currentTimeMillis() - downTime < 550) {
                        onBubbleTap();
                    }
                    return true;
                default:
                    return false;
            }
        }
    }

    private void clampBubble() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        bubbleLp.x = Math.max(0, Math.min(dm.widthPixels - bubbleLp.width, bubbleLp.x));
        bubbleLp.y = Math.max(0, Math.min(dm.heightPixels - bubbleLp.height, bubbleLp.y));
    }

    private void snapToEdge() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int margin = Ui.dp(this, 6);
        int targetX = bubbleLp.x + bubbleLp.width / 2 < dm.widthPixels / 2
                ? margin : dm.widthPixels - bubbleLp.width - margin;
        int startX = bubbleLp.x;
        long start = System.currentTimeMillis();
        Runnable step = new Runnable() {
            @Override public void run() {
                float t = Math.min(1f, (System.currentTimeMillis() - start) / 180f);
                bubbleLp.x = Math.round(startX + (targetX - startX) * t);
                try { wm.updateViewLayout(bubble, bubbleLp); } catch (Exception ignored) {}
                if (t < 1f) main.postDelayed(this, 16);
                else new Prefs(BubbleService.this).setBubblePos(bubbleLp.x, bubbleLp.y);
            }
        };
        main.post(step);
    }

    private void showBubbleMenu() {
        Ui.Palette p = Ui.palette(this);
        LinearLayout menu = overlayCardBase(p);
        menu.addView(menuItem(p, "إخفاء مؤقت", () -> {
            dismissOverlay();
            if (bubble != null) bubble.setVisibility(View.INVISIBLE);
            main.postDelayed(() -> {
                if (bubble != null) bubble.setVisibility(View.VISIBLE);
            }, 20000);
            Toast.makeText(this, "سيظهر الزر بعد ٢٠ ثانية", Toast.LENGTH_SHORT).show();
        }));
        menu.addView(menuItem(p, "فتح التطبيق", () -> {
            dismissOverlay();
            startActivity(new Intent(this, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }));
        menu.addView(menuItem(p, "إيقاف الزر", () -> {
            dismissOverlay();
            stopSelf();
        }));
        menu.addView(menuItem(p, "إلغاء", this::dismissOverlay));
        showOverlay(menu, false);
    }

    private TextView menuItem(Ui.Palette p, String label, Runnable action) {
        TextView t = Ui.text(this, p, label, 16, p.text, false);
        t.setPadding(Ui.dp(this, 8), Ui.dp(this, 13), Ui.dp(this, 8), Ui.dp(this, 13));
        t.setOnClickListener(v -> action.run());
        return t;
    }

    // ---- Capture flow ----

    private void onBubbleTap() {
        if (capturing || currentOverlay != null) return;
        capturing = true;
        if (bubble != null) bubble.setVisibility(View.INVISIBLE);
        // Wait a moment so the hidden bubble is not in the frame and a
        // fresh frame arrives after the screen change.
        main.postDelayed(() -> {
            Bitmap frame;
            synchronized (frameLock) {
                frame = latestFrame == null ? null
                        : latestFrame.copy(Bitmap.Config.ARGB_8888, false);
            }
            capturing = false;
            // Clipboard check happens on tap, after the shot is taken.
            ClipboardWatch.checkNow(this);
            if (frame == null || isBlackFrame(frame)) {
                if (bubble != null) bubble.setVisibility(View.VISIBLE);
                String details = frame == null
                        ? "no frame received from MediaProjection"
                        : "frame " + frame.getWidth() + "x" + frame.getHeight()
                                + " is black (protected screen?)";
                showErrorOverlay(
                        "ظهرت الشاشة سوداء. قد تكون شاشة محمية (مثل البنوك أو الفيديو المحمي)، وأندرويد يمنع تصويرها.",
                        details);
                if (frame != null) frame.recycle();
                return;
            }
            showLensOverlay(frame, Store.SRC_SCREEN);
        }, 350);
    }

    private boolean isBlackFrame(Bitmap bmp) {
        int cols = 12, rows = 20;
        int[] samples = new int[cols * rows];
        int i = 0;
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                int x = Math.min(bmp.getWidth() - 1, (c * bmp.getWidth()) / cols);
                int y = Math.min(bmp.getHeight() - 1, (r * bmp.getHeight()) / rows);
                samples[i++] = bmp.getPixel(x, y);
            }
        }
        return TextTools.isMostlyBlack(samples);
    }

    private void showLensOverlay(Bitmap frame, String source) {
        LensPanel panel = new LensPanel(this, frame, source,
                new LensPanel.Listener() {
                    @Override public void onClose() {
                        dismissOverlay();
                        if (bubble != null) bubble.setVisibility(View.VISIBLE);
                    }

                    @Override public void onOpenLanguages() {
                        dismissOverlay();
                        if (bubble != null) bubble.setVisibility(View.VISIBLE);
                        Intent i = new Intent(BubbleService.this, MainActivity.class)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                .putExtra("open_tab", "languages");
                        startActivity(i);
                    }

                    @Override public void onOpenEdit(String text) {
                        dismissOverlay();
                        if (bubble != null) bubble.setVisibility(View.VISIBLE);
                        Intent i = new Intent(BubbleService.this, MainActivity.class)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                .putExtra("open_text", text)
                                .putExtra("open_source", source);
                        startActivity(i);
                    }
                });
        showOverlay(panel, true);
    }

    // ---- Result / error overlays ----

    private LinearLayout overlayCardBase(Ui.Palette p) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.rounded(p.card, 20, this));
        card.setPadding(Ui.dp(this, 18), Ui.dp(this, 16), Ui.dp(this, 18), Ui.dp(this, 16));
        card.setElevation(Ui.dp(this, 10));
        return card;
    }

    private void showErrorOverlay(String message, String details) {
        Ui.Palette p = Ui.palette(this);
        LinearLayout card = overlayCardBase(p);
        card.addView(Ui.text(this, p, "تعذّر الاستخراج", 17, p.text, true));
        card.addView(Ui.spacer(this, 6));
        card.addView(Ui.text(this, p, message, 15, p.sub, false));
        LinearLayout row = Ui.row(this);
        Button copyDetails = Ui.softButton(this, p, "نسخ تفاصيل الخطأ");
        copyDetails.setOnClickListener(v -> {
            ClipboardWatch.copyToClipboard(this, details);
            Toast.makeText(this, "نُسخت التفاصيل", Toast.LENGTH_SHORT).show();
        });
        Button close = Ui.primaryButton(this, p, "حسنًا");
        close.setOnClickListener(v -> {
            dismissOverlay();
            if (bubble != null) bubble.setVisibility(View.VISIBLE);
        });
        addWeighted(row, copyDetails, 1.3f);
        addWeighted(row, close, 1f);
        card.addView(Ui.spacer(this, 12));
        card.addView(row, Ui.matchWrap());
        showOverlay(card, false);
    }

    private void addWeighted(LinearLayout row, View v, float w) {
        LinearLayout.LayoutParams lp = Ui.weight(w);
        lp.setMargins(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
        row.addView(v, lp);
    }

    private void shareText(String text) {
        Intent send = new Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, text);
        Intent chooser = Intent.createChooser(send, "مشاركة النص")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(chooser);
    }

    private void showOverlay(View view, boolean fullScreen) {
        dismissOverlay();
        if (wm == null) wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        int width = fullScreen ? WindowManager.LayoutParams.MATCH_PARENT
                : getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 32);
        int height = fullScreen ? WindowManager.LayoutParams.MATCH_PARENT
                : WindowManager.LayoutParams.WRAP_CONTENT;
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                width, height, OverlayCard.overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        lp.gravity = fullScreen ? Gravity.CENTER
                : Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        if (!fullScreen) lp.y = Ui.dp(this, 24);
        lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
        currentOverlay = view;
        try {
            wm.addView(view, lp);
        } catch (Exception e) {
            currentOverlay = null;
            Toast.makeText(this, "تعذّر عرض النافذة. تحقق من إذن الظهور فوق التطبيقات.",
                    Toast.LENGTH_LONG).show();
            if (bubble != null) bubble.setVisibility(View.VISIBLE);
        }
    }

    private void dismissOverlay() {
        if (currentOverlay != null && wm != null) {
            try { wm.removeView(currentOverlay); } catch (Exception ignored) {}
            currentOverlay = null;
        }
    }

    @Override
    public void onDestroy() {
        running = false;
        dismissOverlay();
        if (bubble != null && wm != null) {
            try { wm.removeView(bubble); } catch (Exception ignored) {}
            bubble = null;
        }
        if (virtualDisplay != null) { virtualDisplay.release(); virtualDisplay = null; }
        if (imageReader != null) { imageReader.close(); imageReader = null; }
        if (projection != null) {
            try { projection.stop(); } catch (Exception ignored) {}
            projection = null;
        }
        if (readerThread != null) { readerThread.quitSafely(); readerThread = null; }
        synchronized (frameLock) {
            if (latestFrame != null) { latestFrame.recycle(); latestFrame = null; }
        }
        super.onDestroy();
    }
}
