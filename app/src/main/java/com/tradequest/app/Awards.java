package com.tradequest.app;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Награды за опыт с нарисованными значками. */
final class Awards {
    static final int[] XP = {100, 300, 700, 1500, 3000, 6000};
    static final String[] NAME = {"Хомяк-стажёр", "Ловец ножей", "Алмазные лапки", "Кит из ванной", "Шептун свечей", "Барон стоп-лосса"};
    static final String[] JOKE = {"Уже нажал кнопку. Щёки полны надежд.", "Поймал падающий нож. Пальцы пока на месте.", "Держит так крепко, что мышка скрипит.", "Волны от его сделок гонят уточку к борту.", "Разговаривает с графиком. График иногда отвечает.", "Выходит вовремя и даже не плачет."};

    static int earned(int xp) { int n = 0; while (n < XP.length && xp >= XP[n]) n++; return n; }

    static final class Badge extends View {
        private final int id; private final boolean on;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Badge(Context c, int id, boolean on) { super(c); this.id = id; this.on = on; }
        private void oval(Canvas c, int color, float x, float y, float rx, float ry) { p.setColor(on ? color : Ui.PANEL_3); c.drawOval(x - rx, y - ry, x + rx, y + ry, p); }
        private void poly(Canvas c, int color, float... v) {
            Path path = new Path();
            path.moveTo(v[0], v[1]);
            for (int i = 2; i < v.length; i += 2) path.lineTo(v[i], v[i + 1]);
            p.setColor(on ? color : Ui.PANEL_3);
            c.drawPath(path, p);
        }
        @Override protected void onDraw(Canvas c) {
            float s = Math.min(getWidth(), getHeight()) / 48f;
            c.scale(s, s);
            oval(c, Ui.GOLD, 24, 24, 23, 23);
            p.setColor(Ui.PANEL_2); c.drawCircle(24, 24, 19.5f, p);
            int fur = Color.rgb(232, 160, 92), ink = Color.rgb(20, 24, 32), ice = Color.rgb(120, 215, 255);
            if (id == 0) { oval(c,fur,15,16,5,5); oval(c,fur,33,16,5,5); oval(c,fur,24,26,13,12); oval(c,Color.WHITE,18,31,6,5); oval(c,Color.WHITE,30,31,6,5); oval(c,ink,19,23,2,2.5f); oval(c,ink,29,23,2,2.5f); oval(c,Ui.RED,24,28,2,1.5f); }
            else if (id == 1) { poly(c,Color.LTGRAY,14,9,27,22,23,30,14,20); poly(c,fur,23,28,28,23,37,35,33,39); }
            else if (id == 2) { poly(c,ice,15,15,33,15,39,22,24,38,9,22); poly(c,Color.WHITE,18,17,24,17,19,23,13,22); }
            else if (id == 3) { oval(c,Ui.BLUE,22,27,13,10); poly(c,Ui.BLUE,32,26,40,17,39,30); oval(c,ink,17,25,2,2); poly(c,ice,20,16,16,8,22,12,26,8,23,16); }
            else if (id == 4) { poly(c,Ui.GREEN,17,20,31,20,31,37,17,37); poly(c,Color.LTGRAY,23,15,25,15,25,20,23,20); oval(c,Ui.GOLD,24,11,3.5f,5); oval(c,ink,21,27,1.8f,2); oval(c,ink,28,27,1.8f,2); }
            else { poly(c,Ui.VIOLET,11,32,9,15,18,22,24,11,30,22,39,15,37,32); poly(c,Ui.GOLD,11,34,37,34,37,38,11,38); }
        }
    }

    static LinearLayout card(Context c, int xp) {
        LinearLayout card = Ui.card(c);
        card.addView(Ui.text(c, "Награды: " + earned(xp) + " из " + XP.length, 16, Ui.TEXT, true));
        for (int i = 0; i < XP.length; i++) {
            boolean on = xp >= XP[i];
            LinearLayout row = Ui.row(c);
            Ui.pad(c, row, 0, 12, 0, 0);
            row.addView(new Badge(c, i, on), Ui.lp(c, 52, 52));
            LinearLayout copy = Ui.column(c);
            Ui.pad(c, copy, 12, 0, 0, 0);
            copy.addView(Ui.text(c, NAME[i], 14, on ? Ui.TEXT : Ui.MUTED, true));
            Ui.gap(c, copy, 4);
            copy.addView(Ui.text(c, on ? JOKE[i] : "Откроется на " + XP[i] + " XP", 11.5f, Ui.MUTED, false));
            row.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
            card.addView(row);
        }
        return card;
    }
}
