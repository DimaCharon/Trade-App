package com.tradequest.app;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.Switch;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONObject;
import java.text.DecimalFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * TradeQuest 2.0 — анимированный исторический тренажёр на реальных свечах Bybit.
 */
public class MainActivity extends Activity {

    // ---- состояние ---------------------------------------------------------
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Handler replay = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newCachedThreadPool();
    private SharedPreferences prefs;
    private LinearLayout root;
    private int page = 0; // 0 home, 1 practice, 2 setup, 3 result, 4 stats, 5 lessons, 6 welcome, 7 lesson, 8 calendar, 9 profile, 10 legal, 11 legalText

    // рынок / сценарий
    private List<MarketData.Candle> candles = new ArrayList<>();
    private String symbol = "BTCUSDT";
    private String interval = "15";
    private boolean binaryMode = false;
    private String loadedSymbol = "", loadedInterval = "";
    private boolean loadedBinary = false;
    private int pivot = -1;
    private int loadSeq = 0;
    private boolean loading = false;
    private String loadError = null;

    // сделка
    private TradeSimulator.Result tradeResult;
    private TradeSimulator.BinaryResult binaryResult;
    private boolean isLong = true;
    private int leverage = 5;
    private int expiryMinutes = 15;
    private static final double BINARY_PAYOUT = 0.80;

    // профиль / статистика
    private double balance = 10000.0;
    private int xp = 0, trades = 0, wins = 0;
    private SnowView snow;
    private String loadingKey = "";
    private double netPnl = 0;
    private final List<JSONObject> tradeHistory = new ArrayList<>();
    private int calendarMonthOffset = 0;

    // вьюхи практики
    private Ui.ChipRow pairChips, tfChips;
    private CandleChartView practiceChart, feedChart, setupChart, resultChart;
    private TextView practicePrice, practiceStatus, practiceTrend, practiceHeaderLabel, feedMeta;
    private LinearLayout indicatorBox, marketStatsBox;

    // движок раскрытия сделки
    private Runnable activeReplay;
    private ResultViews rv;

    private static final String[] PAIRS = {"BTCUSDT","ETHUSDT","SOLUSDT","XRPUSDT","DOGEUSDT","ADAUSDT","LINKUSDT","AVAXUSDT","LTCUSDT","BCHUSDT","SUIUSDT","TONUSDT","1000PEPEUSDT","XAUTUSDT"};
    private static final String[] TICKERS = {"BTC","ETH","SOL","XRP","DOGE","ADA","LINK","AVAX","LTC","BCH","SUI","TON","PEPE","XAU"};
    private static final String[] INTERVALS = {"1","5","15","60","240","D"};
    private static final String[] TF_LABELS = {"1m","5m","15m","1h","4h","1D"};
    private static final int[] TF_MINUTES = {1,5,15,60,240,1440};

    private final DecimalFormat moneyFmt = new DecimalFormat("+#,##0.00;-#,##0.00");
    private final DecimalFormat plainFmt = new DecimalFormat("#,##0.00");
    private final DecimalFormat pctFmt = new DecimalFormat("+#,##0.00;-#,##0.00");

