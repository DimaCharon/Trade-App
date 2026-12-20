package com.tradequest.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Animated candlestick chart with volume, EMA lines, level markers,
 * pinch-zoom, pan, touch crosshair, skeleton loading state and
 * a progressive "reveal" mode used to replay trades candle by candle.
 */
final class CandleChartView extends View {

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final List<MarketData.Candle> values = new ArrayList<>();
    private double entry = Double.NaN, tp = Double.NaN, sl = Double.NaN;
    private String tpTag = "TP", slTag = "SL";
    private String emptyLabel = "";
    private float zoom = 1f, panBars = 0f, lastX = 0f, lastSpan = 0f;
    private int crosshairIndex = -1;
    private float crosshairX = -1f;

    // reveal mode: -1 = show all
    private int revealCount = -1;
    private boolean loading = false;
    private float shimmer = 0f;
    private ValueAnimator shimmerAnim;
    private long t0 = 0;

    private final DecimalFormat axisFmt = new DecimalFormat("#,##0.####");

    CandleChartView(Context context) {
        super(context);
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        setClickable(true);
        t0 = System.currentTimeMillis();
        shimmerAnim = ValueAnimator.ofFloat(0f, 1f);
        shimmerAnim.setDuration(1100);
        shimmerAnim.setRepeatCount(ValueAnimator.INFINITE);
        shimmerAnim.setRepeatMode(ValueAnimator.REVERSE);
        shimmerAnim.addUpdateListener(a -> {
            shimmer = (Float) a.getAnimatedValue();
            if (loading) invalidate();
        });
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (loading && shimmerAnim != null && !shimmerAnim.isStarted()) shimmerAnim.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (shimmerAnim != null) shimmerAnim.cancel();
    }

    // ---- public API -------------------------------------------------------

    void setCandles(List<MarketData.Candle> data) {
        values.clear();
        if (data != null) values.addAll(data);
        zoom = 1f;
        panBars = 0f;
        revealCount = -1;
        crosshairIndex = -1;
        loading = false;
        setAlpha(0.35f);
        animate().alpha(1f).setDuration(200).start();
        invalidate();
    }

    void setMarkers(double e, double t, double s) {
        entry = e; tp = t; sl = s; tpTag = "TP"; slTag = "SL";
        invalidate();
    }

    void setBinaryMarkers(double e, double expiry) {
        entry = e; tp = expiry; sl = Double.NaN; tpTag = "EXP";
        invalidate();
    }

    void setEmptyLabel(String s) { emptyLabel = s; invalidate(); }

    void setLoading(boolean isLoading) {
        loading = isLoading;
        if (loading && !shimmerAnim.isStarted()) shimmerAnim.start();
        invalidate();
    }

    /** Show only the first N candles (trade replay). */
    void revealUpTo(int count) {
        revealCount = Math.max(1, Math.min(count, values.size()));
        crosshairIndex = -1;
        invalidate();
    }

    void revealAll() { revealCount = -1; invalidate(); }

    int dataEndIndex() {
        return Math.max(0, values.size() - 1);
    }

    void zoomBy(float factor) {
        zoom = Math.max(1f, Math.min(8f, zoom * factor));
        clampPan();
        invalidate();
    }

    void resetView() { zoom = 1f; panBars = 0f; invalidate(); }

    MarketData.Candle lastVisible() {
        int end = visibleEnd();
        if (end >= 0 && end < values.size()) return values.get(end);
        return null;
    }

    // ---- data window ------------------------------------------------------

    private int limit() { return revealCount >= 0 ? Math.min(revealCount, values.size()) : values.size(); }

    private int visibleCount() { return Math.max(18, Math.min(limit(), (int) (limit() / zoom))); }

    private int visibleEnd() {
        int max = limit() - 1;
        return Math.max(0, Math.min(max, max - Math.round(panBars)));
    }

    private void clampPan() {
        panBars = Math.max(0, Math.min(Math.max(0, limit() - visibleCount()), panBars));
    }

