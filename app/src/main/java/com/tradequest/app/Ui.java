package com.tradequest.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * TradeQuest 2.0 design system: palette, shapes, cards, buttons,
 * chip rows, segmented controls, animated numbers and misc motion helpers.
 */
final class Ui {
    private Ui() {}

    // ---- palette -------------------------------------------------------
    static final int BG        = Color.rgb(7, 10, 16);
    static final int BG_SOFT   = Color.rgb(11, 15, 22);
    static final int PANEL     = Color.rgb(15, 20, 29);
    static final int PANEL_2   = Color.rgb(22, 29, 41);
    static final int PANEL_3   = Color.rgb(30, 39, 54);
    static final int BORDER    = Color.rgb(32, 42, 57);
    static final int BORDER_LT = Color.rgb(43, 56, 75);
    static final int TEXT      = Color.rgb(237, 242, 247);
    static final int TEXT_DIM  = Color.rgb(176, 186, 200);
    static final int MUTED     = Color.rgb(130, 141, 159);

    static final int GREEN     = Color.rgb(46, 224, 138);
    static final int GREEN_BG  = Color.rgb(16, 38, 30);
    static final int GREEN_BR  = Color.rgb(34, 84, 62);
    static final int GREEN_TXT = Color.rgb(12, 24, 18);

    static final int RED       = Color.rgb(255, 92, 122);
    static final int RED_BG    = Color.rgb(42, 22, 30);
    static final int RED_BR    = Color.rgb(104, 50, 64);

    static final int BLUE      = Color.rgb(86, 156, 255);
    static final int GOLD      = Color.rgb(255, 199, 88);
    static final int VIOLET    = Color.rgb(178, 132, 255);

    // ---- core helpers ---------------------------------------------------

