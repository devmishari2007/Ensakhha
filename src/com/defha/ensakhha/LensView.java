package com.defha.ensakhha;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * Frozen bitmap (fit-center) with two modes:
 *  - LENS: tappable highlight boxes over every recognized line,
 *    like Google Lens. Tap toggles a line's selection.
 *  - SELECT: drag a rectangle of any size (down to a single word),
 *    then resize it with large corner handles, move it by its
 *    inside, with a magnifier above the finger while drawing.
 */
public class LensView extends View {
    public enum Mode { LENS, SELECT }

    public interface Listener {
        void onSelectionChanged();
        void onRectChanged(boolean hasRect);
    }

    private Bitmap bitmap;
    private Mode mode = Mode.LENS;
    private Listener listener;

    private final List<LensLogic.Line> lines = new ArrayList<>();
    private boolean[] selected = new boolean[0];

    // Selection rectangle in view coordinates.
    private float selL, selT, selR, selB;
    private boolean hasRect = false;
    private boolean drawing = false;
    private float drawStartX, drawStartY;
    private int dragHandle = -1; // 0=TL 1=TR 2=BL 3=BR 4=move
    private float dragOffX, dragOffY;
    private float fingerX, fingerY;
    private boolean fingerDown = false;

    private final Paint bmpPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint boxFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint boxStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint selFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint selStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dimPaint = new Paint();
    private final Paint rectStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handleRing = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelBg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint magRing = new Paint(Paint.ANTI_ALIAS_FLAG);

    public LensView(Context ctx) {
        super(ctx);
        int accent = Ui.palette(ctx).accent;
        boxFill.setColor(Color.argb(46, Color.red(accent),
                Color.green(accent), Color.blue(accent)));
        boxStroke.setColor(Color.argb(200, Color.red(accent),
                Color.green(accent), Color.blue(accent)));
        boxStroke.setStyle(Paint.Style.STROKE);
        boxStroke.setStrokeWidth(Ui.dp(ctx, 1.6f));
        selFill.setColor(Color.argb(120, Color.red(accent),
                Color.green(accent), Color.blue(accent)));
        selStroke.setColor(accent);
        selStroke.setStyle(Paint.Style.STROKE);
        selStroke.setStrokeWidth(Ui.dp(ctx, 2.6f));
        dimPaint.setColor(Color.argb(130, 0, 0, 0));
        rectStroke.setColor(accent);
        rectStroke.setStyle(Paint.Style.STROKE);
        rectStroke.setStrokeWidth(Ui.dp(ctx, 2.4f));
        handlePaint.setColor(Color.WHITE);
        handleRing.setColor(accent);
        handleRing.setStyle(Paint.Style.STROKE);
        handleRing.setStrokeWidth(Ui.dp(ctx, 2.4f));
        labelPaint.setColor(Color.WHITE);
        labelPaint.setTextSize(Ui.dp(ctx, 13));
        labelPaint.setTextAlign(Paint.Align.CENTER);
        labelBg.setColor(Color.argb(190, 0, 0, 0));
        magRing.setColor(Color.WHITE);
        magRing.setStyle(Paint.Style.STROKE);
        magRing.setStrokeWidth(Ui.dp(ctx, 2.5f));
    }

    public void setListener(Listener l) { listener = l; }

    public void setBitmap(Bitmap bmp) {
        bitmap = bmp;
        lines.clear();
        selected = new boolean[0];
        hasRect = false;
        mode = Mode.LENS;
        invalidate();
    }

    public Bitmap getBitmap() { return bitmap; }
    public Mode getMode() { return mode; }

    public void setMode(Mode m) {
        mode = m;
        if (m == Mode.SELECT) {
            hasRect = false;
            drawing = false;
            if (listener != null) listener.onRectChanged(false);
        }
        invalidate();
    }

    public void setLines(List<LensLogic.Line> newLines) {
        lines.clear();
        if (newLines != null) lines.addAll(newLines);
        selected = new boolean[lines.size()];
        invalidate();
    }