    // ---- touch: pinch zoom + pan + crosshair -------------------------------

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (loading) return true;
        if (values.size() < 2) return true;
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            lastX = event.getX();
            lastSpan = event.getPointerCount() > 1 ? span(event) : 0;
            updateCrosshair(event.getX());
            getParent().requestDisallowInterceptTouchEvent(true);
            return true;
        }
        if (action == MotionEvent.ACTION_POINTER_DOWN) { lastSpan = span(event); return true; }
        if (action == MotionEvent.ACTION_MOVE) {
            if (event.getPointerCount() >= 2) {
                float now = span(event);
                if (lastSpan > 0 && now > 0) {
                    zoom = Math.max(1f, Math.min(8f, zoom * now / lastSpan));
                    clampPan();
                    invalidate();
                }
                lastSpan = now;
            } else {
                float x = event.getX();
                float dx = x - lastX;
                float plotWidth = Math.max(1, getWidth() - Ui.dp(getContext(), 92));
                panBars += (-dx / plotWidth) * visibleCount();
                clampPan();
                lastX = x;
                updateCrosshair(x);
                invalidate();
            }
            return true;
        }
        if (action == MotionEvent.ACTION_POINTER_UP) {
            lastSpan = 0;
            lastX = event.getX();
            return true;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            crosshairIndex = -1;
            crosshairX = -1f;
            getParent().requestDisallowInterceptTouchEvent(false);
            performClick();
            invalidate();
            return true;
        }
        return true;
    }

    private void updateCrosshair(float x) {
        crosshairX = x;
        crosshairIndex = indexAtX(x);
    }

    private int indexAtX(float x) {
        int end = visibleEnd(), count = visibleCount();
        int start = Math.max(0, end - count + 1);
        float left = Ui.dp(getContext(), 10);
        float right = getWidth() - Ui.dp(getContext(), 90);
        int n = end - start + 1;
        if (n <= 0 || right <= left) return -1;
        float step = (right - left) / n;
        int idx = start + (int) ((x - left) / step);
        return Math.max(start, Math.min(end, idx));
    }

    private float span(MotionEvent e) {
        if (e.getPointerCount() < 2) return 0;
        float dx = e.getX(0) - e.getX(1), dy = e.getY(0) - e.getY(1);
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }

    // ---- drawing -----------------------------------------------------------

    private int upColor() { return Ui.GREEN; }
    private int downColor() { return Ui.RED; }

    private void line(Canvas c, float x1, float y1, float x2, float y2, int color, float w) {
        p.setColor(color); p.setStrokeWidth(w); p.setStyle(Paint.Style.STROKE); p.setPathEffect(null);
        c.drawLine(x1, y1, x2, y2, p);
        p.setStyle(Paint.Style.FILL);
    }

    private void label(Canvas c, String s, float x, float y, int color, float size, boolean bold) {
        p.setColor(color); p.setTextSize(size);
        p.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        p.setStyle(Paint.Style.FILL);
        c.drawText(s, x, y, p);
    }

    private double ema(int index, int period) {
        double alpha = 2.0 / (period + 1.0), v = values.get(0).close;
        for (int i = 1; i <= index; i++) v = values.get(i).close * alpha + v * (1 - alpha);
        return v;
    }

    private double rsi(int end, int period) {
        if (end < period) return Double.NaN;
        double gain = 0, loss = 0;
        for (int i = end - period + 1; i <= end; i++) {
            double d = values.get(i).close - values.get(i - 1).close;
            if (d > 0) gain += d; else loss -= d;
        }
        if (loss == 0) return 100;
        double rs = (gain / period) / (loss / period);
        return 100 - (100 / (1 + rs));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth(), h = getHeight();
        canvas.drawColor(Ui.PANEL);
        if (loading) { drawSkeleton(canvas, w, h); return; }
        if (values.isEmpty()) {
            label(canvas, emptyLabel.length() == 0 ? "Нет данных" : emptyLabel,
                    Ui.dp(getContext(), 14), h / 2 + Ui.dp(getContext(), 4), Ui.MUTED, Ui.dp(getContext(), 12), false);
            return;
        }
        int end = visibleEnd(), count = visibleCount(), start = Math.max(0, end - count + 1), n = end - start + 1;
        float left = Ui.dp(getContext(), 10), axisLeft = w - Ui.dp(getContext(), 82), right = axisLeft - Ui.dp(getContext(), 8);
        float top = Ui.dp(getContext(), 42), priceBottom = h - Ui.dp(getContext(), 34), bottom = h - Ui.dp(getContext(), 4);
        if (right <= left || priceBottom <= top || n <= 0) return;

        double min = Double.MAX_VALUE, max = -Double.MAX_VALUE, maxVol = 0;
        for (int i = start; i <= end; i++) {
            MarketData.Candle c = values.get(i);
            min = Math.min(min, c.low); max = Math.max(max, c.high); maxVol = Math.max(maxVol, c.volume);
        }
        if (Double.isFinite(entry)) { min = Math.min(min, entry); max = Math.max(max, entry); }
        if (Double.isFinite(tp)) { min = Math.min(min, tp); max = Math.max(max, tp); }
        if (Double.isFinite(sl)) { min = Math.min(min, sl); max = Math.max(max, sl); }
        double range = max - min;
        if (range <= 0) range = Math.max(max * .002, 0.000001);
        double extra = range * .08; min -= extra; max += extra;

        float plotH = priceBottom - top, plotW = right - left;

        p.setColor(Color.rgb(16, 21, 30));
        canvas.drawRect(axisLeft, top, w, priceBottom, p);
        for (int i = 0; i < 5; i++) {
            float y = top + plotH * i / 4f;
            line(canvas, left, y, right, y, Color.rgb(28, 37, 51), Ui.dp(getContext(), .7f));
            String scale = fmtAxis(max - (max - min) * i / 4.0);
            p.setTextSize(Ui.dp(getContext(), 8));
            float tw = p.measureText(scale);
            label(canvas, scale, w - Ui.dp(getContext(), 6) - tw, y + Ui.dp(getContext(), 3), Ui.MUTED, Ui.dp(getContext(), 8), false);
        }

        float step = plotW / n, bodyW = Math.max(Ui.dp(getContext(), 1.5f), Math.min(Ui.dp(getContext(), 9), step * .62f));
        for (int i = start; i <= end; i++) {
            MarketData.Candle c = values.get(i);
            float x = left + (i - start + .5f) * step;
            float yO = map(c.open, min, max, top, priceBottom), yC = map(c.close, min, max, top, priceBottom);
            float yH = map(c.high, min, max, top, priceBottom), yL = map(c.low, min, max, top, priceBottom);
            boolean isLast = i == end;
            boolean frontier = revealCount >= 0 && i == limit() - 1;
            int color = c.close >= c.open ? upColor() : downColor();
            int alpha = frontier ? 200 : 255;
            p.setAlpha(alpha);
            p.setColor(color);
            p.setStrokeWidth(Math.max(Ui.dp(getContext(), 1), bodyW * .22f));
            p.setStyle(Paint.Style.STROKE);
            canvas.drawLine(x, yH, x, yL, p);
            p.setStyle(Paint.Style.FILL);
            float y = Math.min(yO, yC), bh = Math.max(Ui.dp(getContext(), 2.4f), Math.abs(yC - yO));
            RectF body = new RectF(x - bodyW / 2, y, x + bodyW / 2, y + bh);
            p.setColor(color);
            canvas.drawRoundRect(body, Ui.dp(getContext(), 1.6f), Ui.dp(getContext(), 1.6f), p);
            p.setAlpha(255);
            if (maxVol > 0) {
                float vh = (float) (c.volume / maxVol) * Ui.dp(getContext(), 20);
                p.setColor(Color.argb(70, Color.red(color), Color.green(color), Color.blue(color)));
                canvas.drawRect(x - bodyW / 2, bottom - vh, x + bodyW / 2, bottom, p);
            }
            if (isLast && crosshairIndex < 0) { /* keep for future use */ }
        }

        drawAverage(canvas, 20, Color.rgb(120, 200, 160), left, step, min, max, top, priceBottom, start, end);
        drawAverage(canvas, 50, Color.rgb(150, 158, 172), left, step, min, max, top, priceBottom, start, end);

        drawLevel(canvas, left, right, min, max, top, priceBottom, entry, Color.rgb(226, 232, 240), "IN", 255);
        double support = Double.MAX_VALUE, resistance = -Double.MAX_VALUE;
        for (int i = start; i <= end; i++) {
            support = Math.min(support, values.get(i).low);
            resistance = Math.max(resistance, values.get(i).high);
        }
        drawLevel(canvas, left, right, min, max, top, priceBottom, support, Color.rgb(96, 140, 116), "S", 190);
        drawLevel(canvas, left, right, min, max, top, priceBottom, resistance, Color.rgb(160, 140, 104), "R", 190);
        drawLevel(canvas, left, right, min, max, top, priceBottom, tp, Ui.GREEN, tpTag, 255);
        drawLevel(canvas, left, right, min, max, top, priceBottom, sl, Ui.RED, slTag, 255);

        // header: crosshair candle OHLC or last candle
        MarketData.Candle head = crosshairIndex >= 0 && crosshairIndex < values.size() ? values.get(crosshairIndex) : values.get(end);
        String headLine = "O " + fmtAxis(head.open) + "   H " + fmtAxis(head.high)
                + "   L " + fmtAxis(head.low) + "   C " + fmtAxis(head.close);
        label(canvas, headLine, left, Ui.dp(getContext(), 12), Ui.TEXT, Ui.dp(getContext(), 8), true);
        double rv = rsi(end, 14);
        String stats = "EMA20 " + fmtAxis(ema(end, 20)) + "   EMA50 " + fmtAxis(ema(end, 50))
                + "   RSI14 " + (Double.isNaN(rv) ? "—" : axisFmt.format(rv));
        label(canvas, stats, left, Ui.dp(getContext(), 25), Ui.MUTED, Ui.dp(getContext(), 8), false);

        // crosshair vertical line
        if (crosshairIndex >= 0 && crosshairX >= left && crosshairX <= right) {
            p.setColor(Color.argb(120, 210, 220, 235));
            p.setStrokeWidth(Ui.dp(getContext(), .8f));
            p.setPathEffect(new DashPathEffect(new float[]{Ui.dp(getContext(), 4), Ui.dp(getContext(), 4)}, 0));
            canvas.drawLine(crosshairX, top, crosshairX, bottom, p);
            p.setPathEffect(null);
        }

        // live price tag
        MarketData.Candle last = values.get(end);
        float closeY = map(last.close, min, max, top, priceBottom);
        int closeColor = last.close >= last.open ? Ui.GREEN : Ui.RED;
        p.setColor(Color.argb(160, Color.red(closeColor), Color.green(closeColor), Color.blue(closeColor)));
        p.setStrokeWidth(Ui.dp(getContext(), 1));
        p.setPathEffect(new DashPathEffect(new float[]{Ui.dp(getContext(), 3), Ui.dp(getContext(), 3)}, 0));
        canvas.drawLine(left, closeY, right, closeY, p);
        p.setPathEffect(null);
        RectF closeTag = new RectF(axisLeft + Ui.dp(getContext(), 2), closeY - Ui.dp(getContext(), 10), w - Ui.dp(getContext(), 3), closeY + Ui.dp(getContext(), 10));
        p.setColor(closeColor);
        canvas.drawRoundRect(closeTag, Ui.dp(getContext(), 6), Ui.dp(getContext(), 6), p);
        String closeText = fmtAxis(last.close);
        p.setTextSize(Ui.dp(getContext(), 8));
        p.setTypeface(Typeface.DEFAULT_BOLD);
        float textWidth = p.measureText(closeText);
        label(canvas, closeText, closeTag.centerX() - textWidth / 2, closeY + Ui.dp(getContext(), 3), Ui.BG, Ui.dp(getContext(), 8), true);
        label(canvas, "VOL", right - Ui.dp(getContext(), 24), bottom - Ui.dp(getContext(), 1), Ui.MUTED, Ui.dp(getContext(), 7), false);
    }

    private void drawSkeleton(Canvas canvas, float w, float h) {
        int n = 26;
        float left = Ui.dp(getContext(), 12), right = w - Ui.dp(getContext(), 90);
        float top = Ui.dp(getContext(), 30), bottom = h - Ui.dp(getContext(), 30);
        float step = (right - left) / n;
        long seed = 7;
        for (int i = 0; i < n; i++) {
            seed = seed * 1103515245L + 12345L;
            double r1 = ((seed >>> 16) % 1000) / 1000.0;
            seed = seed * 1103515245L + 12345L;
            double r2 = ((seed >>> 16) % 1000) / 1000.0;
            float bh = (float) ((0.18 + 0.6 * r1) * (bottom - top));
            float x = left + (i + .5f) * step;
            float y = top + (float) ((bottom - top) * (0.1 + 0.7 * r2));
            float bodyW = Math.max(Ui.dp(getContext(), 2), step * .5f);
            p.setColor(Color.argb(34, 140, 160, 190));
            canvas.drawRect(x - bodyW / 2, y, x + bodyW / 2, y + bh, p);
            p.setColor(Color.argb(22, 140, 160, 190));
            canvas.drawRect(x - Ui.dp(getContext(), .6f), y - bh * .25f, x + Ui.dp(getContext(), .6f), y + bh * 1.25f, p);
        }
        // sweeping highlight
        float band = w * 0.35f;
        float x0 = -band + (w + band * 2) * shimmer;
        android.graphics.LinearGradient g = new android.graphics.LinearGradient(
                x0, 0, x0 + band, 0,
                new int[]{Color.argb(0, 80, 220, 160), Color.argb(26, 80, 220, 160), Color.argb(0, 80, 220, 160)},
                new float[]{0f, .5f, 1f}, android.graphics.Shader.TileMode.CLAMP);
        p.setShader(g);
        canvas.drawRect(0, 0, w, h, p);
        p.setShader(null);
        label(canvas, "Загружаем свечи с Bybit…", Ui.dp(getContext(), 12), Ui.dp(getContext(), 14), Ui.MUTED, Ui.dp(getContext(), 9), true);
    }

    private void drawAverage(Canvas canvas, int period, int color, float left, float step,
                             double min, double max, float top, float bottom, int start, int end) {
        if (values.size() < 2) return;
        Path path = new Path();
        for (int i = start; i <= end; i++) {
            float x = left + (i - start + .5f) * step;
            float y = map(ema(i, period), min, max, top, bottom);
            if (i == start) path.moveTo(x, y); else path.lineTo(x, y);
        }
        p.setColor(color);
        p.setStrokeWidth(Ui.dp(getContext(), 1.3f));
        p.setStyle(Paint.Style.STROKE);
        p.setPathEffect(null);
        canvas.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);
    }

    private float map(double v, double min, double max, float top, float bottom) {
        return bottom - (float) ((v - min) / (max - min)) * (bottom - top);
    }

    private void drawLevel(Canvas canvas, float left, float right, double min, double max,
                           float top, float bottom, double value, int color, String tag, int alpha) {
        if (!Double.isFinite(value) || value < min || value > max) return;
        float y = map(value, min, max, top, bottom);
        p.setAlpha(alpha);
        p.setColor(color);
        p.setStrokeWidth(Ui.dp(getContext(), 1));
        p.setPathEffect(new DashPathEffect(new float[]{Ui.dp(getContext(), 4), Ui.dp(getContext(), 4)}, 0));
        canvas.drawLine(left, y, right, y, p);
        p.setPathEffect(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        canvas.drawRoundRect(new RectF(right - Ui.dp(getContext(), 27), y - Ui.dp(getContext(), 8), right, y + Ui.dp(getContext(), 8)),
                Ui.dp(getContext(), 5), Ui.dp(getContext(), 5), p);
        p.setColor(Ui.BG);
        p.setTextSize(Ui.dp(getContext(), 7));
        p.setTypeface(Typeface.DEFAULT_BOLD);
        canvas.drawText(tag, right - Ui.dp(getContext(), 22), y + Ui.dp(getContext(), 2.5f), p);
        p.setAlpha(255);
    }

    private String fmtAxis(double value) {
        if (!Double.isFinite(value)) return "—";
        if (value >= 1000) return String.format(Locale.US, "%,.0f", value);
        if (value >= 100) return String.format(Locale.US, "%,.1f", value);
        if (value >= 1) return String.format(Locale.US, "%.2f", value);
        if (value >= 0.01) return String.format(Locale.US, "%.4f", value);
        return String.format(Locale.US, "%.6f", value);
    }
}
