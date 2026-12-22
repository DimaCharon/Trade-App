package com.tradequest.app;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Векторные значки в одном стиле: сетка 24x24, линия 1.8. */
final class IconView extends View {
    private final String kind;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    IconView(Context c, String kind, int color) {
        super(c);
        this.kind = kind;
        p.setColor(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.8f);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
    }
    private void line(Canvas c, float... v) {
        Path path = new Path();
        path.moveTo(v[0], v[1]);
        for (int i = 2; i < v.length; i += 2) path.lineTo(v[i], v[i + 1]);
        c.drawPath(path, p);
    }
    @Override protected void onDraw(Canvas c) {
        float w = getWidth() - getPaddingLeft() - getPaddingRight(), h = getHeight() - getPaddingTop() - getPaddingBottom();
        float s = Math.min(w, h) / 24f;
        c.translate(getPaddingLeft() + (w - 24 * s) / 2, getPaddingTop() + (h - 24 * s) / 2);
        c.scale(s, s);
        switch (kind) {
            case "home": line(c, 3,11, 12,3.5f, 21,11); line(c, 5.5f,9.5f, 5.5f,20, 18.5f,20, 18.5f,9.5f); line(c, 10,20, 10,14, 14,14, 14,20); break;
            case "practice": line(c, 7,3, 7,21); line(c, 17,2, 17,18); c.drawRoundRect(4.5f,7,9.5f,17,1,1,p); c.drawRoundRect(14.5f,5,19.5f,13,1,1,p); break;
            case "calendar": c.drawRoundRect(3.5f,5,20.5f,20.5f,3,3,p); line(c, 3.5f,10, 20.5f,10); line(c, 8,3, 8,7); line(c, 16,3, 16,7); break;
            case "profile": c.drawCircle(12,8,4,p); c.drawArc(4,14,20,28,200,140,false,p); break;
            case "back": line(c, 14.5f,5, 7.5f,12, 14.5f,19); break;
            case "next": line(c, 9.5f,5, 16.5f,12, 9.5f,19); break;
            case "check": line(c, 4.5f,12.5f, 9.5f,17.5f, 19.5f,6.5f); break;
            case "chart": line(c, 4,18, 10,12, 13,15, 20,7); line(c, 15,7, 20,7, 20,12); break;
            case "book": line(c, 12,6, 4,4, 4,18, 12,20, 20,18, 20,4, 12,6, 12,20); break;
            case "edit": line(c, 4,20, 5,15.5f, 16,4.5f, 19.5f,8, 8.5f,19, 4,20); break;
            case "exit": line(c, 10,4, 4,4, 4,20, 10,20); line(c, 9,12, 20,12); line(c, 16,8, 20,12, 16,16); break;
            case "trash": line(c, 4,7, 20,7); line(c, 9,7, 9,4, 15,4, 15,7); line(c, 6,7, 7,20, 17,20, 18,7); break;
            default: line(c, 12,3, 20,6, 19,15, 12,21, 5,15, 4,6, 12,3);
        }
    }
    static String of(String glyph) {
        switch (glyph) {
            case "◷": return "calendar";
            case "↗": return "chart";
            case "▤": return "book";
            case "✎": return "edit";
            case "⇥": return "exit";
            case "⌫": return "trash";
            default: return "shield";
        }
    }
}