    public List<LensLogic.Line> getLines() { return lines; }
    public boolean[] getSelected() { return selected; }

    public int selectedCount() {
        int n = 0;
        for (boolean s : selected) if (s) n++;
        return n;
    }

    public void selectAll(boolean on) {
        for (int i = 0; i < selected.length; i++) selected[i] = on;
        invalidate();
        if (listener != null) listener.onSelectionChanged();
    }

    public void selectIndexes(boolean[] sel) {
        selected = new boolean[lines.size()];
        if (sel != null) {
            System.arraycopy(sel, 0, selected, 0,
                    Math.min(sel.length, selected.length));
        }
        invalidate();
        if (listener != null) listener.onSelectionChanged();
    }

    // ---- Coordinate mapping (fit-center) ----

    private RectF destRect() {
        float scale = Math.min((float) getWidth() / bitmap.getWidth(),
                (float) getHeight() / bitmap.getHeight());
        float w = bitmap.getWidth() * scale;
        float h = bitmap.getHeight() * scale;
        float x = (getWidth() - w) / 2f;
        float y = (getHeight() - h) / 2f;
        return new RectF(x, y, x + w, y + h);
    }

    private float viewScale() {
        return Math.min((float) getWidth() / bitmap.getWidth(),
                (float) getHeight() / bitmap.getHeight());
    }

    private RectF lineToView(LensLogic.Line l) {
        RectF d = destRect();
        float s = viewScale();
        float pad = Ui.dp(getContext(), 3);
        return new RectF(d.left + l.left * s - pad, d.top + l.top * s - pad,
                d.left + l.right * s + pad, d.top + l.bottom * s + pad);
    }

    /** Selected rectangle in bitmap pixels {l,t,r,b}, or null. */
    public int[] rectInBitmap() {
        if (!hasRect || bitmap == null) return null;
        return TextTools.mapSelectionToBitmap(selL, selT, selR, selB,
                getWidth(), getHeight(), bitmap.getWidth(), bitmap.getHeight());
    }

    public boolean hasRect() { return hasRect && rectInBitmap() != null; }

    public Bitmap croppedBitmap() {
        int[] r = rectInBitmap();
        if (r == null) return null;
        return Bitmap.createBitmap(bitmap, r[0], r[1], r[2] - r[0], r[3] - r[1]);
    }

    public void clearRect() {
        hasRect = false;
        drawing = false;
        invalidate();
        if (listener != null) listener.onRectChanged(false);
    }