    static int dp(Context c, float v) {
        return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f);
    }

    static GradientDrawable shape(Context c, int color, float radiusDp, Integer strokeColor, Float strokeDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, radiusDp));
        if (strokeColor != null && strokeDp != null && strokeDp > 0) d.setStroke(dp(c, strokeDp), strokeColor);
        return d;
    }

    static GradientDrawable gradient(Context c, int[] colors, float radiusDp, Integer strokeColor, Float strokeDp) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR, colors);
        d.setCornerRadius(dp(c, radiusDp));
        if (strokeColor != null && strokeDp != null && strokeDp > 0) d.setStroke(dp(c, strokeDp), strokeColor);
        return d;
    }

    static RippleDrawable ripple(Context c, int color, float radiusDp, Integer strokeColor) {
        GradientDrawable bg = shape(c, color, radiusDp, strokeColor, strokeColor == null ? 0f : 1f);
        return new RippleDrawable(ColorStateList.valueOf(Color.argb(40, 255, 255, 255)), bg, null);
    }

    static TextView text(Context c, String value, float sizeSp, int color, boolean bold) {
        TextView v = new TextView(c);
        v.setText(value);
        v.setTextSize(sizeSp);
        v.setTextColor(color);
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        v.setIncludeFontPadding(false);
        return v;
    }

    static TextView label(Context c, String value, int color) {
        TextView v = text(c, value, 10, color, true);
        v.setLetterSpacing(0.12f);
        v.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
        return v;
    }

    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static void pad(Context c, View v, float l, float t, float r, float b) {
        v.setPadding(dp(c, l), dp(c, t), dp(c, r), dp(c, b));
    }

    static LinearLayout.LayoutParams lp(Context c, int width, int height) {
        return new LinearLayout.LayoutParams(width < 0 ? width : dp(c, width), height < 0 ? height : dp(c, height));
    }

    static void gap(Context c, LinearLayout parent, float heightDp) {
        View v = new View(parent.getContext());
        parent.addView(v, lp(c, 1, (int) heightDp));
    }

    static LinearLayout card(Context c) {
        LinearLayout card = column(c);
        card.setBackground(shape(c, PANEL, 20, BORDER, 1f));
        pad(c, card, 16, 16, 16, 16);
        return card;
    }

    static LinearLayout card(Context c, int color, Integer stroke) {
        LinearLayout card = column(c);
        card.setBackground(shape(c, color, 20, stroke == null ? BORDER : stroke, 1f));
        pad(c, card, 16, 16, 16, 16);
        return card;
    }

    static ScrollView scroll(Context c, LinearLayout parent) {
        ScrollView s = new ScrollView(c);
        s.setFillViewport(false);
        s.setClipToPadding(false);
        parent.addView(s, new LinearLayout.LayoutParams(-1, 0, 1));
        return s;
    }

    static LinearLayout content(Context c, ScrollView scrollParent, float sideDp) {
        LinearLayout c2 = column(c);
        pad(c, c2, sideDp, 8, sideDp, 26);
        scrollParent.addView(c2);
        return c2;
    }

    // ---- buttons ---------------------------------------------------------

    static TextView button(Context c, String label, boolean primary) {
        TextView b = text(c, label, 15, primary ? GREEN_TXT : TEXT, true);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(c, 52));
        b.setBackground(ripple(c, primary ? GREEN : PANEL_2, 17, primary ? null : BORDER));
        b.setClickable(true);
        b.setFocusable(true);
        b.setElevation(dp(c, primary ? 4 : 0));
        return b;
    }

    static TextView ghostButton(Context c, String label, int textColor) {
        TextView b = text(c, label, 14, textColor, true);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(c, 46));
        b.setBackground(ripple(c, PANEL, 15, BORDER));
        b.setClickable(true);
        b.setFocusable(true);
        return b;
    }

    /** Click listener with a subtle press-scale animation. */
    static void onClick(View v, final Runnable action) {
        v.setOnClickListener(view -> {
            view.animate().scaleX(0.97f).scaleY(0.97f).setDuration(70)
                    .withEndAction(() -> view.animate().scaleX(1f).scaleY(1f).setDuration(120)
                            .setInterpolator(new OvershootInterpolator(1.6f)).start()).start();
            if (action != null) action.run();
        });
    }

    static void addButton(Context c, LinearLayout parent, String label, boolean primary, final Runnable action) {
        TextView b = button(c, label, primary);
        LinearLayout.LayoutParams p = lp(c, -1, 52);
        p.bottomMargin = dp(c, 8);
        parent.addView(b, p);
        onClick(b, action);
    }

    // ---- inputs ----------------------------------------------------------

    static EditText input(Context c, String value) {
        EditText e = new EditText(c);
        e.setSingleLine(true);
        e.setText(value);
        e.setTextSize(15);
        e.setTextColor(TEXT);
        e.setHintTextColor(MUTED);
        e.setSelectAllOnFocus(true);
        e.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        e.setInputType(android.view.inputmethod.EditorInfo.TYPE_CLASS_NUMBER
                | android.view.inputmethod.EditorInfo.TYPE_NUMBER_FLAG_DECIMAL);
        e.setBackground(shape(c, PANEL_2, 14, BORDER, 1f));
        pad(c, e, 14, 0, 14, 0);
        return e;
    }

    static EditText textInput(Context c, String value) {
        EditText e = new EditText(c);
        e.setSingleLine(true);
        e.setText(value);
        e.setTextSize(15);
        e.setTextColor(TEXT);
        e.setHintTextColor(MUTED);
        e.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        e.setInputType(android.view.inputmethod.EditorInfo.TYPE_CLASS_TEXT
                | android.view.inputmethod.EditorInfo.TYPE_TEXT_FLAG_CAP_WORDS);
        e.setBackground(shape(c, PANEL_2, 12, BORDER, 1f));
        pad(c, e, 13, 0, 13, 0);
        return e;
    }

    static double parseNum(String value) throws NumberFormatException {
        return Double.parseDouble(value.trim().replace(',', '.'));
    }

    // ---- motion ----------------------------------------------------------

    /** Fade + slide the page root in. */
    static void pageIn(View root) {
        root.setAlpha(0f);
        root.setTranslationY(dp(root.getContext(), 10f));
        root.animate().alpha(1f).translationY(0f).setDuration(280)
                .setInterpolator(new DecelerateInterpolator()).start();
    }

    /**
     * Staggered entrance for direct children of a container.
     * Children must have been pre-hidden with {@link #hideForStagger}.
     */
    static void staggerIn(final LinearLayout container, final int baseDelayMs) {
        container.post(() -> {
            final int count = container.getChildCount();
            for (int i = 0; i < count; i++) {
                View child = container.getChildAt(i);
                if (child == null || child.getVisibility() != View.VISIBLE) continue;
                child.animate()
                        .alpha(1f).translationY(0f)
                        .setDuration(340)
                        .setStartDelay(baseDelayMs + Math.min(i, 9) * 36L)
                        .setInterpolator(new DecelerateInterpolator())
                        .start();
            }
        });
    }

    static void hideForStagger(Context c, LinearLayout container) {
        final int count = container.getChildCount();
        for (int i = 0; i < count; i++) {
            View child = container.getChildAt(i);
            child.setAlpha(0f);
            child.setTranslationY(dp(c, 16f));
        }
    }

    /** Animated number counter for TextViews. */
    static ValueAnimator countUp(final TextView view, double from, double to, int durationMs, final DecimalFormat fmt) {
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        a.setDuration(Math.max(180, durationMs));
        a.setInterpolator(new DecelerateInterpolator());
        final double start = from, end = to;
        a.addUpdateListener(anim -> {
            float f = (Float) anim.getAnimatedValue();
            double v = start + (end - start) * f;
            view.setText(fmt.format(v));
        });
        a.start();
        return a;
    }

    /** Animated width fill for progress bars: child view inside a fixed-height track. */
    static void fillBar(final View bar, float value) {
        final float fraction = Math.max(0.0001f, Math.min(1f, value));
        bar.post(() -> {
            bar.setPivotX(0f);
            bar.setScaleX(0.0001f);
            bar.animate().scaleX(fraction).setDuration(900)
                    .setInterpolator(new DecelerateInterpolator()).start();
        });
    }

    // ---- chip row (replacement for buggy Spinners) ------------------------

    interface ChipCallback {
        void onSelect(int index);
    }

    static final class ChipRow {
        final HorizontalScrollView scroll;
        final LinearLayout track;
        final TextView[] chips;
        final Context ctx;
        final int accent;
        int selected = -1;

        ChipRow(Context c, String[] labels, int selectedIdx, int accentColor, final ChipCallback callback) {
            ctx = c;
            accent = accentColor;
            scroll = new HorizontalScrollView(c);
            scroll.setHorizontalScrollBarEnabled(false);
            scroll.setFillViewport(true);
            track = row(c);
            pad(c, track, 2, 2, 2, 2);
            scroll.addView(track);
            chips = new TextView[labels.length];
            for (int i = 0; i < labels.length; i++) {
                final int idx = i;
                TextView chip = text(c, labels[i], 12.5f, MUTED, true);
                chip.setGravity(Gravity.CENTER);
                pad(c, chip, 16, 0, 16, 0);
                chip.setBackground(shape(c, PANEL_2, 12, BORDER, 1f));
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(c, 36));
                p.rightMargin = dp(c, 7);
                track.addView(chip, p);
                chips[i] = chip;
                onClick(chip, () -> {
                    if (selected != idx) {
                        setSelected(idx, true);
                        if (callback != null) callback.onSelect(idx);
                    }
                });
            }
            setSelected(selectedIdx, false);
        }

        void setSelected(int idx, boolean animate) {
            if (idx < 0 || idx >= chips.length) return;
            selected = idx;
            for (int i = 0; i < chips.length; i++) {
                TextView chip = chips[i];
                boolean on = i == idx;
                chip.setBackground(shape(ctx, on ? accent : PANEL_2, 12, on ? accent : BORDER, 1f));
                chip.setTextColor(on ? (accent == GREEN ? GREEN_TXT : BG) : MUTED);
            }
            if (animate) {
                TextView chip = chips[idx];
                chip.animate().scaleX(1.12f).scaleY(1.12f).setDuration(90)
                        .withEndAction(() -> chip.animate().scaleX(1f).scaleY(1f).setDuration(140)
                                .setInterpolator(new OvershootInterpolator(1.8f)).start()).start();
                final int index = idx;
                scroll.post(() -> {
                    TextView target = chips[index];
                    int left = target.getLeft();
                    int right = target.getRight();
                    scroll.smoothScrollTo(Math.max(0, (left + right) / 2 - scroll.getWidth() / 2), 0);
                });
            }
        }
    }

    // ---- segmented control with sliding thumb ------------------------------

    interface SegmentedCallback {
        void onSelect(int index);
    }

    static final class Segmented extends FrameLayout {
        private final View thumb;
        private final LinearLayout row;
        private final TextView[] items;
        private final int[] thumbColors;
        private final int onTextColor;
        private int selected = 0;
        private SegmentedCallback callback;

        Segmented(Context c, String[] labels, int[] thumbColorsPerIndex, int initiallySelected) {
            super(c);
            thumbColors = thumbColorsPerIndex;
            selected = initiallySelected;
            boolean lightThumb = thumbColorsPerIndex[initiallySelected] == GREEN;
            onTextColor = lightThumb ? GREEN_TXT : BG;
            setBackground(shape(c, PANEL_2, 15, BORDER, 1f));
            pad(c, this, 4, 4, 4, 4);
            thumb = new View(c);
            thumb.setBackground(shape(c, thumbColorsPerIndex[selected], 12, null, null));
            addView(thumb, new FrameLayout.LayoutParams(0, -1));
            row = row(c);
            addView(row, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL));
            items = new TextView[labels.length];
            for (int i = 0; i < labels.length; i++) {
                final int idx = i;
                TextView item = text(c, labels[i], 13.5f, MUTED, true);
                item.setGravity(Gravity.CENTER);
                items[i] = item;
                row.addView(item, new LinearLayout.LayoutParams(0, dp(c, 44), 1));
                item.setOnClickListener(v -> select(idx, true));
            }
            post(() -> moveThumb(false));
            select(initiallySelected, false);
        }

        void setCallback(SegmentedCallback cb) { callback = cb; }

        int getSelected() { return selected; }

        void select(int idx, boolean animate) {
            if (idx < 0 || idx >= items.length) return;
            boolean fire = idx != selected;
            selected = idx;
            int color = thumbColors[idx];
            thumb.setBackground(shape(getContext(), color, 12, null, null));
            int onText = color == GREEN ? GREEN_TXT : TEXT;
            for (int i = 0; i < items.length; i++) {
                items[i].setTextColor(i == idx ? onText : MUTED);
            }
            if (animate) moveThumb(true);
            else post(() -> moveThumb(false));
            if (fire && animate && callback != null) callback.onSelect(idx);
        }

        private void moveThumb(boolean animate) {
            if (getWidth() <= 0 || items.length == 0) return;
            float pad = dp(getContext(), 4);
            float w = (getWidth() - pad * 2) / items.length;
            float tx = pad + w * selected;
            if (animate) {
                thumb.animate().translationX(tx).setDuration(230)
                        .setInterpolator(new OvershootInterpolator(1.1f)).start();
            } else {
                thumb.setTranslationX(tx);
            }
            FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) thumb.getLayoutParams();
            p.width = (int) w;
            p.height = -1;
            thumb.setLayoutParams(p);
        }
    }

    // ---- quick value chips under inputs (50 / 100 / MAX) -------------------

    static LinearLayout quickChips(Context c, LinearLayout parent, String[] values, final java.util.function.Consumer<String> apply) {
        LinearLayout line = row(c);
        for (final String v : values) {
            TextView chip = text(c, v, 11.5f, TEXT_DIM, true);
            chip.setGravity(Gravity.CENTER);
                pad(c, chip, 16, 0, 16, 0);
            chip.setBackground(ripple(c, PANEL_2, 11, BORDER));
            chip.setClickable(true);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(c, 32), 1);
            p.rightMargin = dp(c, 6);
            line.addView(chip, p);
            onClick(chip, () -> apply.accept(v));
        }
        parent.addView(line, lp(c, -1, 32));
        return line;
    }

    // ---- text watcher helper ----------------------------------------------

    static TextWatcher watcher(Runnable onChange) {
        return new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int a) {}
            @Override public void onTextChanged(CharSequence s, int st, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { onChange.run(); }
        };
    }

    /** Simple stat row: muted label on the left, value on the right. */
    static void statRow(Context c, LinearLayout parent, String name, String value, int valueColor) {
        LinearLayout r = row(c);
        r.addView(text(c, name, 12.5f, MUTED, false), new LinearLayout.LayoutParams(0, -2, 1));
        TextView v = text(c, value, 12.5f, valueColor, true);
        v.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        r.addView(v, lp(c, -2, -2));
        parent.addView(r, lp(c, -1, 26));
    }

    // ---- celebration particle burst ------------------------------------------------

    static final class SparklesView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final List<float[]> particles = new ArrayList<>();
        private final List<Integer> colors = new ArrayList<>();
        private ValueAnimator anim;
        private float t = -1f;

        SparklesView(Context c) {
            super(c);
            setWillNotDraw(false);
            setClickable(false);
        }

        void burst(final int[] palette) {
            if (getWidth() <= 0 || getHeight() <= 0) {
                post(() -> burst(palette));
                return;
            }
            particles.clear();
            colors.clear();
            java.util.Random r = new java.util.Random();
            for (int i = 0; i < 36; i++) {
                double ang = r.nextDouble() * Math.PI * 2;
                float sp = dp(getContext(), 2.5f + r.nextFloat() * 7f);
                particles.add(new float[]{
                        getWidth() / 2f + r.nextFloat() * dp(getContext(), 24) - dp(getContext(), 12),
                        getHeight() * 0.4f,
                        (float) Math.cos(ang) * sp,
                        (float) Math.sin(ang) * sp - dp(getContext(), 3f),
                        dp(getContext(), 1.4f + r.nextFloat() * 2.4f)});
                colors.add(palette[r.nextInt(palette.length)]);
            }
            if (anim != null) anim.cancel();
            anim = ValueAnimator.ofFloat(0f, 1f);
            anim.setDuration(1250);
            anim.setInterpolator(new DecelerateInterpolator());
            anim.addUpdateListener(a -> {
                t = (Float) a.getAnimatedValue();
                invalidate();
            });
            anim.start();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (t < 0f || t >= 1f || particles.isEmpty()) return;
            for (int i = 0; i < particles.size(); i++) {
                float[] q = particles.get(i);
                float x = q[0] + q[2] * t * 24f;
                float y = q[1] + q[3] * t * 24f + 0.5f * dp(getContext(), 10f) * t * t * 24f;
                int alpha = (int) (235 * (1 - t));
                if (alpha <= 0) continue;
                paint.setColor(colors.get(i));
                paint.setAlpha(alpha);
                canvas.drawCircle(x, y, q[4], paint);
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            if (anim != null) anim.cancel();
            t = -1f;
        }
    }
}