    // ---- жизненный цикл ------------------------------------------------------

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        MarketData.cacheDir = getCacheDir();
        snow = new SnowView(this);
        ((android.view.ViewGroup) getWindow().getDecorView()).addView(snow, new android.view.ViewGroup.LayoutParams(-1, -1));
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        prefs = getSharedPreferences("tradequest_local", MODE_PRIVATE);
        balance = Double.longBitsToDouble(prefs.getLong("balance", Double.doubleToLongBits(10000.0)));
        xp = prefs.getInt("xp", 0);
        snow.setVisibility(prefs.getBoolean("snow", false) ? View.VISIBLE : View.GONE);
        trades = prefs.getInt("trades", 0);
        wins = prefs.getInt("wins", 0);
        netPnl = Double.longBitsToDouble(prefs.getLong("netPnl", Double.doubleToLongBits(0.0)));
        try {
            JSONArray a = new JSONArray(prefs.getString("trade_history", "[]"));
            for (int i = 0; i < a.length(); i++) tradeHistory.add(a.getJSONObject(i));
        } catch (Exception ignored) {}
        if (prefs.getString("profile_name", "").trim().isEmpty()) showWelcome();
        else { updateDailyStreak(); showHome(); }
    }

    @Override public void onBackPressed() {
        cancelReplay();
        if (page == 11) showLegalDocuments();
        else if (page == 3 || page == 2) showPractice();
        else if (page == 7) showLessons();
        else if (page == 10) { if (prefs.getString("profile_name", "").trim().isEmpty()) showWelcome(); else showProfile(); }
        else if (page == 1 || page == 4 || page == 5 || page == 8 || page == 9) showHome();
        else super.onBackPressed();
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        cancelReplay();
        io.shutdownNow();
    }

    // ---- каркас страницы ------------------------------------------------------

    private void beginPage(String title, boolean back) {
        cancelReplay();
        root = Ui.column(this);
        root.setBackgroundColor(Ui.BG);
        setContentView(root);
        LinearLayout header = Ui.row(this);
        Ui.pad(this, header, 18, 12, 18, 10);
        if (back) {
            IconView backView = new IconView(this, "back", Ui.TEXT);
            backView.setPadding(0, 0, 0, 0);
            header.addView(backView, Ui.lp(this, 38, 40));
            Ui.onClick(backView, this::onBackPressed);
        } else if (title == null) {
            TextView brand = Ui.text(this, "TradeQuest", 32, Ui.TEXT, false);
            brand.setTypeface(Typeface.create("cursive", Typeface.NORMAL));
            brand.setGravity(Gravity.CENTER_VERTICAL);
            header.addView(brand, new LinearLayout.LayoutParams(0, Ui.dp(this, 46), 1));
            android.widget.ImageView logo = new android.widget.ImageView(this);
            logo.setImageResource(AppIcons.current(this));
            header.addView(logo, Ui.lp(this, 46, 46));
        } else {
            TextView mark = Ui.text(this, "TQ", 13, Ui.GREEN_TXT, true);
            mark.setGravity(Gravity.CENTER);
            mark.setBackground(Ui.gradient(this, new int[]{Ui.GREEN, Color.rgb(28, 176, 116)}, 14, null, null));
            header.addView(mark, Ui.lp(this, 38, 38));
            TextView titleView = Ui.text(this, title, 19, Ui.TEXT, true);
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, Ui.dp(this, 40), 1);
            tp.leftMargin = Ui.dp(this, 11);
            header.addView(titleView, tp);
        }
        root.addView(header);
        Ui.pageIn(root);
    }

    private void addBottomNav(int selected) {
        LinearLayout nav = Ui.row(this);
        nav.setBackgroundColor(Ui.BG_SOFT);
        Ui.pad(this, nav, 10, 7, 10, 9);
        nav.setGravity(Gravity.CENTER);
        View hair = new View(this);
        hair.setBackgroundColor(Ui.BORDER);
        root.addView(hair, Ui.lp(this, -1, 1));
        String[] labels = {"Главная", "Практика", "Календарь", "Профиль"};
        String[] icons = {"home", "practice", "calendar", "profile"};
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            LinearLayout item = Ui.column(this);
            item.setGravity(Gravity.CENTER_HORIZONTAL);
            item.setBackground(selected == i ? Ui.shape(this, Ui.PANEL_2, 14, Ui.BORDER, 1f) : null);
            Ui.pad(this, item, 12, 5, 12, 5);
            item.addView(new IconView(this, icons[i], selected == i ? Ui.GREEN : Ui.MUTED), Ui.lp(this, 24, 24));
            TextView label = Ui.text(this, labels[i], 9.5f, selected == i ? Ui.TEXT : Ui.MUTED, selected == i);
            label.setGravity(Gravity.CENTER);
            item.addView(label, Ui.lp(this, -2, 14));
            nav.addView(item, new LinearLayout.LayoutParams(0, Ui.dp(this, 52), 1));
            Ui.onClick(item, () -> {
                if (idx == 0) showHome();
                else if (idx == 1) showPractice();
                else if (idx == 2) showCalendar();
                else showProfile();
            });
        }
        root.addView(nav, Ui.lp(this, -1, 60));
    }

    private void showPageWithStagger(ScrollView s, LinearLayout c) {
        Ui.hideForStagger(this, c);
        Ui.staggerIn(c, 40);
    }

    // ---- экран приветствия ------------------------------------------------------

    private void showWelcome() {
        page = 6;
        beginPage(null, false);
        ScrollView s = Ui.scroll(this, root);
        LinearLayout c = Ui.content(this, s, 20);
        Ui.gap(this, c, 26);

        TextView logo = Ui.text(this, "TQ", 30, Ui.GREEN_TXT, true);
        logo.setGravity(Gravity.CENTER);
        logo.setBackground(Ui.gradient(this, new int[]{Ui.GREEN, Color.rgb(24, 170, 112)}, 22, null, null));
        c.addView(logo, new LinearLayout.LayoutParams(Ui.dp(this, 82), Ui.dp(this, 82)));
        logo.setAlpha(0f);
        logo.setScaleX(0.4f);
        logo.setScaleY(0.4f);
        logo.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(480)
                .setInterpolator(new android.view.animation.OvershootInterpolator(1.35f)).start();

        Ui.gap(this, c, 22);
        TextView hello = Ui.text(this, "Начни свой путь\nв трейдинге", 28, Ui.TEXT, true);
        hello.setLineSpacing(Ui.dp(this, 3), 1f);
        c.addView(hello);
        Ui.gap(this, c, 10);
        TextView sub = Ui.text(this, "Реальные исторические свечи, безопасная виртуальная практика и живая анимация каждой сделки.", 14, Ui.MUTED, false);
        sub.setLineSpacing(Ui.dp(this, 4), 1.12f);
        c.addView(sub);
        Ui.gap(this, c, 22);

        LinearLayout box = Ui.card(this);
        box.addView(Ui.label(this, "ИМЯ ИЛИ НИКНЕЙМ", Ui.GREEN));
        Ui.gap(this, box, 9);
        EditText name = Ui.textInput(this, "");
        name.setHint("Как к тебе обращаться?");
        box.addView(name, Ui.lp(this, -1, 50));
        Ui.gap(this, box, 13);
        box.addView(Ui.label(this, "ПОЧТА · НЕОБЯЗАТЕЛЬНО", Ui.MUTED));
        Ui.gap(this, box, 9);
        EditText email = Ui.textInput(this, "");
        email.setHint("name@example.com");
        email.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        box.addView(email, Ui.lp(this, -1, 50));
        Ui.gap(this, box, 12);
        CheckBox terms = new CheckBox(this);
        terms.setText("Принимаю пользовательское соглашение");
        terms.setTextColor(Ui.TEXT);
        terms.setTextSize(12);
        terms.setButtonTintList(ColorStateList.valueOf(Ui.GREEN));
        box.addView(terms);
        CheckBox privacy = new CheckBox(this);
        privacy.setText("Согласен с политикой конфиденциальности");
        privacy.setTextColor(Ui.TEXT);
        privacy.setTextSize(12);
        privacy.setButtonTintList(ColorStateList.valueOf(Ui.GREEN));
        box.addView(privacy);
        TextView docs = Ui.text(this, "Прочитать документы", 11.5f, Ui.GREEN, true);
        docs.setPadding(Ui.dp(this, 0), Ui.dp(this, 8), 0, Ui.dp(this, 8));
        box.addView(docs);
        Ui.onClick(docs, this::showLegalDocuments);
        c.addView(box);
        Ui.gap(this, c, 16);

        Ui.addButton(this, c, "Создать профиль", true, () -> {
            String value = name.getText().toString().trim();
            if (value.length() < 2) { toast("Имя должно содержать минимум 2 символа"); return; }
            if (!terms.isChecked() || !privacy.isChecked()) { toast("Нужно принять оба документа"); return; }
            hideKeyboard();
            prefs.edit().putString("profile_name", value)
                    .putString("profile_email", email.getText().toString().trim()).apply();
            updateDailyStreak();
            showHome();
        });
        showPageWithStagger(s, c);
    }

    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null && getCurrentFocus() != null) imm.hideSoftInputFromWindow(getCurrentFocus().getWindowToken(), 0);
        } catch (Exception ignored) {}
    }

    // ---- главная ---------------------------------------------------------------

    private void showHome() {
        page = 0;
        beginPage(null, false);
        ScrollView s = Ui.scroll(this, root);
        LinearLayout c = Ui.content(this, s, 16);
        Ui.gap(this, c, 4);

        String name = profileName();
        LinearLayout greet = Ui.row(this);
        LinearLayout greetCopy = Ui.column(this);
        TextView hi = Ui.text(this, "Привет, " + name + "!", 22, Ui.TEXT, true);
        greetCopy.addView(hi);
        Ui.gap(this, greetCopy, 4);
        greetCopy.addView(Ui.text(this, new SimpleDateFormat("d MMMM, EEEE", new Locale("ru")).format(new Date()), 12, Ui.MUTED, false));
        greet.addView(greetCopy, new LinearLayout.LayoutParams(0, -2, 1));
        TextView levelChip = Ui.text(this, "LVL " + (xp / 500 + 1), 11, Ui.GREEN, true);
        levelChip.setGravity(Gravity.CENTER);
        levelChip.setBackground(Ui.shape(this, Ui.GREEN_BG, 11, Ui.GREEN_BR, 1f));
        Ui.pad(this, levelChip, 10, 6, 10, 6);
        greet.addView(levelChip, Ui.lp(this, -2, 28));
        c.addView(greet);
        Ui.gap(this, c, 16);

        // карточка баланса с градиентной рамкой
        FrameLayout heroFrame = new FrameLayout(this);
        heroFrame.setBackground(Ui.gradient(this, new int[]{Color.rgb(38, 108, 82), Color.rgb(30, 66, 110), Color.rgb(96, 70, 140)}, 22, null, null));
        LinearLayout hero = Ui.column(this);
        hero.setBackground(Ui.shape(this, Ui.PANEL, 21, null, null));
        Ui.pad(this, hero, 18, 17, 18, 16);
        heroFrame.addView(hero, new FrameLayout.LayoutParams(-1, -2));
        hero.addView(Ui.label(this, "ВИРТУАЛЬНЫЙ БАЛАНС", Ui.MUTED));
        Ui.gap(this, hero, 9);
        TextView balanceView = Ui.text(this, "0.00 USDT", 30, Ui.TEXT, true);
        hero.addView(balanceView);
        Ui.countUp(balanceView, 0, balance, 950, new DecimalFormat("#,##0.00"));
        Ui.gap(this, hero, 14);
        LinearLayout heroRow = Ui.row(this);
        LinearLayout xpCol = Ui.column(this);
        xpCol.addView(Ui.label(this, "ОПЫТ", Ui.MUTED));
        Ui.gap(this, xpCol, 6);
        xpCol.addView(Ui.text(this, xp + " XP", 16, Ui.GREEN, true));
        heroRow.addView(xpCol, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout tCol = Ui.column(this);
        tCol.setGravity(Gravity.RIGHT);
        tCol.addView(Ui.label(this, "СДЕЛОК", Ui.MUTED));
        Ui.gap(this, tCol, 6);
        tCol.addView(Ui.text(this, String.valueOf(trades), 16, Ui.TEXT, true));
        heroRow.addView(tCol);
        LinearLayout pCol = Ui.column(this);
        pCol.setGravity(Gravity.RIGHT);
        pCol.addView(Ui.label(this, "ЧИСТЫЙ P&L", Ui.MUTED));
        Ui.gap(this, pCol, 6);
        TextView pnlView = Ui.text(this, moneyFmt.format(netPnl), 16, netPnl >= 0 ? Ui.GREEN : Ui.RED, true);
        pCol.addView(pnlView);
        heroRow.addView(pCol, Ui.lp(this, -2, -2));
        heroRow.setPadding(0, 0, 0, 0);
        hero.addView(heroRow);
        Ui.gap(this, hero, 14);
        FrameLayout track = new FrameLayout(this);
        track.setBackground(Ui.shape(this, Ui.PANEL_2, 6, null, null));
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-1, Ui.dp(this, 7));
        hero.addView(track, tp);
        View bar = new View(this);
        bar.setBackground(Ui.gradient(this, new int[]{Ui.GREEN, Color.rgb(86, 200, 255)}, 6, null, null));
        track.addView(bar, new FrameLayout.LayoutParams(-1, -1));
        Ui.fillBar(bar, (xp % 500) / 500f);
        Ui.gap(this, hero, 7);
        hero.addView(Ui.text(this, "Уровень " + (xp / 500 + 1) + " · до следующего " + (500 - xp % 500) + " XP", 10.5f, Ui.MUTED, false));
        c.addView(heroFrame);
        Ui.gap(this, c, 14);

        // быстрые плитки
        LinearLayout quick = Ui.row(this);
        LinearLayout practiceTile = Ui.card(this, Ui.PANEL, Ui.GREEN_BR);
        practiceTile.addView(Ui.label(this, "ПРАКТИКА", Ui.GREEN));
        Ui.gap(this, practiceTile, 9);
        practiceTile.addView(Ui.text(this, "Исторические сделки", 15, Ui.TEXT, true));
        Ui.gap(this, practiceTile, 5);
        practiceTile.addView(Ui.text(this, "Реальные свечи Bybit с живым раскрытием истории", 11, Ui.MUTED, false));
        Ui.onClick(practiceTile, this::showPractice);
        quick.addView(practiceTile, new LinearLayout.LayoutParams(0, Ui.dp(this, 150), 1));
        LinearLayout calTile = Ui.card(this);
        calTile.addView(Ui.label(this, "КАЛЕНДАРЬ", Ui.BLUE));
        Ui.gap(this, calTile, 9);
        calTile.addView(Ui.text(this, "Мои сделки", 15, Ui.TEXT, true));
        Ui.gap(this, calTile, 5);
        calTile.addView(Ui.text(this, "Журнал результатов и месячный P&L", 11, Ui.MUTED, false));
        Ui.onClick(calTile, this::showCalendar);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, Ui.dp(this, 150), 1);
        cp.leftMargin = Ui.dp(this, 9);
        quick.addView(calTile, cp);
        c.addView(quick);
        Ui.gap(this, c, 14);

        // серия дней
        int streakDays = prefs.getInt("streak_days", 0);
        LinearLayout streakCard = Ui.card(this);
        LinearLayout streakRow = Ui.row(this);
        FlameView flame = new FlameView(this, streakDays);
        streakRow.addView(flame, Ui.lp(this, 44, 50));
        LinearLayout streakCopy = Ui.column(this);
        streakCopy.setPadding(Ui.dp(this, 12), 0, 0, 0);
        streakCopy.addView(Ui.label(this, "СЕРИЯ ДНЕЙ", Ui.MUTED));
        Ui.gap(this, streakCopy, 5);
        streakCopy.addView(Ui.text(this, streakDays + " " + dayWord(streakDays) + " подряд", 18, streakColor(streakDays), true));
        streakRow.addView(streakCopy, new LinearLayout.LayoutParams(0, -2, 1));
        streakRow.addView(Ui.text(this, streakDays >= 30 ? "Легенда" : streakDays >= 14 ? "В огне" : streakDays >= 7 ? "Отличный темп" : "Продолжай", 10.5f, Ui.MUTED, false));
        streakCard.addView(streakRow);
        Ui.gap(this, streakCard, 6);
        streakCard.addView(Ui.text(this, "Заходи каждый день, чтобы сохранить серию. Новый день засчитывается по местному времени устройства.", 10.5f, Ui.MUTED, false));
        c.addView(streakCard);
        Ui.gap(this, c, 20);

        // путь обучения
        LinearLayout section = Ui.row(this);
        section.addView(Ui.label(this, "ТВОЙ ПУТЬ", Ui.MUTED), new LinearLayout.LayoutParams(0, -2, 1));
        TextView all = Ui.text(this, "Все уроки", 12, Ui.GREEN, true);
        section.addView(all);
        Ui.onClick(all, this::showLessons);
        c.addView(section);
        Ui.gap(this, c, 12);
        String[][] homeLessons = LessonCatalog.all();
        for (int i = 0; i < Math.min(4, homeLessons.length); i++)
            addLessonRow(c, String.format(Locale.US, "%02d", i + 1), homeLessons[i][1], homeLessons[i][2], prefs.getBoolean("lesson_done_" + i, false), i);
        Ui.gap(this, c, 8);
        addBottomNav(0);
        showPageWithStagger(s, c);
    }

    private void addLessonRow(LinearLayout parent, String num, String title, String sub, boolean done, int idx) {
        LinearLayout item = Ui.row(this);
        item.setMinimumHeight(Ui.dp(this, 74));
        item.setBackground(Ui.shape(this, done ? Ui.GREEN_BG : Ui.PANEL, 17, done ? Ui.GREEN_BR : Ui.BORDER, 1f));
        Ui.pad(this, item, 12, 11, 12, 11);
        TextView n = Ui.text(this, num, 13, done ? Ui.GREEN : Ui.MUTED, true);
        n.setGravity(Gravity.CENTER);
        n.setBackground(Ui.shape(this, done ? Color.rgb(27, 56, 42) : Ui.PANEL_2, 13, done ? Ui.GREEN_BR : Ui.BORDER, 1f));
        item.addView(n, Ui.lp(this, 42, 42));
        LinearLayout copy = Ui.column(this);
        copy.setPadding(Ui.dp(this, 12), Ui.dp(this, 2), Ui.dp(this, 4), Ui.dp(this, 2));
        TextView titleView = Ui.text(this, title, 14, Ui.TEXT, true);
        titleView.setMaxLines(2);
        titleView.setLineSpacing(Ui.dp(this, 2), 1f);
        copy.addView(titleView);
        Ui.gap(this, copy, 5);
        TextView subView = Ui.text(this, sub, 11, Ui.MUTED, false);
        subView.setMaxLines(3);
        subView.setLineSpacing(Ui.dp(this, 2), 1f);
        copy.addView(subView);
        item.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
        IconView status = new IconView(this, done ? "check" : "next", done ? Ui.GREEN : Ui.MUTED);
        item.addView(status, Ui.lp(this, 24, 40));
        LinearLayout.LayoutParams p = Ui.lp(this, -1, -2);
        p.bottomMargin = Ui.dp(this, 9);
        parent.addView(item, p);
        Ui.onClick(item, () -> showLessonDetail(idx));
    }

    // ---- практика: выбор рынка, загрузка, живой график -------------------------

    private boolean dataMatchesSelection() {
        return pivot >= 0 && !candles.isEmpty()
                && loadedSymbol.equals(symbol)
                && loadedInterval.equals(interval)
                && loadedBinary == binaryMode;
    }

    private int indexOfPair() {
        for (int i = 0; i < PAIRS.length; i++) if (PAIRS[i].equals(symbol)) return i;
        return 0;
    }

    private int indexOfInterval() {
        for (int i = 0; i < INTERVALS.length; i++) if (INTERVALS[i].equals(interval)) return i;
        return 2;
    }

    private String tfLabel(String i) {
        for (int k = 0; k < INTERVALS.length; k++) if (INTERVALS[k].equals(i)) return TF_LABELS[k];
        return i;
    }

    private void showPractice() {
        page = 1;
        beginPage("Историческая практика", true);
        ScrollView s = Ui.scroll(this, root);
        LinearLayout c = Ui.content(this, s, 16);

        Ui.addButton(this, c, "Открыть сделку", true, () -> {
            if (loading) { toast("Дождись загрузки свечей"); return; }
            if (!dataMatchesSelection()) { toast("Сначала дождись загрузки графика"); return; }
            if (binaryMode) showBinarySetup();
            else showSetup();
        });
        Ui.gap(this, c, 12);

        // — выбор рынка: чипы вместо глючных спиннеров
        LinearLayout marketCard = Ui.card(this);
        LinearLayout marketHead = Ui.row(this);
        marketHead.addView(Ui.label(this, "РЫНОК", Ui.MUTED), new LinearLayout.LayoutParams(0, -2, 1));
        marketHead.addView(Ui.text(this, "свечи Bybit · реальная история", 9.5f, Ui.MUTED, false));
        marketCard.addView(marketHead);
        Ui.gap(this, marketCard, 11);
        pairChips = new Ui.ChipRow(this, TICKERS, indexOfPair(), Ui.GREEN, idx -> {
            symbol = PAIRS[idx];
            updatePracticeHeader();
            requestScenario();
        });
        marketCard.addView(pairChips.scroll, Ui.lp(this, -1, 40));
        Ui.gap(this, marketCard, 10);
        if (!binaryMode) {
            int[] tfColors = new int[TF_LABELS.length];
            java.util.Arrays.fill(tfColors, Ui.GREEN);
            Ui.Segmented tf = new Ui.Segmented(this, TF_LABELS, tfColors, indexOfInterval());
            tf.setCallback(idx -> {
                interval = INTERVALS[idx];
                updatePracticeHeader();
                requestScenario();
            });
            marketCard.addView(tf, Ui.lp(this, -1, 52));
        } else {
            TextView pill = Ui.text(this, "Бинарный режим · минутные свечи 1m", 11, Ui.TEXT_DIM, true);
            pill.setGravity(Gravity.CENTER);
            pill.setBackground(Ui.shape(this, Ui.PANEL_2, 12, Ui.BORDER, 1f));
            marketCard.addView(pill, Ui.lp(this, -1, 36));
        }
        Ui.gap(this, marketCard, 12);
        practiceStatus = Ui.text(this, "Выбери пару и таймфрейм.", 12, Ui.MUTED, false);
        practiceStatus.setLineSpacing(Ui.dp(this, 3), 1.05f);
        marketCard.addView(practiceStatus);
        Ui.gap(this, marketCard, 12);
        Ui.addButton(this, marketCard, loading ? "Загружаем…" : "Новая случайная ситуация", false, () -> {
            if (!loading) requestScenario();
        });
        c.addView(marketCard);
        Ui.gap(this, c, 14);

        // — тип практики
        LinearLayout modeCard = Ui.card(this);
        modeCard.addView(Ui.label(this, "ТИП ПРАКТИКИ", Ui.MUTED));
        Ui.gap(this, modeCard, 11);
        Ui.Segmented modeSeg = new Ui.Segmented(this,
                new String[]{"Обычная сделка", "Бинарная"},
                new int[]{Ui.PANEL_3, Ui.BLUE}, binaryMode ? 1 : 0);
        modeSeg.setCallback(idx -> {
            boolean wantBinary = idx == 1;
            if (wantBinary != binaryMode) {
                binaryMode = wantBinary;
                showPractice();
            }
        });
        modeCard.addView(modeSeg, Ui.lp(this, -1, 52));
        Ui.gap(this, modeCard, 11);
        modeCard.addView(Ui.text(this, binaryMode
                ? "Выбери направление и срок экспирации — от 1 минуты до 24 часов. Итог по закрытию реальной минутной свечи."
                : "LONG или SHORT с виртуальной маржой, плечом, TP и SL. Вход — по открытию следующей свечи.",
                11, Ui.MUTED, false));
        c.addView(modeCard);
        Ui.gap(this, c, 14);

        // — график
        LinearLayout chartCard = Ui.card(this);
        LinearLayout chartTop = Ui.row(this);
        practiceHeaderLabel = Ui.text(this, symbol + " · " + (binaryMode ? "1m" : tfLabel(interval)), 14, Ui.TEXT, true);
        chartTop.addView(practiceHeaderLabel, new LinearLayout.LayoutParams(0, -2, 1));
        TextView src = Ui.text(this, "BYBIT · ИСТОРИЯ", 8.5f, Ui.GREEN, true);
        src.setLetterSpacing(0.1f);
        src.setGravity(Gravity.CENTER);
        src.setBackground(Ui.shape(this, Ui.GREEN_BG, 8, Ui.GREEN_BR, 1f));
        Ui.pad(this, src, 8, 4, 8, 4);
        chartTop.addView(src, Ui.lp(this, -2, 22));
        chartCard.addView(chartTop);
        Ui.gap(this, chartCard, 8);
        LinearLayout priceRow = Ui.row(this);
        practicePrice = Ui.text(this, "—", 24, Ui.GREEN, true);
        priceRow.addView(practicePrice, new LinearLayout.LayoutParams(0, -2, 1));
        practiceTrend = Ui.text(this, "", 10.5f, Ui.MUTED, true);
        practiceTrend.setGravity(Gravity.CENTER);
        practiceTrend.setBackground(Ui.shape(this, Ui.PANEL_2, 9, Ui.BORDER, 1f));
        Ui.pad(this, practiceTrend, 9, 5, 9, 5);
        priceRow.addView(practiceTrend, Ui.lp(this, -2, 26));
        chartCard.addView(priceRow);
        Ui.gap(this, chartCard, 9);
        practiceChart = new CandleChartView(this);
        practiceChart.setEmptyLabel("Загрузи исторический момент");
        chartCard.addView(practiceChart, Ui.lp(this, -1, 300));
        Ui.gap(this, chartCard, 9);
        addChartZoomControls(chartCard, () -> practiceChart);
        Ui.gap(this, chartCard, 8);
        chartCard.addView(Ui.text(this, "Проведи пальцем по графику — увидишь OHLC любой свечи. Масштаб — щипком или кнопками.", 10, Ui.MUTED, false));
        c.addView(chartCard);
        Ui.gap(this, c, 14);

        // — индикаторы
        LinearLayout indicators = Ui.card(this);
        indicators.addView(Ui.label(this, "СИГНАЛЫ ИНДИКАТОРОВ", Ui.GREEN));
        Ui.gap(this, indicators, 10);
        indicatorBox = Ui.column(this);
        indicators.addView(indicatorBox);
        c.addView(indicators);
        Ui.gap(this, c, 14);

        // — рыночный срез за 24 часа
        LinearLayout details = Ui.card(this);
        details.addView(Ui.label(this, "РЫНОЧНЫЙ СРЕЗ · 24Ч", Ui.GREEN));
        Ui.gap(this, details, 10);
        marketStatsBox = Ui.column(this);
        details.addView(marketStatsBox);
        c.addView(details);
        Ui.gap(this, c, 14);

        LinearLayout info = Ui.card(this);
        info.addView(Ui.label(this, "КАК ЭТО РАБОТАЕТ", Ui.MUTED));
        Ui.gap(this, info, 8);
        info.addView(Ui.text(this, "Точка решения уже закрыта. Вход моделируется по открытию следующей свечи — приложение не подсматривает в будущее при выборе направления.", 11.5f, Ui.MUTED, false));
        c.addView(info);
        Ui.gap(this, c, 16);

        Ui.gap(this, c, 12);
        addPracticeFeed(c);
        addBottomNav(1);

        // — состояние данных
        if (loading && !(symbol + interval + binaryMode).equals(loadingKey)) {
            requestScenario();
        } else if (loading) {
            practiceChart.setLoading(true);
            if (feedChart != null) feedChart.setLoading(true);
            practiceStatus.setText(loadingText());
            updatePracticeHeader();
            fillIndicatorCard();
            fillMarketStatsCard();
        } else if (dataMatchesSelection()) {
            updatePracticeUi();
        } else {
            requestScenario();
        }
        showPageWithStagger(s, c);
    }

    private String loadingText() {
        return binaryMode
                ? "Загружаем минутную историю " + ticker(symbol) + " с Bybit…"
                : "Загружаем " + ticker(symbol) + " · " + tfLabel(interval) + " с Bybit…";
    }

    private String ticker(String pair) {
        for (int i = 0; i < PAIRS.length; i++) if (PAIRS[i].equals(pair)) return TICKERS[i];
        return pair;
    }

    /**
     * Единственная точка загрузки сценария. Любая смена пары, таймфрейма или
     * режима мгновенно запускает новую загрузку ТЕКУЩЕЙ пары; ответы устаревших
     * запросов отбрасываются по loadSeq, поэтому график никогда не «перескакивает»
     * на другую монету и всегда соответствует выбранному таймфрейму.
     */
    private void requestScenario() {
        loadSeq++;
        final int seq = loadSeq;
        final String reqSymbol = symbol, reqInterval = interval;
        final boolean reqBinary = binaryMode;
        loading = true;
        loadingKey = symbol + interval + binaryMode;
        loadError = null;
        if (practiceStatus != null) practiceStatus.setText(loadingText());
        updatePracticeHeader();
        if (practiceChart != null) { practiceChart.setLoading(true); practiceChart.setEmptyLabel(""); }
        if (feedChart != null) feedChart.setLoading(true);
        io.execute(() -> {
            try {
                List<MarketData.Candle> loaded = reqBinary
                        ? MarketData.loadBinaryHistory(reqSymbol)
                        : MarketData.load(reqSymbol, reqInterval);
                int min = 70;
                int max = reqBinary ? loaded.size() - 1442 : loaded.size() - 45;
                if (max < min) throw new Exception("Недостаточно будущих свечей для случайного момента");
                String historyKey = "recent_scenarios_" + reqSymbol + "_" + reqInterval + "_" + (reqBinary ? "binary" : "classic");
                JSONArray recent = new JSONArray(prefs.getString(historyKey, "[]"));
                HashSet<Long> recentTimes = new HashSet<>();
                for (int i = 0; i < recent.length(); i++) recentTimes.add(recent.optLong(i));
                List<Integer> candidates = new ArrayList<>();
                for (int i = min; i <= max; i++) if (!recentTimes.contains(loaded.get(i).time)) candidates.add(i);
                if (candidates.isEmpty()) {
                    recentTimes.clear();
                    for (int i = min; i <= max; i++) candidates.add(i);
                }
                Random random = new Random();
                final int selected = candidates.get(random.nextInt(candidates.size()));
                final long selectedTime = loaded.get(selected).time;
                main.post(() -> {
                    if (seq != loadSeq) return; // устаревший ответ — молча отбрасываем
                    loading = false;
                    if (!reqSymbol.equals(symbol) || !reqInterval.equals(interval) || reqBinary != binaryMode) {
                        if (!dataMatchesSelection()) requestScenario();
                        return;
                    }
                    candles = loaded;
                    pivot = selected;
                    loadedSymbol = reqSymbol;
                    loadedInterval = reqInterval;
                    loadedBinary = reqBinary;
                    JSONArray history = new JSONArray();
                    for (Long t : recentTimes) if (t != selectedTime) history.put(t);
                    history.put(selectedTime);
                    while (history.length() > 100) {
                        JSONArray trimmed = new JSONArray();
                        for (int k = history.length() - 100; k < history.length(); k++) trimmed.put(history.optLong(k));
                        history = trimmed;
                    }
                    prefs.edit().putString(historyKey, history.toString()).apply();
                    if (practiceStatus != null)
                        practiceStatus.setText("Загружено " + loaded.size() + " " + (reqBinary ? "минутных" : "исторических")
                                + " свечей · момент " + formatDate(loaded.get(pivot).time) + " · " + MarketData.source);
                    if (page == 1) updatePracticeUi();
                });
            } catch (Exception e) {
                final String message = safeMessage(e);
                main.post(() -> {
                    if (seq != loadSeq) return;
                    loading = false;
                    loadError = message;
                    if (!reqSymbol.equals(symbol) || !reqInterval.equals(interval) || reqBinary != binaryMode) return;
                    if (practiceStatus != null)
                        practiceStatus.setText("Не удалось загрузить историю: " + message + "\nПроверь интернет и нажми «Новая случайная ситуация».");
                    if (practiceChart != null) {
                        practiceChart.setLoading(false);
                        practiceChart.setEmptyLabel("Нет данных · попробуй ещё раз");
                    }
                    if (feedChart != null) {
                        feedChart.setLoading(false);
                        feedChart.setEmptyLabel("Нет данных");
                    }
                    fillIndicatorCard();
                    fillMarketStatsCard();
                });
            }
        });
    }

    private void updatePracticeHeader() {
        if (practiceHeaderLabel != null)
            practiceHeaderLabel.setText(symbol + " · " + (binaryMode ? "1m" : tfLabel(interval)));
        if (practicePrice != null && !loading && dataMatchesSelection())
            practicePrice.setText(fmtPrice(candles.get(pivot).close));
        else if (practicePrice != null && loading)
            practicePrice.setText("загрузка…");
    }

    private void updatePracticeUi() {
        if (!dataMatchesSelection()) return;
        int start = Math.max(0, pivot - 55);
        List<MarketData.Candle> window = candles.subList(start, pivot + 1);
        if (practiceChart != null) {
            practiceChart.setLoading(false);
            practiceChart.setCandles(window);
            practiceChart.setMarkers(Double.NaN, Double.NaN, Double.NaN);
        }
        if (feedChart != null) {
            feedChart.setLoading(false);
            feedChart.setCandles(window);
            feedChart.setMarkers(Double.NaN, Double.NaN, Double.NaN);
        }
        updatePracticeHeader();
        fillIndicatorCard();
        fillMarketStatsCard();
        if (feedMeta != null)
            feedMeta.setText(ticker(symbol) + " · " + (binaryMode ? "1m" : tfLabel(interval)) + " · " + formatDate(candles.get(pivot).time) + " · ситуация до входа");
    }

    private void fillIndicatorCard() {
        if (indicatorBox == null) return;
        indicatorBox.removeAllViews();
        if (!dataMatchesSelection() || pivot < 30) {
            indicatorBox.addView(Ui.text(this, loading ? "Индикаторы появятся после загрузки свечей." : "Данные появятся после загрузки истории.", 11.5f, Ui.MUTED, false));
            if (practiceTrend != null) practiceTrend.setText("");
            return;
        }
        int from = Math.max(0, pivot - 59);
        double close = candles.get(pivot).close;
        double e20 = candles.get(from).close, e50 = e20;
        for (int i = from + 1; i <= pivot; i++) {
            double p = candles.get(i).close;
            e20 = p * (2.0 / 21.0) + e20 * (1 - 2.0 / 21.0);
            e50 = p * (2.0 / 51.0) + e50 * (1 - 2.0 / 51.0);
        }
        double g = 0, l = 0;
        for (int i = pivot - 13; i <= pivot; i++) {
            double d = candles.get(i).close - candles.get(i - 1).close;
            if (d > 0) g += d; else l -= d;
        }
        double rsi = l == 0 ? 100 : 100 - 100 / (1 + (g / 14.0) / (l / 14.0));
        double atr = 0;
        for (int i = pivot - 13; i <= pivot; i++) {
            MarketData.Candle q = candles.get(i), prev = candles.get(i - 1);
            atr += Math.max(q.high - q.low, Math.max(Math.abs(q.high - prev.close), Math.abs(q.low - prev.close)));
        }
        atr /= 14.0;
        double vol = 0;
        for (int i = Math.max(from, pivot - 20); i < pivot; i++) vol += candles.get(i).volume;
        double avg = vol / Math.max(1, Math.min(20, pivot - from));
        double vr = avg <= 0 ? 0 : candles.get(pivot).volume / avg;
        double sup = Double.MAX_VALUE, res = -Double.MAX_VALUE;
        for (int i = Math.max(from, pivot - 49); i <= pivot; i++) {
            sup = Math.min(sup, candles.get(i).low);
            res = Math.max(res, candles.get(i).high);
        }
        double e12 = candles.get(from).close, e26 = e12;
        double[] mline = new double[pivot - from + 1];
        for (int i = from; i <= pivot; i++) {
            if (i > from) {
                double p = candles.get(i).close;
                e12 = p * (2.0 / 13.0) + e12 * (1 - 2.0 / 13.0);
                e26 = p * (2.0 / 27.0) + e26 * (1 - 2.0 / 27.0);
            }
            mline[i - from] = e12 - e26;
        }
        double signal = mline[0];
        for (int i = 1; i < mline.length; i++) signal = mline[i] * (2.0 / 10.0) + signal * (1 - 2.0 / 10.0);
        double macdHist = mline[mline.length - 1] - signal;
        boolean up = e20 > e50 && close > e20;
        boolean down = e20 < e50 && close < e20;
        String trend = up ? "Восходящий" : (down ? "Нисходящий" : "Боковой");
        int trendColor = up ? Ui.GREEN : (down ? Ui.RED : Ui.MUTED);
        if (practiceTrend != null) {
            practiceTrend.setText(trend);
            practiceTrend.setTextColor(trendColor);
            practiceTrend.setBackground(Ui.shape(this, up ? Ui.GREEN_BG : (down ? Ui.RED_BG : Ui.PANEL_2), 9, up ? Ui.GREEN_BR : (down ? Ui.RED_BR : Ui.BORDER), 1f));
        }
        Ui.statRow(this, indicatorBox, "Тренд", trend, trendColor);
        Ui.statRow(this, indicatorBox, "EMA 20 / EMA 50", fmtPrice(e20) + " / " + fmtPrice(e50), Ui.TEXT);
        Ui.statRow(this, indicatorBox, "RSI 14", plainFmt.format(rsi), rsi >= 70 ? Ui.RED : (rsi <= 30 ? Ui.GREEN : Ui.TEXT));
        Ui.statRow(this, indicatorBox, "ATR 14", fmtPrice(atr) + " (" + plainFmt.format(atr / close * 100) + "%)", Ui.TEXT);
        Ui.statRow(this, indicatorBox, "MACD 12/26/9", (macdHist >= 0 ? "+" : "") + plainFmt.format(macdHist), macdHist >= 0 ? Ui.GREEN : Ui.RED);
        Ui.statRow(this, indicatorBox, "Объём", plainFmt.format(vr) + "× среднего (20)", Ui.TEXT);
        Ui.statRow(this, indicatorBox, "Поддержка / сопротивление", fmtPrice(sup) + " / " + fmtPrice(res), Ui.TEXT);
        Ui.gap(this, indicatorBox, 6);
        indicatorBox.addView(Ui.text(this, "Это контекст рынка, а не гарантия направления.", 10, Ui.MUTED, false));
    }

    private void fillMarketStatsCard() {
        if (marketStatsBox == null) return;
        marketStatsBox.removeAllViews();
        if (!dataMatchesSelection() || pivot < 30) {
            marketStatsBox.addView(Ui.text(this, loading ? "Рыночный срез появится после загрузки." : "Данные появятся после загрузки истории.", 11.5f, Ui.MUTED, false));
            return;
        }
        MarketData.Candle last = candles.get(pivot);
        long windowMs = 86400000L;
        int from = pivot;
        while (from > 0 && last.time - candles.get(from - 1).time < windowMs) from--;
        double high = -Double.MAX_VALUE, low = Double.MAX_VALUE, volume = 0;
        for (int i = from; i <= pivot; i++) {
            MarketData.Candle q = candles.get(i);
            high = Math.max(high, q.high);
            low = Math.min(low, q.low);
            volume += q.volume;
        }
        double change = (last.close - candles.get(from).open) / candles.get(from).open * 100.0;
        int emaFrom = Math.max(0, pivot - 199);
        double e20 = candles.get(emaFrom).close, e50 = e20;
        for (int i = emaFrom + 1; i <= pivot; i++) {
            double close = candles.get(i).close;
            e20 = close * (2.0 / 21.0) + e20 * (1 - 2.0 / 21.0);
            e50 = close * (2.0 / 51.0) + e50 * (1 - 2.0 / 51.0);
        }
        double tr = 0;
        int atrCount = Math.min(14, pivot);
        for (int i = pivot - atrCount + 1; i <= pivot; i++) {
            MarketData.Candle q = candles.get(i), prev = candles.get(i - 1);
            tr += Math.max(q.high - q.low, Math.max(Math.abs(q.high - prev.close), Math.abs(q.low - prev.close)));
        }
        double atr = atrCount > 0 ? tr / atrCount : 0;
        double avgVol = 0;
        int volFrom = Math.max(0, pivot - 20);
        for (int i = volFrom; i < pivot; i++) avgVol += candles.get(i).volume;
        avgVol /= Math.max(1, pivot - volFrom);
        double relVol = avgVol > 0 ? last.volume / avgVol : 0;
        Ui.statRow(this, marketStatsBox, "Цена закрытия", fmtPrice(last.close), Ui.TEXT);
        Ui.statRow(this, marketStatsBox, "Изменение за 24ч", (change >= 0 ? "+" : "") + plainFmt.format(change) + "%", change >= 0 ? Ui.GREEN : Ui.RED);
        Ui.statRow(this, marketStatsBox, "Диапазон 24ч", fmtPrice(low) + " — " + fmtPrice(high), Ui.TEXT);
        Ui.statRow(this, marketStatsBox, "Объём 24ч", plainFmt.format(volume), Ui.TEXT);
        Ui.statRow(this, marketStatsBox, "EMA 20 / EMA 50", fmtPrice(e20) + " / " + fmtPrice(e50), Ui.TEXT);
        Ui.statRow(this, marketStatsBox, "ATR 14", fmtPrice(atr) + " (" + plainFmt.format(last.close > 0 ? atr / last.close * 100 : 0) + "%)", Ui.TEXT);
        Ui.statRow(this, marketStatsBox, "Объём последней свечи", plainFmt.format(relVol) + "× среднего", relVol >= 1.5 ? Ui.GOLD : Ui.TEXT);
        Ui.gap(this, marketStatsBox, 4);
        marketStatsBox.addView(Ui.text(this, "Окно — последние 24 часа до точки решения. Источник: закрытые свечи Bybit.", 10, Ui.MUTED, false));
    }

    private void addChartZoomControls(LinearLayout parent, final java.util.function.Supplier<CandleChartView> chart) {
        LinearLayout controls = Ui.row(this);
        controls.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        TextView out = Ui.ghostButton(this, "−", Ui.TEXT), reset = Ui.ghostButton(this, "Сбросить", Ui.MUTED), in = Ui.ghostButton(this, "+", Ui.TEXT);
        out.setTextSize(18);
        in.setTextSize(18);
        out.setMinHeight(Ui.dp(this, 34));
        reset.setMinHeight(Ui.dp(this, 34));
        in.setMinHeight(Ui.dp(this, 34));
        controls.addView(out, Ui.lp(this, 42, 34));
        LinearLayout.LayoutParams rp = Ui.lp(this, 92, 34);
        rp.leftMargin = Ui.dp(this, 6);
        controls.addView(reset, rp);
        LinearLayout.LayoutParams ip = Ui.lp(this, 42, 34);
        ip.leftMargin = Ui.dp(this, 6);
        controls.addView(in, ip);
        Ui.onClick(out, () -> { CandleChartView v = chart.get(); if (v != null) v.zoomBy(0.8f); });
        Ui.onClick(in, () -> { CandleChartView v = chart.get(); if (v != null) v.zoomBy(1.25f); });
        Ui.onClick(reset, () -> { CandleChartView v = chart.get(); if (v != null) v.resetView(); });
        parent.addView(controls, Ui.lp(this, -1, 34));
    }

    // — лента ситуаций
    private void addPracticeFeed(LinearLayout parent) {
        Ui.gap(this, parent, 4);
        LinearLayout feed = Ui.card(this);
        LinearLayout title = Ui.row(this);
        title.addView(Ui.text(this, "Лента сделок", 17, Ui.TEXT, true), new LinearLayout.LayoutParams(0, -2, 1));
        int skipped = prefs.getInt("feed_skipped", 0), opened = prefs.getInt("feed_opened", 0);
        title.addView(Ui.text(this, "Пропущено " + skipped + " · Открыто " + opened, 10, Ui.MUTED, false));
        feed.addView(title);
        Ui.gap(this, feed, 6);
        feed.addView(Ui.text(this, "Разбирай ситуации по одной: сначала оцени график, потом решай — пропустить или открыть виртуальную сделку.", 11, Ui.MUTED, false));
        Ui.gap(this, feed, 11);
        feedMeta = Ui.text(this, "Загружаем историческую ситуацию…", 10, Ui.MUTED, false);
        feed.addView(feedMeta);
        Ui.gap(this, feed, 9);
        feedChart = new CandleChartView(this);
        feedChart.setEmptyLabel("График появится после загрузки");
        feed.addView(feedChart, Ui.lp(this, -1, 210));
        Ui.gap(this, feed, 9);
        addChartZoomControls(feed, () -> feedChart);
        Ui.gap(this, feed, 9);
        LinearLayout swipeZone = Ui.row(this);
        swipeZone.setGravity(Gravity.CENTER);
        swipeZone.setBackground(Ui.shape(this, Ui.PANEL_2, 13, Ui.BORDER, 1f));
        Ui.pad(this, swipeZone, 10, 10, 10, 10);
        TextView left = Ui.text(this, "←  Пропустить", 12, Ui.MUTED, true);
        left.setGravity(Gravity.CENTER);
        TextView right = Ui.text(this, "Открыть сделку  →", 12, Ui.GREEN, true);
        right.setGravity(Gravity.CENTER);
        swipeZone.addView(left, new LinearLayout.LayoutParams(0, Ui.dp(this, 38), 1));
        View sep = new View(this);
        sep.setBackgroundColor(Ui.BORDER);
        swipeZone.addView(sep, Ui.lp(this, 1, 26));
        swipeZone.addView(right, new LinearLayout.LayoutParams(0, Ui.dp(this, 38), 1));
        feed.addView(swipeZone);
        Ui.gap(this, feed, 7);
        TextView gestureHint = Ui.text(this, "Или свайпни зону выше в нужную сторону", 9.5f, Ui.MUTED, false);
        gestureHint.setGravity(Gravity.CENTER);
        feed.addView(gestureHint);
        final float[] downX = {0};
        swipeZone.setOnTouchListener((v, event) -> {
            if (event.getAction() == MotionEvent.ACTION_DOWN) { downX[0] = event.getX(); return true; }
            if (event.getAction() == MotionEvent.ACTION_UP) {
                float dx = event.getX() - downX[0];
                if (Math.abs(dx) > Ui.dp(this, 36)) {
                    if (dx < 0) skipFeedScenario();
                    else openFeedScenario();
                }
                return true;
            }
            return true;
        });
        Ui.gap(this, feed, 10);
        LinearLayout actions = Ui.row(this);
        TextView skip = Ui.button(this, "Пропустить", false), open = Ui.button(this, "Открыть сделку", true);
        actions.addView(skip, new LinearLayout.LayoutParams(0, Ui.dp(this, 46), 1));
        View sp = new View(this);
        actions.addView(sp, Ui.lp(this, 8, 1));
        actions.addView(open, new LinearLayout.LayoutParams(0, Ui.dp(this, 46), 1));
        feed.addView(actions);
        Ui.onClick(skip, this::skipFeedScenario);
        Ui.onClick(open, this::openFeedScenario);
        parent.addView(feed);
    }

    private void skipFeedScenario() {
        prefs.edit().putInt("feed_skipped", prefs.getInt("feed_skipped", 0) + 1).apply();
        if (feedMeta != null) feedMeta.setText("Пропущено — ищем другую ситуацию…");
        requestScenario();
    }

    private void openFeedScenario() {
        if (loading) { toast("Дождись загрузки свечей"); return; }
        if (!dataMatchesSelection()) { toast("Сначала дождись загрузки графика"); return; }
        prefs.edit().putInt("feed_opened", prefs.getInt("feed_opened", 0) + 1).apply();
        if (binaryMode) showBinarySetup();
        else showSetup();
    }

    // ---- настройка классической сделки -----------------------------------------

    private void showSetup() {
        if (binaryMode) { showBinarySetup(); return; }
        page = 2;
        beginPage("Настройка сделки", true);
        ScrollView s = Ui.scroll(this, root);
        LinearLayout c = Ui.content(this, s, 16);

        LinearLayout chartCard = Ui.card(this);
        LinearLayout head = Ui.row(this);
        head.addView(Ui.text(this, symbol + " · " + tfLabel(interval) + " · история", 13.5f, Ui.TEXT, true), new LinearLayout.LayoutParams(0, -2, 1));
        head.addView(Ui.text(this, "МОМЕНТ " + formatDate(candles.get(pivot).time), 9f, Ui.MUTED, true));
        chartCard.addView(head);
        Ui.gap(this, chartCard, 10);
        setupChart = new CandleChartView(this);
        setupChart.setCandles(candles.subList(Math.max(0, pivot - 42), pivot + 1));
        chartCard.addView(setupChart, Ui.lp(this, -1, 190));
        c.addView(chartCard);
        Ui.gap(this, c, 13);

        LinearLayout dirCard = Ui.card(this);
        dirCard.addView(Ui.label(this, "НАПРАВЛЕНИЕ ПОЗИЦИИ", Ui.MUTED));
        Ui.gap(this, dirCard, 11);
        Ui.Segmented dir = new Ui.Segmented(this,
                new String[]{"▲  LONG", "▼  SHORT"},
                new int[]{Ui.GREEN, Ui.RED}, isLong ? 0 : 1);
        dir.setCallback(idx -> { isLong = idx == 0; updateRiskPreview(); });
        dirCard.addView(dir, Ui.lp(this, -1, 52));
        c.addView(dirCard);
        Ui.gap(this, c, 13);

        LinearLayout params = Ui.card(this);
        params.addView(Ui.label(this, "ПАРАМЕТРЫ СДЕЛКИ", Ui.MUTED));
        Ui.gap(this, params, 12);
        params.addView(Ui.text(this, "Сумма маржи · USDT", 12.5f, Ui.TEXT, true));
        Ui.gap(this, params, 8);
        EditText marginInput = Ui.input(this, "100");
        params.addView(marginInput, Ui.lp(this, -1, 48));
        Ui.gap(this, params, 7);
        Ui.quickChips(this, params, new String[]{"50", "100", "250", "500", "МАКС"}, v -> {
            if ("МАКС".equals(v)) marginInput.setText(String.valueOf(Math.max(1, (int) balance)));
            else marginInput.setText(v);
        });
        Ui.gap(this, params, 13);
        params.addView(Ui.text(this, "Плечо", 12.5f, Ui.TEXT, true));
        Ui.gap(this, params, 8);
        Ui.ChipRow levChips = new Ui.ChipRow(this, new String[]{"1×", "2×", "3×", "5×", "10×", "20×", "50×"}, 3, Ui.GREEN, idx -> {
            leverage = Integer.parseInt(idx == 0 ? "1" : idx == 1 ? "2" : idx == 2 ? "3" : idx == 3 ? "5" : idx == 4 ? "10" : idx == 5 ? "20" : "50");
            updateRiskPreview();
        });
        params.addView(levChips.scroll, Ui.lp(this, -1, 40));
        Ui.gap(this, params, 13);
        LinearLayout two = Ui.row(this);
        LinearLayout tpCol = Ui.column(this), slCol = Ui.column(this);
        tpCol.addView(Ui.text(this, "Take Profit · %", 12.5f, Ui.TEXT, true));
        Ui.gap(this, tpCol, 8);
        EditText tpInput = Ui.input(this, "2.0");
        tpCol.addView(tpInput, Ui.lp(this, -1, 48));
        Ui.gap(this, tpCol, 6);
        TextView tpPrice = Ui.text(this, "", 10.5f, Ui.GREEN, false);
        tpCol.addView(tpPrice);
        slCol.addView(Ui.text(this, "Stop Loss · %", 12.5f, Ui.TEXT, true));
        Ui.gap(this, slCol, 8);
        EditText slInput = Ui.input(this, "1.0");
        slCol.addView(slInput, Ui.lp(this, -1, 48));
        Ui.gap(this, slCol, 6);
        TextView slPrice = Ui.text(this, "", 10.5f, Ui.RED, false);
        slCol.addView(slPrice);
        two.addView(tpCol, new LinearLayout.LayoutParams(0, -2, 1));
        View sp = new View(this);
        two.addView(sp, Ui.lp(this, 10, 1));
        two.addView(slCol, new LinearLayout.LayoutParams(0, -2, 1));
        params.addView(two);
        c.addView(params);
        Ui.gap(this, c, 13);

        LinearLayout preview = Ui.card(this);
        preview.addView(Ui.label(this, "ПРЕДВАРИТЕЛЬНЫЙ РАСЧЁТ", Ui.GREEN));
        Ui.gap(this, preview, 10);
        LinearLayout previewBox = Ui.column(this);
        preview.addView(previewBox);
        Ui.gap(this, preview, 9);
        preview.addView(Ui.text(this, "Результат считается по следующим реальным OHLC-свечам. Комиссии, funding и точная ликвидация не моделируются — это учебный P&L.", 10, Ui.MUTED, false));
        c.addView(preview);
        Ui.gap(this, c, 16);

        // локальные ссылки для превью
        final EditText marginRef = marginInput, tpRef = tpInput, slRef = slInput;
        final TextView tpPriceRef = tpPrice, slPriceRef = slPrice;
        final LinearLayout boxRef = previewBox;
        riskPreviewRefs = new EditText[]{marginRef, tpRef, slRef};
        riskPreviewLabels = new TextView[]{tpPriceRef, slPriceRef};
        riskPreviewBox = boxRef;
        setupChartRef = setupChart;
        TextWatcher w = Ui.watcher(this::updateRiskPreview);
        marginInput.addTextChangedListener(w);
        tpInput.addTextChangedListener(w);
        slInput.addTextChangedListener(w);
        updateRiskPreview();

        Ui.addButton(this, c, "Открыть сделку и раскрыть историю", true, () -> {
            try {
                double margin = Ui.parseNum(marginRef.getText().toString());
                double tp = Ui.parseNum(tpRef.getText().toString());
                double sl = Ui.parseNum(slRef.getText().toString());
                if (margin <= 0 || margin > balance) { toast("Маржа должна быть больше нуля и не превышать баланс"); return; }
                if (tp <= 0 || sl <= 0) { toast("TP и SL должны быть больше нуля"); return; }
                hideKeyboard();
                tradeResult = TradeSimulator.simulate(candles, pivot, isLong, margin, leverage, tp, sl);
                balance += tradeResult.pnl;
                trades++;
                if (tradeResult.pnl > 0) wins++;
                netPnl += tradeResult.pnl;
                xp += tradeResult.hitTp ? 150 : 100;
                recordTrade(isLong ? "LONG" : "SHORT", tradeResult.entry, tradeResult.exit, tradeResult.pnl,
                        tradeResult.pnl / margin * 100.0, tradeResult.reason, tradeResult.barsHeld, false, "CLASSIC", 0);
                persist();
                showResult(margin, leverage, tp, sl);
                stamp(isLong);
            } catch (Exception e) {
                toast("Проверь параметры: " + safeMessage(e));
            }
        });
        addBottomNav(1);
        showPageWithStagger(s, c);
    }

    // ссылки для живого пересчёта превью риска
    private EditText[] riskPreviewRefs;
    private TextView[] riskPreviewLabels;
    private LinearLayout riskPreviewBox;
    private CandleChartView setupChartRef;

    private void updateRiskPreview() {
        if (riskPreviewRefs == null || riskPreviewBox == null || pivot < 0 || pivot + 1 >= candles.size()) return;
        try {
            double margin = Ui.parseNum(riskPreviewRefs[0].getText().toString());
            double tp = Ui.parseNum(riskPreviewRefs[1].getText().toString());
            double sl = Ui.parseNum(riskPreviewRefs[2].getText().toString());
            double entry = candles.get(pivot + 1).open;
            double notional = margin * leverage;
            double win = notional * tp / 100.0, loss = notional * sl / 100.0;
            double tpPrice = isLong ? entry * (1 + tp / 100) : entry * (1 - tp / 100);
            double slPrice = isLong ? entry * (1 - sl / 100) : entry * (1 + sl / 100);
            riskPreviewLabels[0].setText("≈ " + fmtPrice(tpPrice));
            riskPreviewLabels[1].setText("≈ " + fmtPrice(slPrice));
            if (setupChartRef != null) setupChartRef.setMarkers(entry, tpPrice, slPrice);
            riskPreviewBox.removeAllViews();
            Ui.statRow(this, riskPreviewBox, "Цена входа (следующая свеча)", fmtPrice(entry), Ui.TEXT);
            Ui.statRow(this, riskPreviewBox, "Размер позиции", plainFmt.format(notional) + " USDT", Ui.TEXT);
            Ui.statRow(this, riskPreviewBox, "Take Profit", fmtPrice(tpPrice) + " · +" + plainFmt.format(win), Ui.GREEN);
            Ui.statRow(this, riskPreviewBox, "Stop Loss", fmtPrice(slPrice) + " · −" + plainFmt.format(loss), Ui.RED);
            Ui.statRow(this, riskPreviewBox, "Риск от баланса", plainFmt.format(balance > 0 ? loss / balance * 100 : 0) + "%", Ui.GOLD);
        } catch (Exception e) {
            riskPreviewBox.removeAllViews();
            riskPreviewBox.addView(Ui.text(this, "Введи корректные числовые параметры.", 11.5f, Ui.MUTED, false));
        }
    }

    // ---- настройка бинарной сделки ----------------------------------------------

    private void showBinarySetup() {
        page = 2;
        beginPage("Бинарная сделка", true);
        ScrollView s = Ui.scroll(this, root);
        LinearLayout c = Ui.content(this, s, 16);

        LinearLayout chartCard = Ui.card(this);
        chartCard.addView(Ui.text(this, symbol + " · 1m · история", 13.5f, Ui.TEXT, true));
        Ui.gap(this, chartCard, 4);
        chartCard.addView(Ui.text(this, "Историческая точка · " + formatDate(candles.get(pivot).time), 11, Ui.MUTED, false));
        Ui.gap(this, chartCard, 10);
        setupChart = new CandleChartView(this);
        setupChart.setCandles(candles.subList(Math.max(0, pivot - 48), pivot + 1));
        chartCard.addView(setupChart, Ui.lp(this, -1, 200));
        c.addView(chartCard);
        Ui.gap(this, c, 13);

        LinearLayout dirCard = Ui.card(this);
        dirCard.addView(Ui.label(this, "НАПРАВЛЕНИЕ", Ui.MUTED));
        Ui.gap(this, dirCard, 11);
        Ui.Segmented dir = new Ui.Segmented(this,
                new String[]{"▲  ВВЕРХ", "▼  ВНИЗ"},
                new int[]{Ui.GREEN, Ui.RED}, isLong ? 0 : 1);
        dir.setCallback(idx -> { isLong = idx == 0; updateBinaryPreview(); });
        dirCard.addView(dir, Ui.lp(this, -1, 52));
        c.addView(dirCard);
        Ui.gap(this, c, 13);

        LinearLayout params = Ui.card(this);
        params.addView(Ui.label(this, "ЭКСПИРАЦИЯ", Ui.MUTED));
        Ui.gap(this, params, 10);
        final int[] expiries = {1, 5, 15, 30, 60, 120, 240, 720, 1440};
        String[] expLabels = {"1м", "5м", "15м", "30м", "1ч", "2ч", "4ч", "12ч", "24ч"};
        int initial = 2;
        for (int i = 0; i < expiries.length; i++) if (expiries[i] == expiryMinutes) initial = i;
        Ui.ChipRow expiryChips = new Ui.ChipRow(this, expLabels, initial, Ui.GREEN, idx -> {
            expiryMinutes = expiries[idx];
            expiryInputRef.setText(String.valueOf(expiries[idx]));
            updateBinaryPreview();
        });
        params.addView(expiryChips.scroll, Ui.lp(this, -1, 40));
        Ui.gap(this, params, 11);
        params.addView(Ui.text(this, "Или введи своё время в минутах · от 1 до 1440", 11.5f, Ui.MUTED, false));
        Ui.gap(this, params, 7);
        EditText expiryInput = Ui.input(this, String.valueOf(expiryMinutes));
        expiryInput.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        expiryInput.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(4)});
        params.addView(expiryInput, Ui.lp(this, -1, 48));
        Ui.gap(this, params, 13);
        params.addView(Ui.label(this, "СТАВКА · USDT", Ui.MUTED));
        Ui.gap(this, params, 9);
        EditText stakeInput = Ui.input(this, "100");
        params.addView(stakeInput, Ui.lp(this, -1, 48));
        Ui.gap(this, params, 7);
        Ui.quickChips(this, params, new String[]{"50", "100", "250", "500", "МАКС"}, v -> {
            if ("МАКС".equals(v)) stakeInput.setText(String.valueOf(Math.max(1, (int) balance)));
            else stakeInput.setText(v);
        });
        c.addView(params);
        Ui.gap(this, c, 13);

        LinearLayout preview = Ui.card(this);
        preview.addView(Ui.label(this, "ПРЕДВАРИТЕЛЬНЫЕ УСЛОВИЯ", Ui.GREEN));
        Ui.gap(this, preview, 10);
        LinearLayout binBox = Ui.column(this);
        preview.addView(binBox);
        Ui.gap(this, preview, 9);
        preview.addView(Ui.text(this, "Расчёт по закрытым минутным свечам Bybit. Вход — открытие первой свечи после исторической точки. Выплата +80% — учебное условие, не котировка брокера.", 10, Ui.MUTED, false));
        c.addView(preview);
        Ui.gap(this, c, 16);

        expiryInputRef = expiryInput;
        binaryPreviewBox = binBox;
        stakeInputRef = stakeInput;
        setupBinaryChartRef = setupChart;
        expiryInput.addTextChangedListener(Ui.watcher(this::updateBinaryPreview));
        stakeInput.addTextChangedListener(Ui.watcher(this::updateBinaryPreview));
        updateBinaryPreview();

        Ui.addButton(this, c, "Открыть бинарную сделку", true, () -> {
            try {
                int minutes = Integer.parseInt(expiryInput.getText().toString().trim());
                double amount = Ui.parseNum(stakeInput.getText().toString());
                if (minutes < 1 || minutes > 1440) { toast("Укажи срок от 1 до 1440 минут"); return; }
                if (amount <= 0 || amount > balance) { toast("Ставка должна быть больше нуля и не превышать баланс"); return; }
                hideKeyboard();
                expiryMinutes = minutes;
                binaryResult = TradeSimulator.simulateBinary(candles, pivot, isLong, amount, minutes, BINARY_PAYOUT);
                balance += binaryResult.pnl;
                trades++;
                if (binaryResult.won) wins++;
                netPnl += binaryResult.pnl;
                stamp(isLong);
                xp += binaryResult.won ? 100 : 50;
                recordTrade(isLong ? "UP" : "DOWN", binaryResult.entry, binaryResult.exit, binaryResult.pnl,
                        binaryResult.stake == 0 ? 0 : binaryResult.pnl / binaryResult.stake * 100,
                        binaryResult.draw ? "ВОЗВРАТ · РАВНАЯ ЦЕНА" : (binaryResult.won ? "ВЕРНОЕ НАПРАВЛЕНИЕ" : "НЕВЕРНОЕ НАПРАВЛЕНИЕ"),
                        binaryResult.expiryMinutes, false, "BINARY", binaryResult.expiryMinutes);
                persist();
                showBinaryResult();
            } catch (NumberFormatException e) {
                toast("Введи длительность в минутах");
            } catch (Exception e) {
                toast("Не удалось рассчитать сделку: " + safeMessage(e));
            }
        });
        addBottomNav(1);
        showPageWithStagger(s, c);
    }

    private EditText expiryInputRef;
    private EditText stakeInputRef;
    private LinearLayout binaryPreviewBox;
    private CandleChartView setupBinaryChartRef;

    private int binaryExpiryIndex(int minutes) {
        if (pivot < 0 || pivot + 1 >= candles.size()) return -1;
        long target = candles.get(pivot + 1).time + minutes * 60000L;
        for (int i = pivot + 1; i < candles.size(); i++)
            if (candles.get(i).time + 60000L >= target) return i;
        return -1;
    }

    private void updateBinaryPreview() {
        if (binaryPreviewBox == null || pivot < 0 || pivot + 1 >= candles.size()) return;
        try {
            int minutes = Integer.parseInt(expiryInputRef.getText().toString().trim());
            binaryPreviewBox.removeAllViews();
            if (minutes < 1 || minutes > 1440) {
                binaryPreviewBox.addView(Ui.text(this, "Допустимый срок: от 1 до 1440 минут.", 11.5f, Ui.MUTED, false));
                return;
            }
            int exitIndex = binaryExpiryIndex(minutes);
            if (exitIndex < 0) {
                binaryPreviewBox.addView(Ui.text(this, "Для этого срока не хватает будущих минутных свечей. Загрузи другой исторический момент.", 11.5f, Ui.MUTED, false));
                return;
            }
            MarketData.Candle entry = candles.get(pivot + 1), exit = candles.get(exitIndex);
            Ui.statRow(this, binaryPreviewBox, "Направление", isLong ? "ВВЕРХ ▲" : "ВНИЗ ▼", isLong ? Ui.GREEN : Ui.RED);
            Ui.statRow(this, binaryPreviewBox, "Цена входа", fmtPrice(entry.open), Ui.TEXT);
            Ui.statRow(this, binaryPreviewBox, "Время входа", formatDate(entry.time), Ui.TEXT);
            Ui.statRow(this, binaryPreviewBox, "Экспирация", formatDate(exit.time + 60000L), Ui.TEXT);
            Ui.statRow(this, binaryPreviewBox, "Выигрыш / проигрыш", "+80% / −100%", Ui.GOLD);
            if (setupBinaryChartRef != null)
                setupBinaryChartRef.setBinaryMarkers(entry.open, exit.close);
        } catch (Exception e) {
            binaryPreviewBox.removeAllViews();
            binaryPreviewBox.addView(Ui.text(this, "Введи целое число минут от 1 до 1440.", 11.5f, Ui.MUTED, false));
        }
    }

    // ---- результат: живое раскрытие сделки -------------------------------------

    private final class ResultViews {
        TextView status, pnl, roi, live, progress;
        LinearLayout details, learning, after, skipWrap;
        CandleChartView chart;
        Ui.SparklesView spark;
    }

    private void cancelReplay() {
        if (activeReplay != null) {
            replay.removeCallbacks(activeReplay);
            activeReplay = null;
        }
    }

    private interface StepAction { void run(int index); }

    private void startReveal(final int from, final int to, final long delayMs, final StepAction onStep, final Runnable onDone) {
        cancelReplay();
        final int[] cur = {from};
        final Runnable[] step = new Runnable[1];
        step[0] = () -> {
            cur[0]++;
            if (cur[0] > to) { activeReplay = null; onDone.run(); return; }
            onStep.run(cur[0]);
            activeReplay = step[0];
            replay.postDelayed(step[0], delayMs);
        };
        activeReplay = step[0];
        replay.postDelayed(step[0], 460);
    }

    private void showResult(double margin, int leverage, double tp, double sl) {
        page = 3;
        beginPage("Разбор сделки", true);
        ScrollView s = Ui.scroll(this, root);
        LinearLayout c = Ui.content(this, s, 16);
        final boolean win = tradeResult.pnl > 0;

        rv = new ResultViews();
        FrameLayout outcomeWrap = new FrameLayout(this);
        LinearLayout outcome = Ui.card(this, win ? Ui.GREEN_BG : Ui.RED_BG, win ? Ui.GREEN_BR : Ui.RED_BR);
        Ui.pad(this, outcome, 18, 18, 18, 18);
        rv.status = Ui.text(this, "ПОЗИЦИЯ ОТКРЫТА · " + (isLong ? "LONG" : "SHORT"), 11, Ui.GOLD, true);
        rv.status.setLetterSpacing(0.1f);
        outcome.addView(rv.status);
        Ui.gap(this, outcome, 9);
        rv.pnl = Ui.text(this, "0.00 USDT", 32, Ui.TEXT, true);
        outcome.addView(rv.pnl);
        Ui.gap(this, outcome, 5);
        rv.roi = Ui.text(this, "История раскрывается…", 12, Ui.MUTED, false);
        rv.roi.setAlpha(0f);
        outcome.addView(rv.roi);
        outcomeWrap.addView(outcome, new FrameLayout.LayoutParams(-1, -2));
        rv.spark = new Ui.SparklesView(this);
        outcomeWrap.addView(rv.spark, new FrameLayout.LayoutParams(-1, -1));
        c.addView(outcomeWrap);
        Ui.gap(this, c, 12);

        LinearLayout chartCard = Ui.card(this);
        LinearLayout top = Ui.row(this);
        top.addView(Ui.text(this, symbol + " · " + tfLabel(interval), 13.5f, Ui.TEXT, true), new LinearLayout.LayoutParams(0, -2, 1));
        TextView liveBadge = Ui.text(this, "ИСТОРИЯ РАСКРЫВАЕТСЯ", 8.5f, Ui.GOLD, true);
        liveBadge.setLetterSpacing(0.1f);
        liveBadge.setGravity(Gravity.CENTER);
        liveBadge.setBackground(Ui.shape(this, Color.rgb(48, 39, 20), 8, Color.rgb(110, 88, 40), 1f));
        Ui.pad(this, liveBadge, 8, 4, 8, 4);
        top.addView(liveBadge, Ui.lp(this, -2, 22));
        rv.progress = liveBadge;
        chartCard.addView(top);
        Ui.gap(this, chartCard, 10);
        resultChart = new CandleChartView(this);
        rv.chart = resultChart;
        chartCard.addView(resultChart, Ui.lp(this, -1, 260));
        Ui.gap(this, chartCard, 9);
        LinearLayout liveRow = Ui.row(this);
        rv.live = Ui.text(this, "Вход по цене " + fmtPrice(tradeResult.entry), 11.5f, Ui.TEXT_DIM, true);
        liveRow.addView(rv.live, new LinearLayout.LayoutParams(0, -2, 1));
        chartCard.addView(liveRow);
        c.addView(chartCard);
        Ui.gap(this, c, 12);

        // карточки, которые проявятся после раскрытия
        rv.details = Ui.card(this);
        rv.details.addView(Ui.label(this, "ДЕТАЛИ СДЕЛКИ", Ui.MUTED));
        Ui.gap(this, rv.details, 10);
        Ui.statRow(this, rv.details, "Цена входа", fmtPrice(tradeResult.entry), Ui.TEXT);
        Ui.statRow(this, rv.details, "Цена выхода", fmtPrice(tradeResult.exit), Ui.TEXT);
        Ui.statRow(this, rv.details, "Маржа / плечо", plainFmt.format(margin) + " USDT / " + leverage + "×", Ui.TEXT);
        Ui.statRow(this, rv.details, "Время в позиции", tradeResult.barsHeld + " свечей · " + tfLabel(interval), Ui.TEXT);
        Ui.statRow(this, rv.details, "Реализованный P&L", moneyFmt.format(tradeResult.pnl) + " USDT", win ? Ui.GREEN : Ui.RED);
        Ui.statRow(this, rv.details, "Баланс после сделки", plainFmt.format(balance) + " USDT", Ui.TEXT);
        if (tradeResult.ambiguous) {
            Ui.gap(this, rv.details, 8);
            rv.details.addView(Ui.text(this, "Обе границы попали внутрь одной OHLC-свечи. Для консервативного результата засчитан Stop Loss первым.", 10.5f, Ui.RED, false));
        }
        rv.details.setAlpha(0f);
        rv.details.setTranslationY(Ui.dp(this, 14));
        c.addView(rv.details);
        Ui.gap(this, c, 12);

        rv.learning = Ui.card(this);
        rv.learning.addView(Ui.label(this, "РАЗБОР СИТУАЦИИ", Ui.GREEN));
        Ui.gap(this, rv.learning, 8);
        String lessonText = tradeResult.hitTp
                ? "Цена достигла Take Profit раньше Stop Loss. Проверь, соответствовал ли размер позиции твоему плану риска."
                : ("STOP LOSS".equals(tradeResult.reason)
                    ? "Stop Loss был достигнут раньше Take Profit. Разбери, был ли риск на сделку заранее приемлемым. Не отодвигай стоп задним числом."
                    : "Горизонт симуляции закончился до TP или SL. Позиция закрыта по последней доступной цене истории. Такой результат не равен достижению цели.");
        rv.learning.addView(Ui.text(this, lessonText, 12, Ui.TEXT, false));
        Ui.gap(this, rv.learning, 8);
        rv.learning.addView(Ui.text(this, "Начислено +" + (tradeResult.hitTp ? 150 : 100) + " XP за завершённую тренировку. Виртуальный баланс обновлён.", 10.5f, Ui.MUTED, false));
        rv.learning.setAlpha(0f);
        rv.learning.setTranslationY(Ui.dp(this, 14));
        c.addView(rv.learning);

        // кнопки
        rv.skipWrap = Ui.column(this);
        rv.skipWrap.setAlpha(1f);
        Ui.gap(this, c, 14);
        c.addView(rv.skipWrap);
        Ui.addButton(this, rv.skipWrap, "Пропустить анимацию", false, () -> finishClassicReplay(true));
        rv.after = Ui.column(this);
        rv.after.setAlpha(0f);
        c.addView(rv.after);
        Ui.addButton(this, rv.after, "Следующая историческая ситуация", true, () -> {
            tradeResult = null;
            requestScenario();
            showPractice();
        });
        Ui.addButton(this, rv.after, "Посмотреть прогресс", false, this::showStats);
        addBottomNav(1);

        // — запуск раскрытия
        final int windowStart = Math.max(0, pivot - 48);
        final int exitIndex = Math.min(candles.size() - 1, tradeResult.exitIndex);
        List<MarketData.Candle> window = candles.subList(windowStart, exitIndex + 1);
        double tpp = isLong ? tradeResult.entry * (1 + tp / 100) : tradeResult.entry * (1 - tp / 100);
        double slp = isLong ? tradeResult.entry * (1 - sl / 100) : tradeResult.entry * (1 + sl / 100);
        resultChart.setCandles(window);
        resultChart.setMarkers(tradeResult.entry, tpp, slp);
        final int from = pivot - windowStart;
        final int to = exitIndex - windowStart;
        final double notional = margin * leverage;
        final long delay = Math.max(70, Math.min(170, 5600 / Math.max(1, to - from)));
        resultChart.revealUpTo(from + 1);
        startReveal(from, to, delay,
                idx -> {
                    resultChart.revealUpTo(idx);
                    MarketData.Candle cc = window.get(Math.min(idx, window.size() - 1));
                    double floatPnl = notional * (isLong ? (cc.close - tradeResult.entry) / tradeResult.entry : (tradeResult.entry - cc.close) / tradeResult.entry);
                    rv.live.setText("Свеча " + (idx - from) + " из " + (to - from) + " · цена " + fmtPrice(cc.close)
                            + " · плавающий P&L " + moneyFmt.format(floatPnl));
                    rv.live.setTextColor(floatPnl >= 0 ? Ui.GREEN : Ui.RED);
                    rv.progress.setText("СВЕЧА " + (idx - from) + " / " + (to - from));
                },
                () -> finishClassicReplay(false));
        showPageWithStagger(s, c);
    }

    private void finishClassicReplay(boolean instant) {
        cancelReplay();
        if (rv == null) return;
        final boolean win = tradeResult.pnl > 0;
        rv.chart.revealAll();
        rv.progress.setText("ИСТОРИЯ РАСКРЫТА");
        rv.progress.setTextColor(Ui.GREEN);
        rv.status.setText(tradeResult.reason);
        int statusColor = tradeResult.hitTp ? Ui.GREEN : ("STOP LOSS".equals(tradeResult.reason) ? Ui.RED : Ui.GOLD);
        rv.status.setTextColor(statusColor);
        rv.pnl.setTextColor(win ? Ui.GREEN : Ui.RED);
        Ui.countUp(rv.pnl, 0, tradeResult.pnl, instant ? 250 : 950, new DecimalFormat("+#,##0.00;-#,##0.00"));
        rv.roi.setText((tradeResult.roi >= 0 ? "+" : "") + plainFmt.format(tradeResult.roi) + "% к марже · " + (isLong ? "LONG" : "SHORT")
                + " · " + fmtPrice(tradeResult.entry) + " → " + fmtPrice(tradeResult.exit));
        rv.roi.animate().alpha(1f).setDuration(400).start();
        rv.details.animate().alpha(1f).translationY(0f).setDuration(instant ? 200 : 480).start();
        rv.learning.animate().alpha(1f).translationY(0f).setDuration(instant ? 200 : 480).setStartDelay(instant ? 60 : 140).start();
        rv.skipWrap.animate().alpha(0f).setDuration(200).withEndAction(() -> rv.skipWrap.setVisibility(View.GONE)).start();
        rv.after.setAlpha(0f);
        rv.after.animate().alpha(1f).setStartDelay(instant ? 120 : 520).setDuration(420).start();
        rv.status.setScaleX(0.6f);
        rv.status.setScaleY(0.6f);
        rv.status.animate().scaleX(1f).scaleY(1f).setDuration(430)
                .setInterpolator(new android.view.animation.OvershootInterpolator(2f)).start();
        if (win) rv.spark.burst(new int[]{Ui.GREEN, Color.rgb(140, 255, 200), Ui.GOLD, Color.rgb(255, 255, 255)});
    }

    private void showBinaryResult() {
        page = 3;
        beginPage("Результат бинарной сделки", true);
        ScrollView s = Ui.scroll(this, root);
        LinearLayout c = Ui.content(this, s, 16);
        final boolean positive = binaryResult.pnl > 0;

        rv = new ResultViews();
        FrameLayout outcomeWrap = new FrameLayout(this);
        LinearLayout outcome = Ui.card(this,
                binaryResult.draw ? Ui.PANEL : (positive ? Ui.GREEN_BG : Ui.RED_BG),
                binaryResult.draw ? Ui.BORDER : (positive ? Ui.GREEN_BR : Ui.RED_BR));
        Ui.pad(this, outcome, 18, 18, 18, 18);
        rv.status = Ui.text(this, "СТАВКА ПРИНЯТА · " + (isLong ? "ВВЕРХ" : "ВНИЗ"), 11, Ui.GOLD, true);
        rv.status.setLetterSpacing(0.1f);
        outcome.addView(rv.status);
        Ui.gap(this, outcome, 9);
        rv.pnl = Ui.text(this, "0.00 USDT", 32, Ui.TEXT, true);
        outcome.addView(rv.pnl);
        Ui.gap(this, outcome, 5);
        rv.roi = Ui.text(this, "Экспирация через " + binaryDurationLabel(binaryResult.expiryMinutes) + "…", 12, Ui.MUTED, false);
        rv.roi.setAlpha(0f);
        outcome.addView(rv.roi);
        outcomeWrap.addView(outcome, new FrameLayout.LayoutParams(-1, -2));
        rv.spark = new Ui.SparklesView(this);
        outcomeWrap.addView(rv.spark, new FrameLayout.LayoutParams(-1, -1));
        c.addView(outcomeWrap);
        Ui.gap(this, c, 12);

        LinearLayout chartCard = Ui.card(this);
        LinearLayout top = Ui.row(this);
        top.addView(Ui.text(this, symbol + " · минутная история до экспирации", 13, Ui.TEXT, true), new LinearLayout.LayoutParams(0, -2, 1));
        TextView liveBadge = Ui.text(this, "ИСТОРИЯ РАСКРЫВАЕТСЯ", 8.5f, Ui.GOLD, true);
        liveBadge.setLetterSpacing(0.1f);
        liveBadge.setGravity(Gravity.CENTER);
        liveBadge.setBackground(Ui.shape(this, Color.rgb(48, 39, 20), 8, Color.rgb(110, 88, 40), 1f));
        Ui.pad(this, liveBadge, 8, 4, 8, 4);
        top.addView(liveBadge, Ui.lp(this, -2, 22));
        rv.progress = liveBadge;
        chartCard.addView(top);
        Ui.gap(this, chartCard, 10);
        resultChart = new CandleChartView(this);
        rv.chart = resultChart;
        chartCard.addView(resultChart, Ui.lp(this, -1, 240));
        Ui.gap(this, chartCard, 9);
        rv.live = Ui.text(this, "Вход по цене " + fmtPrice(binaryResult.entry), 11.5f, Ui.TEXT_DIM, true);
        chartCard.addView(rv.live);
        c.addView(chartCard);
        Ui.gap(this, c, 12);

        rv.details = Ui.card(this);
        rv.details.addView(Ui.label(this, "ДЕТАЛИ СДЕЛКИ", Ui.MUTED));
        Ui.gap(this, rv.details, 10);
        Ui.statRow(this, rv.details, "Направление", isLong ? "ВВЕРХ ▲" : "ВНИЗ ▼", isLong ? Ui.GREEN : Ui.RED);
        Ui.statRow(this, rv.details, "Цена входа", fmtPrice(binaryResult.entry), Ui.TEXT);
        Ui.statRow(this, rv.details, "Цена экспирации", fmtPrice(binaryResult.exit), Ui.TEXT);
        Ui.statRow(this, rv.details, "Срок", binaryDurationLabel(binaryResult.expiryMinutes), Ui.TEXT);
        Ui.statRow(this, rv.details, "Ставка", plainFmt.format(binaryResult.stake) + " USDT", Ui.TEXT);
        Ui.statRow(this, rv.details, "Выплата", "+" + (int) (binaryResult.payoutRate * 100) + "% / −100%", Ui.GOLD);
        Ui.statRow(this, rv.details, "Реализованный P&L", moneyFmt.format(binaryResult.pnl) + " USDT", positive ? Ui.GREEN : Ui.RED);
        Ui.statRow(this, rv.details, "Баланс после сделки", plainFmt.format(balance) + " USDT", Ui.TEXT);
        rv.details.setAlpha(0f);
        rv.details.setTranslationY(Ui.dp(this, 14));
        c.addView(rv.details);
        Ui.gap(this, c, 12);

        rv.learning = Ui.card(this);
        rv.learning.addView(Ui.label(this, "КАК ПОЛУЧЕН РЕЗУЛЬТАТ", Ui.GREEN));
        Ui.gap(this, rv.learning, 8);
        rv.learning.addView(Ui.text(this, "Сравнили открытие первой минутной свечи после выбранной точки с закрытием свечи, достигшей заданного времени экспирации. Длительность: "
                + binaryDurationLabel(binaryResult.expiryMinutes) + ". Будущие свечи не использовались при выборе направления. Результат сохранён в календаре.", 12, Ui.TEXT, false));
        rv.learning.setAlpha(0f);
        rv.learning.setTranslationY(Ui.dp(this, 14));
        c.addView(rv.learning);

        rv.skipWrap = Ui.column(this);
        Ui.gap(this, c, 14);
        c.addView(rv.skipWrap);
        Ui.addButton(this, rv.skipWrap, "Пропустить анимацию", false, () -> finishBinaryReplay(true));
        rv.after = Ui.column(this);
        rv.after.setAlpha(0f);
        c.addView(rv.after);
        Ui.addButton(this, rv.after, "Следующая историческая ситуация", true, () -> {
            requestScenario();
            showPractice();
        });
        Ui.addButton(this, rv.after, "Вернуться в практику", false, this::showPractice);
        addBottomNav(1);

        final int windowStart = Math.max(0, pivot - 48);
        List<MarketData.Candle> window = candles.subList(windowStart, binaryResult.exitIndex + 1);
        resultChart.setCandles(window);
        resultChart.setBinaryMarkers(binaryResult.entry, binaryResult.exit);
        final int from = pivot - windowStart;
        final int to = binaryResult.exitIndex - windowStart;
        final long delay = Math.max(28, Math.min(120, 5600 / Math.max(1, to - from)));
        resultChart.revealUpTo(from + 1);
        startReveal(from, to, delay,
                idx -> {
                    resultChart.revealUpTo(idx);
                    MarketData.Candle cc = window.get(Math.min(idx, window.size() - 1));
                    double diff = (cc.close - binaryResult.entry) / binaryResult.entry * 100.0;
                    rv.live.setText("Минута " + (idx - from) + " из " + (to - from) + " · цена " + fmtPrice(cc.close)
                            + " · " + (diff >= 0 ? "+" : "") + plainFmt.format(diff) + "% к входу");
                    rv.live.setTextColor(diff >= 0 ? Ui.GREEN : Ui.RED);
                    rv.progress.setText("МИНУТА " + (idx - from) + " / " + (to - from));
                },
                () -> finishBinaryReplay(false));
        showPageWithStagger(s, c);
    }

    private void finishBinaryReplay(boolean instant) {
        cancelReplay();
        if (rv == null) return;
        boolean positive = binaryResult.pnl > 0;
        rv.chart.revealAll();
        rv.progress.setText("ЭКСПИРАЦИЯ ЗАВЕРШЕНА");
        rv.progress.setTextColor(binaryResult.draw ? Ui.MUTED : (positive ? Ui.GREEN : Ui.RED));
        rv.status.setText(binaryResult.draw ? "ВОЗВРАТ СТАВКИ" : (binaryResult.won ? "ВЕРНОЕ НАПРАВЛЕНИЕ" : "НЕВЕРНОЕ НАПРАВЛЕНИЕ"));
        rv.status.setTextColor(binaryResult.draw ? Ui.MUTED : (positive ? Ui.GREEN : Ui.RED));
        rv.pnl.setTextColor(binaryResult.draw ? Ui.TEXT : (positive ? Ui.GREEN : Ui.RED));
        Ui.countUp(rv.pnl, 0, binaryResult.pnl, instant ? 250 : 950, new DecimalFormat("+#,##0.00;-#,##0.00"));
        rv.roi.setText((isLong ? "Вверх" : "Вниз") + " · " + binaryDurationLabel(binaryResult.expiryMinutes)
                + " · Выплата " + (int) (binaryResult.payoutRate * 100) + "% · " + fmtPrice(binaryResult.entry) + " → " + fmtPrice(binaryResult.exit));
        rv.roi.animate().alpha(1f).setDuration(400).start();
        rv.details.animate().alpha(1f).translationY(0f).setDuration(instant ? 200 : 480).start();
        rv.learning.animate().alpha(1f).translationY(0f).setDuration(instant ? 200 : 480).setStartDelay(instant ? 60 : 140).start();
        rv.skipWrap.animate().alpha(0f).setDuration(200).withEndAction(() -> rv.skipWrap.setVisibility(View.GONE)).start();
        rv.after.setAlpha(0f);
        rv.after.animate().alpha(1f).setStartDelay(instant ? 120 : 520).setDuration(420).start();
        rv.status.setScaleX(0.6f);
        rv.status.setScaleY(0.6f);
        rv.status.animate().scaleX(1f).scaleY(1f).setDuration(430)
                .setInterpolator(new android.view.animation.OvershootInterpolator(2f)).start();
        if (binaryResult.won) rv.spark.burst(new int[]{Ui.GREEN, Color.rgb(140, 255, 200), Ui.GOLD, Color.rgb(255, 255, 255)});
    }

    // ---- прогресс ---------------------------------------------------------------

    private void showStats() {
        page = 4;
        beginPage("Твой прогресс", true);
        ScrollView s = Ui.scroll(this, root);
        LinearLayout c = Ui.content(this, s, 16);

        LinearLayout hero = Ui.card(this);
        hero.addView(Ui.label(this, "ТВОЯ СТАТИСТИКА", Ui.GREEN));
        Ui.gap(this, hero, 9);
        TextView xpView = Ui.text(this, "0 XP", 32, Ui.TEXT, true);
        hero.addView(xpView);
        Ui.countUp(xpView, Math.max(0, xp - 60), xp, 800, new DecimalFormat("#,##0") {
            @Override public StringBuffer format(double v, StringBuffer b, java.text.FieldPosition p) {
                return super.format(v, b, p).append(" XP");
            }
        });
        Ui.gap(this, hero, 5);
        hero.addView(Ui.text(this, "Опыт за исторические тренировки на реальных свечах", 12, Ui.MUTED, false));
        c.addView(hero);
        Ui.gap(this, c, 12);

        LinearLayout grid = Ui.row(this);
        addMetric(grid, "СДЕЛОК", String.valueOf(trades), Ui.TEXT);
        addMetric(grid, "WIN RATE", trades == 0 ? "—" : plainFmt.format((double) wins / trades * 100) + "%", Ui.TEXT);
        c.addView(grid);
        Ui.gap(this, c, 9);
        LinearLayout grid2 = Ui.row(this);
        addMetric(grid2, "ЧИСТЫЙ P&L", moneyFmt.format(netPnl) + " USDT", netPnl >= 0 ? Ui.GREEN : Ui.RED);
        addMetric(grid2, "БАЛАНС", plainFmt.format(balance) + " USDT", Ui.TEXT);
        c.addView(grid2);
        Ui.gap(this, c, 16);

        LinearLayout note = Ui.card(this);
        note.addView(Ui.label(this, "ЧЕСТНАЯ СТАТИСТИКА", Ui.GREEN));
        Ui.gap(this, note, 8);
        note.addView(Ui.text(this, "Все показатели собраны только из завершённых симуляций на исторических свечах Bybit. Положительный результат одной сделки не гарантирует будущую прибыль.", 12, Ui.MUTED, false));
        c.addView(note);
        Ui.gap(this, c, 16);
        Ui.addButton(this, c, "Вернуться к тренировке", true, this::showPractice);
        addBottomNav(2);
        showPageWithStagger(s, c);
    }

    private void addMetric(LinearLayout parent, String title, String value, int color) {
        LinearLayout m = Ui.card(this);
        m.addView(Ui.label(this, title, Ui.MUTED));
        Ui.gap(this, m, 9);
        m.addView(Ui.text(this, value, 19, color, true));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, Ui.dp(this, 96), 1);
        p.rightMargin = Ui.dp(this, 7);
        parent.addView(m, p);
    }

    // ---- уроки --------------------------------------------------------------------

    private void showLessons() {
        page = 5;
        beginPage("Карта обучения", true);
        ScrollView s = Ui.scroll(this, root);
        LinearLayout c = Ui.content(this, s, 16);
        String[][] lessons = LessonCatalog.all();
        int doneCount = 0;
        for (int i = 0; i < lessons.length; i++) if (prefs.getBoolean("lesson_done_" + i, false)) doneCount++;
        c.addView(Ui.text(this, "От первых свечей до уверенного риск-менеджмента — шаг за шагом. Пройдено " + doneCount + " из " + lessons.length + ".", 13, Ui.MUTED, false));
        Ui.gap(this, c, 16);
        for (int i = 0; i < lessons.length; i++) {
            boolean done = prefs.getBoolean("lesson_done_" + i, false);
            LinearLayout l = Ui.card(this, done ? Ui.GREEN_BG : Ui.PANEL, done ? Ui.GREEN_BR : Ui.BORDER);
            l.addView(Ui.text(this, String.format(Locale.US, "%02d · %s", i + 1, lessons[i][0]), 10, Ui.GREEN, true));
            Ui.gap(this, l, 8);
            l.addView(Ui.text(this, lessons[i][1], 17, Ui.TEXT, true));
            Ui.gap(this, l, 5);
            l.addView(Ui.text(this, lessons[i][2], 12, Ui.MUTED, false));
            Ui.gap(this, l, 13);
            Ui.addButton(this, l, done ? "Прочитано ✓ · Открыть снова" : "Открыть урок", true, null);
            final int idx = i;
            Ui.onClick(l, () -> showLessonDetail(idx));
            LinearLayout.LayoutParams p = Ui.lp(this, -1, -2);
            p.bottomMargin = Ui.dp(this, 10);
            c.addView(l, p);
        }
        addBottomNav(0);
        showPageWithStagger(s, c);
    }

    private void showLessonDetail(int index) {
        page = 7;
        String[][] data = LessonCatalog.all();
        index = Math.max(0, Math.min(index, data.length - 1));
        beginPage(data[index][1], true);
        ScrollView s = Ui.scroll(this, root);
        LinearLayout c = Ui.content(this, s, 16);
        LinearLayout cover = Ui.card(this, Color.rgb(20, 27, 36), Color.rgb(52, 70, 90));
        cover.addView(Ui.text(this, data[index][0], 10, Ui.GREEN, true));
        Ui.gap(this, cover, 9);
        TextView t = Ui.text(this, data[index][1], 22, Ui.TEXT, true);
        t.setLineSpacing(Ui.dp(this, 3), 1f);
        cover.addView(t);
        c.addView(cover);
        Ui.gap(this, c, 12);
        LinearLayout body = Ui.card(this);
        TextView paragraph = Ui.text(this, data[index][2], 13.5f, Ui.TEXT, false);
        paragraph.setLineSpacing(Ui.dp(this, 5), 1.15f);
        body.addView(paragraph);
        c.addView(body);
        Ui.gap(this, c, 12);
        LinearLayout note = Ui.card(this);
        note.addView(Ui.label(this, "ПРАКТИЧЕСКИЙ ВЫВОД", Ui.GREEN));
        Ui.gap(this, note, 8);
        note.addView(Ui.text(this, data[index].length > 3 ? data[index][3]
                : "Перед каждой сделкой определи сценарий, точку отмены и максимальный допустимый убыток. Не принимай решение только по одному индикатору.", 13, Ui.TEXT, false));
        c.addView(note);
        Ui.gap(this, c, 16);
        boolean done = prefs.getBoolean("lesson_done_" + index, false);
        final int fIndex = index;
        Ui.addButton(this, c, done ? "Урок пройден ✓" : "Завершить чтение · +25 XP", true, () -> {
            if (!prefs.getBoolean("lesson_done_" + fIndex, false)) {
                xp += 25;
                prefs.edit().putBoolean("lesson_done_" + fIndex, true).apply();
                persist();
            }
            showLessonDetail(fIndex);
        });
        if (index < data.length - 1)
            Ui.addButton(this, c, "Следующий урок", false, () -> showLessonDetail(fIndex + 1));
        else
            Ui.addButton(this, c, "Перейти к практике", false, this::showPractice);
        addBottomNav(0);
        showPageWithStagger(s, c);
    }

    // ---- календарь -------------------------------------------------------------------

    private void showCalendar() {
        page = 8;
        beginPage("Календарь сделок", true);
        ScrollView s = Ui.scroll(this, root);
        LinearLayout c = Ui.content(this, s, 16);
        Calendar cal = Calendar.getInstance();
        cal.add(Calendar.MONTH, calendarMonthOffset);
        final int year = cal.get(Calendar.YEAR), month = cal.get(Calendar.MONTH);

        LinearLayout nav = Ui.row(this);
        TextView prev = Ui.text(this, "‹", 26, Ui.TEXT, true);
        prev.setGravity(Gravity.CENTER);
        nav.addView(prev, Ui.lp(this, 40, 40));
        TextView title = Ui.text(this, new SimpleDateFormat("LLLL yyyy", new Locale("ru")).format(cal.getTime()), 17, Ui.TEXT, true);
        title.setGravity(Gravity.CENTER);
        nav.addView(title, new LinearLayout.LayoutParams(0, Ui.dp(this, 40), 1));
        TextView next = Ui.text(this, "›", 26, Ui.TEXT, true);
        next.setGravity(Gravity.CENTER);
        nav.addView(next, Ui.lp(this, 40, 40));
        c.addView(nav);
        Ui.onClick(prev, () -> { calendarMonthOffset--; showCalendar(); });
        Ui.onClick(next, () -> { calendarMonthOffset++; showCalendar(); });

        double total = 0;
        int cnt = 0, w = 0, l = 0;
        for (JSONObject t : tradeHistory) {
            Calendar d = Calendar.getInstance();
            d.setTimeInMillis(t.optLong("time"));
            if (d.get(Calendar.YEAR) == year && d.get(Calendar.MONTH) == month) {
                double p = t.optDouble("pnl");
                total += p;
                cnt++;
                if (p > 0) w++;
                else if (p < 0) l++;
            }
        }
        LinearLayout sum = Ui.card(this, total >= 0 ? Ui.GREEN_BG : Ui.RED_BG, total >= 0 ? Ui.GREEN_BR : Ui.RED_BR);
        sum.addView(Ui.label(this, "МЕСЯЧНЫЙ P&L", Ui.MUTED));
        Ui.gap(this, sum, 8);
        sum.addView(Ui.text(this, moneyFmt.format(total) + " USDT", 26, total >= 0 ? Ui.GREEN : Ui.RED, true));
        Ui.gap(this, sum, 5);
        sum.addView(Ui.text(this, cnt + " сделок · " + w + " прибыльных · " + l + " убыточных", 12, Ui.MUTED, false));
        c.addView(sum);
        Ui.gap(this, c, 12);

        LinearLayout weekdays = Ui.row(this);
        for (String x : new String[]{"Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс"}) {
            TextView v = Ui.text(this, x, 10, Ui.MUTED, true);
            v.setGravity(Gravity.CENTER);
            weekdays.addView(v, new LinearLayout.LayoutParams(0, Ui.dp(this, 26), 1));
        }
        c.addView(weekdays);
        Calendar first = new GregorianCalendar(year, month, 1);
        int days = first.getActualMaximum(Calendar.DAY_OF_MONTH);
        int offset = (first.get(Calendar.DAY_OF_WEEK) + 5) % 7;
        int rows = (offset + days + 6) / 7;
        for (int r = 0; r < rows; r++) {
            LinearLayout line = Ui.row(this);
            for (int col = 0; col < 7; col++) {
                int day = r * 7 + col - offset;
                LinearLayout cell = Ui.column(this);
                cell.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
                Ui.pad(this, cell, 2, 5, 2, 3);
                if (day >= 1 && day <= days) {
                    cell.addView(Ui.text(this, String.valueOf(day), 11, Ui.TEXT, true));
                    double pnl = 0;
                    int n = 0;
                    for (JSONObject t : tradeHistory) {
                        Calendar d = Calendar.getInstance();
                        d.setTimeInMillis(t.optLong("time"));
                        if (d.get(Calendar.YEAR) == year && d.get(Calendar.MONTH) == month && d.get(Calendar.DAY_OF_MONTH) == day) {
                            pnl += t.optDouble("pnl");
                            n++;
                        }
                    }
                    if (n > 0) {
                        Ui.gap(this, cell, 4);
                        TextView v = Ui.text(this, (pnl >= 0 ? "+" : "") + new DecimalFormat("0.#").format(pnl), 8, pnl >= 0 ? Ui.GREEN : Ui.RED, true);
                        v.setGravity(Gravity.CENTER);
                        cell.addView(v);
                        TextView q = Ui.text(this, n + " сд.", 8, Ui.MUTED, false);
                        q.setGravity(Gravity.CENTER);
                        cell.addView(q);
                        cell.setBackground(Ui.shape(this, pnl >= 0 ? Ui.GREEN_BG : Ui.RED_BG, 10, pnl >= 0 ? Ui.GREEN_BR : Ui.RED_BR, 1f));
                    } else {
                        cell.setBackground(Ui.shape(this, Ui.PANEL, 10, Ui.BORDER, 1f));
                    }
                } else {
                    cell.setBackground(Ui.shape(this, Color.rgb(10, 13, 19), 10, null, null));
                }
                line.addView(cell, new LinearLayout.LayoutParams(0, Ui.dp(this, 66), 1));
            }
            LinearLayout.LayoutParams rp = Ui.lp(this, -1, 66);
            rp.bottomMargin = Ui.dp(this, 4);
            c.addView(line, rp);
        }
        Ui.gap(this, c, 12);
        c.addView(Ui.label(this, "СДЕЛКИ ЗА МЕСЯЦ", Ui.MUTED));
        Ui.gap(this, c, 9);
        boolean any = false;
        for (int i = tradeHistory.size() - 1; i >= 0; i--) {
            JSONObject t = tradeHistory.get(i);
            Calendar d = Calendar.getInstance();
            d.setTimeInMillis(t.optLong("time"));
            if (d.get(Calendar.YEAR) == year && d.get(Calendar.MONTH) == month) {
                any = true;
                LinearLayout item = Ui.card(this);
                LinearLayout row = Ui.row(this);
                row.addView(Ui.text(this, t.optString("symbol") + " · " + t.optString("side"), 13, Ui.TEXT, true), new LinearLayout.LayoutParams(0, -2, 1));
                double p = t.optDouble("pnl");
                row.addView(Ui.text(this, moneyFmt.format(p) + " USDT", 13, p >= 0 ? Ui.GREEN : Ui.RED, true));
                item.addView(row);
                Ui.gap(this, item, 5);
                item.addView(Ui.text(this, new SimpleDateFormat("dd MMM · HH:mm", new Locale("ru")).format(new Date(t.optLong("time"))) + " · " + t.optString("reason"), 10, Ui.MUTED, false));
                LinearLayout.LayoutParams ip = Ui.lp(this, -1, -2);
                ip.bottomMargin = Ui.dp(this, 7);
                c.addView(item, ip);
            }
        }
        if (!any) c.addView(Ui.text(this, "Сделок за этот месяц пока нет. После каждой завершённой тренировки запись появится здесь автоматически.", 12, Ui.MUTED, false));
        addBottomNav(2);
        showPageWithStagger(s, c);
    }

    // ---- профиль -----------------------------------------------------------------------

    private String profileName() {
        String n = prefs.getString("profile_name", "Трейдер").trim();
        return n.isEmpty() ? "Трейдер" : n;
    }

    private void showProfile() {
        page = 9;
        beginPage("Личный кабинет", true);
        ScrollView s = Ui.scroll(this, root);
        LinearLayout c = Ui.content(this, s, 16);
        final String name = profileName();

        FrameLayout heroFrame = new FrameLayout(this);
        heroFrame.setBackground(Ui.gradient(this, new int[]{Color.rgb(38, 108, 82), Color.rgb(30, 66, 110), Color.rgb(96, 70, 140)}, 22, null, null));
        LinearLayout hero = Ui.column(this);
        hero.setBackground(Ui.shape(this, Ui.PANEL, 21, null, null));
        Ui.pad(this, hero, 18, 17, 18, 16);
        LinearLayout heroTop = Ui.row(this);
        TextView avatar = Ui.text(this, name.substring(0, 1).toUpperCase(Locale.getDefault()), 25, Ui.GREEN_TXT, true);
        avatar.setGravity(Gravity.CENTER);
        avatar.setBackground(Ui.gradient(this, new int[]{Ui.GREEN, Color.rgb(24, 170, 112)}, 19, null, null));
        heroTop.addView(avatar, Ui.lp(this, 56, 56));
        LinearLayout identity = Ui.column(this);
        identity.setPadding(Ui.dp(this, 13), 0, 0, 0);
        identity.addView(Ui.text(this, name, 20, Ui.TEXT, true));
        Ui.gap(this, identity, 5);
        TextView email = Ui.text(this, prefs.getString("profile_email", "").trim().isEmpty() ? "Локальный профиль" : prefs.getString("profile_email", "").trim(), 11.5f, Ui.MUTED, false);
        email.setMaxLines(1);
        email.setEllipsize(android.text.TextUtils.TruncateAt.END);
        identity.addView(email);
        heroTop.addView(identity, new LinearLayout.LayoutParams(0, -2, 1));
        hero.addView(heroTop);
        Ui.gap(this, hero, 14);
        FrameLayout track = new FrameLayout(this);
        track.setBackground(Ui.shape(this, Ui.PANEL_2, 6, null, null));
        hero.addView(track, new LinearLayout.LayoutParams(-1, Ui.dp(this, 7)));
        View bar = new View(this);
        bar.setBackground(Ui.gradient(this, new int[]{Ui.GREEN, Color.rgb(86, 200, 255)}, 6, null, null));
        track.addView(bar, new FrameLayout.LayoutParams(-1, -1));
        Ui.fillBar(bar, (xp % 500) / 500f);
        Ui.gap(this, hero, 7);
        hero.addView(Ui.text(this, "УРОВЕНЬ " + (xp / 500 + 1) + " · " + xp + " XP", 11, Ui.GREEN, true));
        heroFrame.addView(hero, new FrameLayout.LayoutParams(-1, -2));
        c.addView(heroFrame);
        Ui.gap(this, c, 12);

        LinearLayout metrics = Ui.row(this);
        addMetric(metrics, "СДЕЛОК", String.valueOf(trades), Ui.TEXT);
        addMetric(metrics, "WIN RATE", trades == 0 ? "—" : plainFmt.format((double) wins / trades * 100) + "%", Ui.TEXT);
        c.addView(metrics);
        Ui.gap(this, c, 15);

        addProfileSectionTitle(c, "МОЯ АКТИВНОСТЬ");
        Switch snowSwitch = new Switch(this);
        snowSwitch.setText("Снегопад");
        snowSwitch.setTextColor(Ui.TEXT);
        snowSwitch.setTextSize(15);
        snowSwitch.setChecked(prefs.getBoolean("snow", false));
        snowSwitch.setOnCheckedChangeListener((v, on) -> { prefs.edit().putBoolean("snow", on).apply(); snow.setVisibility(on ? View.VISIBLE : View.GONE); });
        LinearLayout snowCard = Ui.card(this);
        snowCard.addView(snowSwitch, Ui.lp(this, -1, 40));
        c.addView(snowCard);
        Ui.gap(this, c, 14);
        c.addView(AppIcons.card(this, this::showProfile));
        Ui.gap(this, c, 14);
        c.addView(Awards.card(this, xp));
        Ui.gap(this, c, 14);
        addProfileAction(c, "◷", "Календарь сделок", "История тренировок и результаты", false, this::showCalendar);
        addProfileAction(c, "↗", "Мой прогресс", "Статистика, опыт и достижения", false, this::showStats);
        addProfileAction(c, "▤", "Карта обучения", "24 урока торговых основ", false, this::showLessons);

        addProfileSectionTitle(c, "АККАУНТ");
        addProfileAction(c, "§", "Документы и конфиденциальность", "Пользовательское соглашение и политика", false, this::showLegalDocuments);
        addProfileAction(c, "✎", "Изменить имя", "Обновить отображаемое имя профиля", false, () -> showEditNameSheet(name));

        addProfileSectionTitle(c, "СЕАНС И ДАННЫЕ");
        addProfileAction(c, "⇥", "Выйти из профиля", "Выйти, сохранив историю и прогресс", false, () -> showActionSheet(
                "Выйти из профиля?", "Тренировки и история останутся на этом устройстве.", "⇥", false, "Выйти", null, () -> {
                    prefs.edit().remove("profile_name").remove("profile_email").apply();
                    showWelcome();
                }));
        addProfileAction(c, "⌫", "Удалить все локальные данные", "Безвозвратно удалить профиль, сделки и обучение", true, () -> showActionSheet(
                "Удалить все данные?", "Баланс, история сделок, серия дней и пройденные уроки будут удалены без возможности восстановления.", "⌫", true, "Удалить всё", null, () -> {
                    prefs.edit().clear().apply();
                    balance = 10000;
                    xp = trades = wins = 0;
                    netPnl = 0;
                    tradeHistory.clear();
                    showWelcome();
                }));
        addBottomNav(3);
        showPageWithStagger(s, c);
    }

    private void addProfileAction(LinearLayout parent, String glyph, String title, String subtitle, boolean danger, final Runnable action) {
        LinearLayout item = Ui.row(this);
        int cardColor = danger ? Color.rgb(30, 21, 26) : Ui.PANEL;
        int strokeColor = danger ? Color.rgb(92, 49, 58) : Ui.BORDER;
        item.setBackground(new android.graphics.drawable.RippleDrawable(
                ColorStateList.valueOf(Color.argb(26, 255, 255, 255)),
                Ui.shape(this, cardColor, 17, strokeColor, 1f), null));
        Ui.pad(this, item, 12, 11, 12, 11);
        IconView icon = new IconView(this, IconView.of(glyph), danger ? Ui.RED : Ui.GREEN);
        Ui.pad(this, icon, 10, 10, 10, 10);
        icon.setBackground(Ui.shape(this, danger ? Color.rgb(48, 29, 36) : Ui.PANEL_2, 14, danger ? Color.rgb(83, 48, 57) : Ui.BORDER, 1f));
        item.addView(icon, Ui.lp(this, 42, 42));
        LinearLayout copy = Ui.column(this);
        copy.setPadding(Ui.dp(this, 12), Ui.dp(this, 1), Ui.dp(this, 4), Ui.dp(this, 1));
        TextView titleView = Ui.text(this, title, 13.5f, danger ? Color.rgb(255, 183, 188) : Ui.TEXT, true);
        titleView.setMaxLines(2);
        titleView.setLineSpacing(Ui.dp(this, 2), 1f);
        copy.addView(titleView);
        Ui.gap(this, copy, 4);
        TextView description = Ui.text(this, subtitle, 11, Ui.MUTED, false);
        description.setMaxLines(2);
        description.setLineSpacing(Ui.dp(this, 2), 1f);
        copy.addView(description);
        item.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
        TextView arrow = Ui.text(this, "›", 24, danger ? Color.rgb(201, 117, 128) : Ui.MUTED, false);
        arrow.setGravity(Gravity.CENTER);
        item.addView(arrow, Ui.lp(this, 20, 36));
        LinearLayout.LayoutParams p = Ui.lp(this, -1, -2);
        p.bottomMargin = Ui.dp(this, 8);
        parent.addView(item, p);
        Ui.onClick(item, action);
    }

    private void addProfileSectionTitle(LinearLayout parent, String value) {
        TextView heading = Ui.label(this, value, Ui.MUTED);
        Ui.pad(this, heading, 2, 0, 2, 0);
        LinearLayout.LayoutParams p = Ui.lp(this, -1, 26);
        p.topMargin = Ui.dp(this, 8);
        p.bottomMargin = Ui.dp(this, 5);
        parent.addView(heading, p);
    }

    private void showActionSheet(String title, String subtitle, String glyph, boolean destructive, String confirmLabel, View extraContent, final Runnable onConfirm) {
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout shell = Ui.column(this);
        shell.setGravity(Gravity.CENTER);
        Ui.pad(this, shell, 18, 18, 18, 18);
        LinearLayout sheet = Ui.column(this);
        sheet.setBackground(Ui.shape(this, Color.rgb(17, 22, 30), 24, destructive ? Color.rgb(103, 54, 63) : Ui.BORDER, 1f));
        Ui.pad(this, sheet, 20, 18, 20, 18);
        sheet.setAlpha(0f);
        sheet.setScaleX(0.96f);
        sheet.setScaleY(0.96f);
        sheet.setTranslationY(Ui.dp(this, 10));

        LinearLayout accentRow = Ui.row(this);
        accentRow.setGravity(Gravity.CENTER_VERTICAL);
        View accent = new View(this);
        accent.setBackground(Ui.shape(this, destructive ? Ui.RED : Ui.GREEN, 2, null, null));
        accentRow.addView(accent, Ui.lp(this, 34, 3));
        TextView brand = Ui.text(this, "TRADEQUEST  /  ПРОФИЛЬ", 9, Ui.MUTED, true);
        brand.setLetterSpacing(0.12f);
        LinearLayout.LayoutParams brandLp = Ui.lp(this, -2, -2);
        brandLp.leftMargin = Ui.dp(this, 9);
        accentRow.addView(brand, brandLp);
        sheet.addView(accentRow);
        Ui.gap(this, sheet, 17);

        LinearLayout header = Ui.row(this);
        TextView icon = Ui.text(this, glyph, 20, destructive ? Color.rgb(255, 145, 153) : Ui.GREEN, true);
        icon.setGravity(Gravity.CENTER);
        icon.setBackground(Ui.shape(this, destructive ? Color.rgb(48, 29, 36) : Color.rgb(27, 34, 39), 15,
                destructive ? Color.rgb(104, 55, 65) : Ui.BORDER, 1f));
        header.addView(icon, Ui.lp(this, 46, 46));
        LinearLayout copy = Ui.column(this);
        copy.setGravity(Gravity.CENTER_VERTICAL);
        copy.setPadding(Ui.dp(this, 13), 0, 0, 0);
        TextView heading = Ui.text(this, title, 18, Ui.TEXT, true);
        heading.setMaxLines(2);
        heading.setLineSpacing(Ui.dp(this, 2), 1f);
        copy.addView(heading);
        Ui.gap(this, copy, 5);
        TextView note = Ui.text(this, subtitle, 12.5f, Ui.MUTED, false);
        note.setLineSpacing(Ui.dp(this, 4), 1.08f);
        note.setMaxWidth((int) (getResources().getDisplayMetrics().widthPixels * 0.62f));
        copy.addView(note);
        header.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
        sheet.addView(header);

        if (extraContent != null) {
            Ui.gap(this, sheet, 17);
            View separator = new View(this);
            separator.setBackgroundColor(Ui.BORDER);
            sheet.addView(separator, Ui.lp(this, -1, 1));
            Ui.gap(this, sheet, 14);
            TextView fieldLabel = Ui.text(this, "ОТОБРАЖАЕМОЕ ИМЯ", 9, Ui.MUTED, true);
            fieldLabel.setLetterSpacing(0.1f);
            sheet.addView(fieldLabel);
            Ui.gap(this, sheet, 7);
            sheet.addView(extraContent, new LinearLayout.LayoutParams(-1, Ui.dp(this, 50)));
        }

        Ui.gap(this, sheet, 19);
        View divider = new View(this);
        divider.setBackgroundColor(Ui.BORDER);
        sheet.addView(divider, Ui.lp(this, -1, 1));
        Ui.gap(this, sheet, 14);

        LinearLayout actions = Ui.row(this);
        TextView cancel = Ui.button(this, "Отмена", false);
        cancel.setMinHeight(Ui.dp(this, 48));
        cancel.setBackground(Ui.ripple(this, Ui.PANEL_2, 14, Ui.BORDER));
        cancel.setTextColor(Ui.MUTED);
        TextView confirm = Ui.button(this, confirmLabel, !destructive);
        confirm.setMinHeight(Ui.dp(this, 48));
        confirm.setBackground(Ui.ripple(this, destructive ? Color.rgb(83, 39, 48) : Color.rgb(42, 61, 35), 14, null));
        confirm.setTextColor(destructive ? Color.rgb(255, 205, 210) : Ui.GREEN);
        actions.addView(cancel, new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1));
        View spacer = new View(this);
        actions.addView(spacer, Ui.lp(this, 10, 1));
        actions.addView(confirm, new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1));
        sheet.addView(actions);

        shell.addView(sheet, new LinearLayout.LayoutParams(-1, -2));
        dialog.setContentView(shell);
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(true);
        dialog.show();

        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams attributes = window.getAttributes();
            attributes.dimAmount = 0.78f;
            attributes.gravity = Gravity.CENTER;
            window.setAttributes(attributes);
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            window.getDecorView().setPadding(0, 0, 0, 0);
        }

        Runnable closeAnimated = () -> sheet.animate().alpha(0f).scaleX(0.97f).scaleY(0.97f)
                .translationY(Ui.dp(this, 8)).setDuration(120).withEndAction(dialog::dismiss).start();
        Ui.onClick(cancel, closeAnimated);
        Ui.onClick(confirm, () -> {
            closeAnimated.run();
            if (onConfirm != null) sheet.postDelayed(onConfirm, 135);
        });

        sheet.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)
                .setDuration(210).setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
    }

    private void showEditNameSheet(String currentName) {
        EditText field = Ui.textInput(this, currentName);
        field.setHint("Твоё имя или никнейм");
        field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(40)});
        field.setSingleLine(true);
        field.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        showActionSheet("Изменить имя", "Имя отображается в профиле и внутри твоего TradeQuest.", "✎", false, "Сохранить", field, () -> {
            String value = field.getText().toString().trim();
            if (value.length() < 2) { toast("Имя должно содержать минимум 2 символа"); return; }
            prefs.edit().putString("profile_name", value).apply();
            showProfile();
        });
    }

    // ---- документы ------------------------------------------------------------

    private void showLegalDocuments() {
        page = 10;
        beginPage("Документы", true);
        ScrollView s = Ui.scroll(this, root);
        LinearLayout c = Ui.content(this, s, 16);
        c.addView(Ui.label(this, "ПРАВОВАЯ ИНФОРМАЦИЯ", Ui.GREEN));
        Ui.gap(this, c, 6);
        TextView intro = Ui.text(this, "Прозрачные правила и информация о том, как работает TradeQuest.", 13.5f, Ui.MUTED, false);
        intro.setLineSpacing(Ui.dp(this, 3), 1f);
        c.addView(intro);
        Ui.gap(this, c, 16);
        addProfileAction(c, "§", "Пользовательское соглашение", "Назначение приложения, виртуальные сделки и ограничения", false, () -> showLegalText("Пользовательское соглашение", termsText()));
        addProfileAction(c, "◈", "Политика конфиденциальности", "Какие данные хранятся и как их удалить", false, () -> showLegalText("Политика конфиденциальности", privacyPolicyText()));
        LinearLayout info = Ui.card(this, Ui.PANEL_2, Ui.BORDER);
        info.addView(Ui.label(this, "ЛОКАЛЬНОЕ ХРАНЕНИЕ", Ui.GREEN));
        Ui.gap(this, info, 6);
        TextView copyText = Ui.text(this, "Профиль и прогресс хранятся на этом устройстве. Чтение документов не создаёт аккаунт и не подтверждает согласие автоматически.", 12, Ui.MUTED, false);
        copyText.setLineSpacing(Ui.dp(this, 3), 1f);
        info.addView(copyText);
        c.addView(info);
        if (!prefs.getString("profile_name", "").trim().isEmpty()) addBottomNav(3);
        showPageWithStagger(s, c);
    }

    private void showLegalText(String title, String body) {
        page = 11;
        beginPage(title, true);
        ScrollView s = Ui.scroll(this, root);
        LinearLayout c = Ui.content(this, s, 16);
        String[] sections = body.split("\\n\\n");
        String versionLine = "";
        if (sections.length > 0) {
            String[] coverLines = sections[0].split("\\n", 2);
            if (coverLines.length > 1) versionLine = coverLines[1].trim();
        }
        LinearLayout cover = Ui.card(this, Color.rgb(20, 27, 36), Color.rgb(52, 70, 90));
        cover.addView(Ui.label(this, "TRADEQUEST  ·  ДОКУМЕНТ", Ui.GREEN));
        Ui.gap(this, cover, 9);
        TextView docTitle = Ui.text(this, title, 20, Ui.TEXT, true);
        docTitle.setLineSpacing(Ui.dp(this, 3), 1f);
        cover.addView(docTitle);
        Ui.gap(this, cover, 6);
        cover.addView(Ui.text(this, versionLine.isEmpty() ? "Актуальная редакция документа" : versionLine, 11, Ui.MUTED, false));
        c.addView(cover);
        Ui.gap(this, c, 12);
        for (int i = 1; i < sections.length; i++) {
            String block = sections[i].trim();
            if (block.isEmpty()) continue;
            String[] parts = block.split("\\n", 2);
            LinearLayout section = Ui.card(this);
            TextView heading = Ui.text(this, parts[0].trim(), 11, Ui.GREEN, true);
            heading.setLineSpacing(Ui.dp(this, 2), 1f);
            section.addView(heading);
            if (parts.length > 1) {
                Ui.gap(this, section, 8);
                TextView paragraph = Ui.text(this, parts[1].trim(), 12.5f, Ui.TEXT, false);
                paragraph.setLineSpacing(Ui.dp(this, 4), 1.1f);
                paragraph.setTextIsSelectable(true);
                section.addView(paragraph);
            }
            c.addView(section, Ui.lp(this, -1, -2));
            Ui.gap(this, c, 8);
        }
        LinearLayout footer = Ui.column(this);
        Ui.pad(this, footer, 20, 8, 20, 12);
        Ui.addButton(this, footer, "Понятно", true, () -> {
            if (prefs.getString("profile_name", "").trim().isEmpty()) showWelcome();
            else showLegalDocuments();
        });
        root.addView(footer);
        if (!prefs.getString("profile_name", "").trim().isEmpty()) addBottomNav(3);
        showPageWithStagger(s, c);
    }

    private String privacyPolicyText() {
        return "ПОЛИТИКА КОНФИДЕНЦИАЛЬНОСТИ\nВерсия от 17 ноября 2026 года\n\n1. Кто обрабатывает данные\nTradeQuest в текущей версии — локальное приложение-тренажёр без учётной записи на сервере. Оператором приложения является лицо, распространяющее эту сборку. Контакт для вопросов о данных: укажите действующий адрес электронной почты оператора до публичного релиза.\n\n2. Какие данные используются\nВы можете указать имя или псевдоним; адрес электронной почты необязателен. Приложение сохраняет на устройстве виртуальный баланс, результаты тренировок, историю сделок, опыт, отметки об уроках и серию ежедневных входов. Пароли и платёжные данные не запрашиваются.\n\n3. Где хранятся данные\nПрофиль и прогресс хранятся локально в приватном хранилище приложения на вашем Android-устройстве. В этой версии нет регистрации на сервере, облачной синхронизации, рекламных SDK и встроенной аналитики. Удалить данные можно в профиле кнопкой «Удалить все локальные данные» либо очистив данные приложения/удалив приложение в настройках Android.\n\n4. Сетевые запросы\nДля загрузки исторических рыночных свечей приложение обращается к публичному API Bybit. Запрос содержит выбранный торговый инструмент и интервал. Bybit и сетевые провайдеры могут получать технические данные соединения, например IP-адрес, в соответствии со своими документами и правилами. Приложение не отправляет Bybit ваше имя, почту, журнал тренировок или ключи биржи. Ознакомьтесь с политикой Bybit на официальном сайте провайдера.\n\n5. Цели и основания\nЛокальные данные используются для отображения профиля, сохранения обучения и расчёта результатов симуляции. Имя и необязательная почта сохраняются по вашему выбору; согласие с этой политикой подтверждается при создании локального профиля.\n\n6. Передача и безопасность\nTradeQuest не передаёт профиль и тренировочную историю на собственный сервер, поскольку такой сервер в этой версии отсутствует. Защищайте устройство блокировкой экрана и не предоставляйте доступ к нему посторонним.\n\n7. Права пользователя\nВы можете не указывать почту, изменить имя или удалить локальные данные средствами приложения. Поскольку данные не поступают оператору на сервер, оператор не может восстановить удалённую локальную историю.\n\n8. Дети\nПриложение предназначено для самостоятельного использования совершеннолетними пользователями. Если в вашей стране применяются иные возрастные требования, соблюдайте их.\n\n9. Изменения и контакт\nПри существенном изменении обработки данных текст политики будет обновлён в приложении. До публикации укажите реальное имя/наименование оператора, контактный email и применимое право. Эта заготовка не заменяет юридическую проверку.";
    }

    private String termsText() {
        return "ПОЛЬЗОВАТЕЛЬСКОЕ СОГЛАШЕНИЕ\nВерсия от 17 ноября 2026 года\n\n1. Назначение\nTradeQuest — учебный симулятор для изучения рыночных графиков и тренировки торговых решений на исторических данных. Приложение не является брокером, биржей, инвестиционной платформой или сервисом исполнения ордеров.\n\n2. Нет финансовой рекомендации\nМатериалы, индикаторы, графики и результаты симуляций предоставляются исключительно в образовательных целях. Они не являются индивидуальной инвестиционной рекомендацией, предложением купить или продать актив либо обещанием доходности. Вы самостоятельно принимаете финансовые решения и несёте связанные с ними риски.\n\n3. Виртуальные сделки\nБаланс и сделки внутри приложения виртуальные. Приложение не принимает депозиты, не хранит деньги, не подключает торговый аккаунт и не размещает реальные ордера. Результат на исторических данных не гарантирует аналогичного результата в будущем.\n\n4. Исторические данные и ограничения модели\nКотировки загружаются из публичного API Bybit и могут быть неполными, задержанными или изменёнными поставщиком. Расчёты используют свечные OHLC-данные и упрощённые правила исполнения. Комиссии, funding, проскальзывание, частичное исполнение и точная ликвидация могут не моделироваться. Если TP и SL попадают в диапазон одной свечи, внутрисвечной порядок нельзя достоверно установить; тренажёр применяет консервативное правило, описанное в интерфейсе.\n\n5. Ответственность пользователя\nНе используйте виртуальный результат как единственное основание для реальной сделки. Проверяйте данные, правила биржи, размер риска и собственную пригодность к финансовым операциям. Не пытайтесь обходить ограничения поставщиков данных или законодательства.\n\n6. Интеллектуальная собственность и сторонние сервисы\nНазвание и элементы TradeQuest относятся к их правообладателям. Рыночные данные и API предоставляются Bybit на условиях соответствующего поставщика. Упоминание Bybit не означает одобрение или партнёрство.\n\n7. Доступность и изменения\nПриложение предоставляется «как есть» для обучения. Возможны ошибки, перерывы API и изменения функциональности. В пределах, допускаемых применимым законодательством, оператор не гарантирует непрерывную работу или точность симуляции. Ничто в этом соглашении не ограничивает права потребителя, которые нельзя ограничить законом.\n\n8. Контакты и применимое право\nДо публичного распространения оператор должен указать своё юридическое имя/наименование, адрес для юридически значимых сообщений, email и применимое право/порядок разрешения споров. Не публикуйте приложение с незаполненными реквизитами. Это проект текста, а не юридическое заключение.";
    }

    // ---- данные и утилиты ---------------------------------------------------------

    private void recordTrade(String side, double entry, double exit, double pnl, double roi, String reason, int bars, boolean ambiguous, String type, int expiryMinutes) {
        try {
            JSONObject t = new JSONObject();
            t.put("time", System.currentTimeMillis());
            t.put("symbol", symbol);
            t.put("interval", binaryMode ? "1" : interval);
            t.put("side", side);
            t.put("entry", entry);
            t.put("exit", exit);
            t.put("pnl", pnl);
            t.put("roi", roi);
            t.put("reason", reason);
            t.put("bars", bars);
            t.put("ambiguous", ambiguous);
            t.put("type", type);
            t.put("expiryMinutes", expiryMinutes);
            tradeHistory.add(t);
        } catch (Exception ignored) {}
    }

    private void stamp(boolean up) {
        final android.view.ViewGroup decor = (android.view.ViewGroup) getWindow().getDecorView();
        final TextView t = Ui.text(this, up ? "Лонг открыт" : "Шорт открыт", 26, up ? Ui.GREEN : Ui.RED, true);
        t.setBackground(Ui.shape(this, Ui.PANEL, 18, up ? Ui.GREEN : Ui.RED, 2f));
        Ui.pad(this, t, 28, 20, 28, 20);
        decor.addView(t, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        t.setScaleX(1.8f); t.setScaleY(1.8f); t.setAlpha(0f); t.setRotation(up ? -8 : 8);
        t.animate().scaleX(1).scaleY(1).alpha(1).setDuration(260).withEndAction(() ->
                t.animate().translationY(up ? -220 : 220).alpha(0).setStartDelay(550).setDuration(380)
                        .withEndAction(() -> decor.removeView(t)).start()).start();
    }

    private void announceAward() {
        int n = Awards.earned(xp);
        if (n > prefs.getInt("awards_seen", 0)) toast("Новая награда: " + Awards.NAME[n - 1]);
        prefs.edit().putInt("awards_seen", n).apply();
    }

    private void persist() {
        announceAward();
        while (tradeHistory.size() > 1000) tradeHistory.remove(0);
        JSONArray a = new JSONArray();
        for (JSONObject t : tradeHistory) a.put(t);
        prefs.edit().putLong("balance", Double.doubleToLongBits(balance))
                .putInt("xp", xp).putInt("trades", trades).putInt("wins", wins)
                .putLong("netPnl", Double.doubleToLongBits(netPnl))
                .putString("trade_history", a.toString()).apply();
    }

    private void updateDailyStreak() {
        String today = new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date());
        String last = prefs.getString("streak_last_date", "");
        if (today.equals(last)) return;
        int streak = prefs.getInt("streak_days", 0);
        try {
            java.time.LocalDate now = java.time.LocalDate.parse(today, java.time.format.DateTimeFormatter.BASIC_ISO_DATE);
            java.time.LocalDate previous = java.time.LocalDate.parse(last, java.time.format.DateTimeFormatter.BASIC_ISO_DATE);
            streak = previous.plusDays(1).equals(now) ? streak + 1 : 1;
        } catch (Exception e) {
            streak = 1;
        }
        prefs.edit().putInt("streak_days", streak).putString("streak_last_date", today).apply();
    }

    private String dayWord(int n) {
        int x = n % 100;
        if (x >= 11 && x <= 14) return "дней";
        x = n % 10;
        return x == 1 ? "день" : (x >= 2 && x <= 4 ? "дня" : "дней");
    }

    private int streakColor(int n) {
        if (n >= 100) return Color.rgb(255, 204, 82);
        if (n >= 60) return Color.rgb(52, 211, 211);
        if (n >= 30) return Color.rgb(168, 85, 247);
        if (n >= 14) return Color.rgb(65, 145, 255);
        if (n >= 7) return Color.rgb(239, 68, 68);
        if (n >= 3) return Color.rgb(255, 126, 54);
        return Color.rgb(255, 196, 74);
    }

    private String binaryDurationLabel(int minutes) {
        if (minutes < 60) return minutes + " мин";
        if (minutes % 60 == 0) return (minutes / 60) + " ч";
        return (minutes / 60) + " ч " + (minutes % 60) + " мин";
    }

    private void toast(String value) {
        Toast.makeText(this, value, Toast.LENGTH_LONG).show();
    }

    private String safeMessage(Exception e) {
        String m = e.getMessage();
        return m == null ? "ошибка сети" : m;
    }

    private String formatDate(long time) {
        return new SimpleDateFormat("dd.MM.yyyy · HH:mm", Locale.getDefault()).format(new Date(time));
    }

    private String fmtPrice(double value) {
        if (!Double.isFinite(value)) return "—";
        if (value >= 1000) return String.format(Locale.US, "%,.2f", value);
        if (value >= 100) return String.format(Locale.US, "%,.2f", value);
        if (value >= 1) return String.format(Locale.US, "%.3f", value);
        if (value >= 0.01) return String.format(Locale.US, "%.5f", value);
        return String.format(Locale.US, "%.8f", value);
    }

    // ---- анимированное пламя серии дней --------------------------------------------

    private final class FlameView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int days;
        private ValueAnimator flicker;

        FlameView(Context context, int days) {
            super(context);
            this.days = days;
            flicker = ValueAnimator.ofFloat(0.72f, 1f);
            flicker.setDuration(650);
            flicker.setRepeatCount(ValueAnimator.INFINITE);
            flicker.setRepeatMode(ValueAnimator.REVERSE);
            flicker.addUpdateListener(a -> {
                setAlpha((Float) a.getAnimatedValue());
                invalidate();
            });
            flicker.start();
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            if (flicker != null) flicker.cancel();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth(), h = getHeight();
            canvas.save();
            canvas.scale(w / 48f, h / 54f);
            Path outer = new Path();
            outer.moveTo(24, 2);
            outer.cubicTo(27, 11, 41, 17, 42, 32);
            outer.cubicTo(43, 45, 35, 52, 24, 52);
            outer.cubicTo(11, 52, 4, 44, 6, 32);
            outer.cubicTo(7, 23, 14, 17, 17, 10);
            outer.cubicTo(18, 18, 22, 20, 24, 2);
            outer.close();
            paint.setColor(streakColor(days));
            paint.setStyle(Paint.Style.FILL);
            canvas.drawPath(outer, paint);
            Path inner = new Path();
            inner.moveTo(25, 25);
            inner.cubicTo(31, 33, 35, 37, 32, 44);
            inner.cubicTo(29, 50, 18, 49, 15, 43);
            inner.cubicTo(12, 37, 18, 31, 25, 25);
            inner.close();
            paint.setColor(Color.rgb(255, 226, 160));
            canvas.drawPath(inner, paint);
            canvas.restore();
        }
    }
}