    // ---- Drawing ----

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawColor(Color.BLACK);
        if (bitmap == null) return;
        RectF dest = destRect();
        canvas.drawBitmap(bitmap, null, dest, bmpPaint);
        if (mode == Mode.LENS) {
            drawBoxes(canvas);
        } else {
            drawSelect(canvas);
        }
    }

    private void drawBoxes(Canvas canvas) {
        float radius = Ui.dp(getContext(), 6);
        for (int i = 0; i < lines.size(); i++) {
            RectF r = lineToView(lines.get(i));
            boolean on = i < selected.length && selected[i];
            canvas.drawRoundRect(r, radius, radius, on ? selFill : boxFill);
            canvas.drawRoundRect(r, radius, radius, on ? selStroke : boxStroke);
        }
    }

    private void drawSelect(Canvas canvas) {
        if (!hasRect && !drawing) return;
        float l = Math.min(selL, selR), r = Math.max(selL, selR);
        float t = Math.min(selT, selB), b = Math.max(selT, selB);
        canvas.drawRect(0, 0, getWidth(), t, dimPaint);
        canvas.drawRect(0, b, getWidth(), getHeight(), dimPaint);
        canvas.drawRect(0, t, l, b, dimPaint);
        canvas.drawRect(r, t, getWidth(), b, dimPaint);
        canvas.drawRect(l, t, r, b, rectStroke);
        // Corner handles (large touch targets, drawn compact).
        float hr = Ui.dp(getContext(), 10);
        float[][] corners = {{l, t}, {r, t}, {l, b}, {r, b}};
        for (float[] c : corners) {
            canvas.drawCircle(c[0], c[1], hr, handlePaint);
            canvas.drawCircle(c[0], c[1], hr, handleRing);
        }
        // Live size label in bitmap pixels.
        int[] br = rectInBitmap();
        if (br != null) {
            String label = (br[2] - br[0]) + "×" + (br[3] - br[1]);
            float tw = labelPaint.measureText(label) + Ui.dp(getContext(), 16);
            float th = Ui.dp(getContext(), 24);
            float lx = (l + r) / 2f;
            float ly = t - Ui.dp(getContext(), 10);
            if (ly - th < 0) ly = b + th + Ui.dp(getContext(), 10);
            canvas.drawRoundRect(lx - tw / 2f, ly - th, lx + tw / 2f, ly,
                    Ui.dp(getContext(), 8), Ui.dp(getContext(), 8), labelBg);
            canvas.drawText(label, lx, ly - Ui.dp(getContext(), 7), labelPaint);
        }
        if (fingerDown) drawMagnifier(canvas);
    }

    /** Zoomed circle above the finger for precise small selections. */
    private void drawMagnifier(Canvas canvas) {
        RectF dest = destRect();
        float s = viewScale();
        float bmpX = (fingerX - dest.left) / s;
        float bmpY = (fingerY - dest.top) / s;
        if (bmpX < 0 || bmpY < 0 || bmpX > bitmap.getWidth()
                || bmpY > bitmap.getHeight()) return;
        float radius = Ui.dp(getContext(), 56);
        float cx = Math.max(radius, Math.min(getWidth() - radius, fingerX));
        float cy = fingerY - radius - Ui.dp(getContext(), 44);
        if (cy < radius) cy = fingerY + radius + Ui.dp(getContext(), 44);
        float zoom = 2.6f;
        int srcHalf = Math.round(radius / (s * zoom));
        Rect src = new Rect(
                Math.max(0, Math.round(bmpX) - srcHalf),
                Math.max(0, Math.round(bmpY) - srcHalf),
                Math.min(bitmap.getWidth(), Math.round(bmpX) + srcHalf),
                Math.min(bitmap.getHeight(), Math.round(bmpY) + srcHalf));
        RectF dst = new RectF(cx - radius, cy - radius, cx + radius, cy + radius);
        canvas.save();
        android.graphics.Path clip = new android.graphics.Path();
        clip.addCircle(cx, cy, radius, android.graphics.Path.Direction.CW);
        canvas.clipPath(clip);
        canvas.drawColor(Color.WHITE);
        canvas.drawBitmap(bitmap, src, dst, bmpPaint);
        // Crosshair at the exact finger point.
        Paint cross = new Paint(Paint.ANTI_ALIAS_FLAG);
        cross.setColor(Ui.palette(getContext()).accent);
        cross.setStrokeWidth(Ui.dp(getContext(), 1.6f));
        canvas.drawLine(cx - Ui.dp(getContext(), 12), cy,
                cx + Ui.dp(getContext(), 12), cy, cross);
        canvas.drawLine(cx, cy - Ui.dp(getContext(), 12),
                cx, cy + Ui.dp(getContext(), 12), cross);
        canvas.restore();
        canvas.drawCircle(cx, cy, radius, magRing);
    }

    // ---- Touch ----

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (bitmap == null) return super.onTouchEvent(e);
        if (mode == Mode.LENS) return onLensTouch(e);
        return onSelectTouch(e);
    }

    private boolean onLensTouch(MotionEvent e) {
        if (e.getActionMasked() != MotionEvent.ACTION_UP) return true;
        float x = e.getX(), y = e.getY();
        float minHit = Ui.dp(getContext(), 30);
        int best = -1;
        float bestArea = Float.MAX_VALUE;
        for (int i = 0; i < lines.size(); i++) {
            RectF r = lineToView(lines.get(i));
            // Expand small boxes (a lone number) to a tappable size.
            float growX = Math.max(0, (minHit - r.width()) / 2f);
            float growY = Math.max(0, (minHit - r.height()) / 2f);
            RectF hit = new RectF(r.left - growX, r.top - growY,
                    r.right + growX, r.bottom + growY);
            if (hit.contains(x, y)) {
                float area = r.width() * r.height();
                if (area < bestArea) { bestArea = area; best = i; }
            }
        }
        if (best >= 0) {
            selected[best] = !selected[best];
            invalidate();
            if (listener != null) listener.onSelectionChanged();
        }
        return true;
    }

    private boolean onSelectTouch(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        float handleTouch = Ui.dp(getContext(), 30);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                fingerDown = true;
                fingerX = x; fingerY = y;
                dragHandle = -1;
                if (hasRect) {
                    float l = Math.min(selL, selR), r = Math.max(selL, selR);
                    float t = Math.min(selT, selB), b = Math.max(selT, selB);
                    float[][] corners = {{l, t}, {r, t}, {l, b}, {r, b}};
                    for (int i = 0; i < 4; i++) {
                        if (Math.abs(x - corners[i][0]) <= handleTouch
                                && Math.abs(y - corners[i][1]) <= handleTouch) {
                            dragHandle = i;
                            break;
                        }
                    }
                    if (dragHandle < 0 && x > l && x < r && y > t && y < b) {
                        dragHandle = 4;
                        dragOffX = x - l;
                        dragOffY = y - t;
                    }
                }
                if (dragHandle < 0) {
                    // Start a fresh rectangle exactly at the touch point;
                    // no minimum size is forced while drawing.
                    drawing = true;
                    hasRect = false;
                    drawStartX = selL = selR = x;
                    drawStartY = selT = selB = y;
                }
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                fingerX = x; fingerY = y;
                if (drawing) {
                    selL = drawStartX; selT = drawStartY;
                    selR = x; selB = y;
                } else if (dragHandle >= 0 && dragHandle <= 3) {
                    float l = Math.min(selL, selR), r = Math.max(selL, selR);
                    float t = Math.min(selT, selB), b = Math.max(selT, selB);
                    if (dragHandle == 0) { l = x; t = y; }
                    if (dragHandle == 1) { r = x; t = y; }
                    if (dragHandle == 2) { l = x; b = y; }
                    if (dragHandle == 3) { r = x; b = y; }
                    // Allow shrinking to a single word: tiny minimum.
                    float minW = Ui.dp(getContext(), 12);
                    float minH = Ui.dp(getContext(), 8);
                    if (r - l < minW) {
                        if (dragHandle == 0 || dragHandle == 2) l = r - minW;
                        else r = l + minW;
                    }
                    if (b - t < minH) {
                        if (dragHandle == 0 || dragHandle == 1) t = b - minH;
                        else b = t + minH;
                    }
                    selL = l; selT = t; selR = r; selB = b;
                } else if (dragHandle == 4) {
                    float w = Math.abs(selR - selL);
                    float h = Math.abs(selB - selT);
                    selL = x - dragOffX;
                    selT = y - dragOffY;
                    selR = selL + w;
                    selB = selT + h;
                }
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                fingerDown = false;
                if (drawing) {
                    drawing = false;
                    // A deliberate small drag counts: ~8dp is enough.
                    hasRect = Math.abs(selR - selL) > Ui.dp(getContext(), 8)
                            && Math.abs(selB - selT) > Ui.dp(getContext(), 6);
                    if (listener != null) listener.onRectChanged(hasRect());
                } else if (dragHandle >= 0) {
                    if (listener != null) listener.onRectChanged(hasRect());
                }
                dragHandle = -1;
                invalidate();
                return true;
            }
            default:
                return super.onTouchEvent(e);
        }
    }
}
