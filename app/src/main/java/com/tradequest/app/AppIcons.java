package com.tradequest.app;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.widget.ImageView;
import android.widget.LinearLayout;

/** Выбор значка приложения: каждый значок это отдельный activity-alias. */
final class AppIcons {
    private static final String[] ALIAS = {"IconWinter", "IconCandles", "IconDiamond", "IconHamster", "IconNight", "IconClassic"};
    private static final String[] NAME = {"Зима", "Свечи", "Алмаз", "Хомяк", "Ночь", "Классика"};
    private static final int[] RES = {R.drawable.icon_winter, R.drawable.icon_candles, R.drawable.icon_diamond, R.drawable.icon_hamster, R.drawable.icon_night, R.drawable.ic_launcher};

    private static int selected(Context c) { return c.getSharedPreferences("icons", 0).getInt("icon", 0); }

    static int current(Context c) { return RES[selected(c)]; }

    private static void select(Context c, int id) {
        PackageManager pm = c.getPackageManager();
        set(pm, c, id, true);
        for (int i = 0; i < ALIAS.length; i++) if (i != id) set(pm, c, i, false);
        c.getSharedPreferences("icons", 0).edit().putInt("icon", id).apply();
    }

    private static void set(PackageManager pm, Context c, int i, boolean on) {
        pm.setComponentEnabledSetting(new ComponentName(c.getPackageName(), "com.tradequest.app." + ALIAS[i]),
                on ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
    }

    static LinearLayout card(Context c, Runnable refresh) {
        LinearLayout card = Ui.card(c);
        card.addView(Ui.text(c, "Значок приложения", 16, Ui.TEXT, true));
        LinearLayout row = null;
        for (int i = 0; i < ALIAS.length; i++) {
            final int id = i;
            if (i % 3 == 0) { row = Ui.row(c); Ui.pad(c, row, 0, 12, 0, 0); card.addView(row); }
            LinearLayout item = Ui.column(c);
            item.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
            ImageView image = new ImageView(c);
            image.setImageResource(RES[i]);
            item.addView(image, Ui.lp(c, 60, 60));
            Ui.gap(c, item, 6);
            item.addView(Ui.text(c, NAME[i], 12, i == selected(c) ? Ui.GREEN : Ui.MUTED, i == selected(c)));
            Ui.onClick(item, () -> { select(c, id); refresh.run(); });
            row.addView(item, new LinearLayout.LayoutParams(0, -2, 1));
        }
        return card;
    }
}
