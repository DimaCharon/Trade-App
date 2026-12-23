package com.tradequest.app;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import java.util.Random;

/** Снег поверх приложения: точки и шестилучевые снежинки. Касания не перехватывает. */
final class SnowView extends View {
    private final float[][] f = new float[70][5];
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random r = new Random();
    private long last;
    private boolean running;
    // Время берём из кадра экрана (наносекунды): шаг ровный и на 60, и на 120 Гц.
    private final android.view.Choreographer.FrameCallback tick = new android.view.Choreographer.FrameCallback() {
        @Override public void doFrame(long now) {
            if (!running) return;
            float dt = last == 0 ? 0 : Math.min(0.05f, (now - last) / 1e9f);
            last = now;
            for (float[] s : f) {
                s[1] += dt * (0.025f + s[2] * 0.008f);
                s[3] += dt;
                if (s[1] > 1.02f) { s[1] = -0.02f; s[0] = r.nextFloat(); }
            }
            invalidate();
            android.view.Choreographer.getInstance().postFrameCallback(this);
        }
    };

    @Override public void onVisibilityAggregated(boolean visible) {
        super.onVisibilityAggregated(visible);
        android.view.Choreographer.getInstance().removeFrameCallback(tick);
        running = visible;
        last = 0;
        if (visible) android.view.Choreographer.getInstance().postFrameCallback(tick);
        highRefresh(visible);
    }

    /** Пока идёт снег, просим у экрана максимальную частоту, потом возвращаем обычную. */
    private void highRefresh(boolean on) {
        if (!(getContext() instanceof android.app.Activity)) return;
        android.view.Window w = ((android.app.Activity) getContext()).getWindow();
        android.view.Display d = ((android.app.Activity) getContext()).getWindowManager().getDefaultDisplay();
        android.view.Display.Mode now = d.getMode(), best = now;
        for (android.view.Display.Mode m : d.getSupportedModes())
            if (m.getPhysicalWidth() == now.getPhysicalWidth() && m.getPhysicalHeight() == now.getPhysicalHeight()
                    && m.getRefreshRate() > best.getRefreshRate() && m.getRefreshRate() < 121) best = m;
        android.view.WindowManager.LayoutParams a = w.getAttributes();
        a.preferredDisplayModeId = on ? best.getModeId() : 0;
        w.setAttributes(a);
    }
    SnowView(Context c) {
        super(c);
        p.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < f.length; i++) {
            boolean flake = i % 4 == 0;
            f[i] = new float[]{r.nextFloat(), r.nextFloat(), flake ? 4 + r.nextFloat() * 4 : 1 + r.nextFloat() * 1.6f, r.nextFloat() * 6.28f, flake ? 1 : 0};
        }
    }
    @Override protected void onDraw(Canvas c) {
        float dp = getResources().getDisplayMetrics().density;
        for (float[] s : f) {
            float x = s[0] * getWidth() + (float) Math.sin(s[3]) * 10 * dp, y = s[1] * getHeight(), size = s[2] * dp;
            p.setColor(Color.argb(s[4] == 1 ? 170 : 130, 225, 240, 255));
            if (s[4] == 0) { p.setStyle(Paint.Style.FILL); c.drawCircle(x, y, size, p); continue; }
            p.setStrokeWidth(dp);
            c.save();
            c.translate(x, y);
            c.rotate(s[3] * 20);
            for (int a = 0; a < 6; a++) {
                c.drawLine(0, 0, 0, -size, p);
                c.drawLine(0, -size * .55f, size * .25f, -size * .8f, p);
                c.drawLine(0, -size * .55f, -size * .25f, -size * .8f, p);
                c.rotate(60);
            }
            c.restore();
        }
    }
}
