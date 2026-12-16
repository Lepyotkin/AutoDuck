package ru.duckauto.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Locale;

/**
 * Общий стиль экранов, собираемых кодом: тёмная тема, карточки, кнопки с эффектом нажатия, плашки, ввод числа.
 * Ресурсы разметки не нужны. Цвета GREEN/RED/AMBER/BLUE/GRAY — это «виды» кнопок: основные действия залиты цветом,
 * остальные («BLUE», «GRAY») — спокойные тональные. BLUE, GREEN_TX и RED_TX — светлые, это цвета текста на тёмном.
 */
final class Ui {
    // графитово-синий фон, карточки чуть светлее, утиный жёлтый как акцент (панель поверх игры в тех же тонах)
    static final int BG = 0xFF0E121B, CARD = 0xFF171D2A, TEXT = 0xFFEDF0F7, SUB = 0xFF98A2B8, LINE = 0xFF283046;
    static final int BRAND = 0xFFFFC62B, INK = 0xFF1D2433;
    static final int GREEN = 0xFF198642, RED = 0xFFD13F3F, AMBER = 0xFFFFC62B, GRAY = 0xFF55556A, BLUE = 0xFF8DB4FF;
    // подложки под плашки и тональные кнопки
    static final int TINT_GREEN = 0xFF16352A, TINT_RED = 0xFF3B1D24, TINT_BLUE = 0xFF1D2B4D, TINT_GRAY = 0xFF28314A, TINT_AMBER = 0xFF3A2F12;
    // полосы заголовков категорий — темнее подложек, чтобы кнопки на них были видны
    static final int BAND_GRAY = 0xFF1B2232, BAND_BLUE = 0xFF16203A, BAND_RED = 0xFF2E1A20;
    // светлый цвет текста на тёмной подложке
    static final int GREEN_TX = 0xFF5FD38D, RED_TX = 0xFFFF8F8F;
    // карточка «Сейчас» и рамки состояния (как у панели: идёт — зелёная, пауза — жёлтая)
    static final int HERO_1 = 0xFF2B3C6E, HERO_2 = 0xFF18213A, RUN = 0xFF3DD68C;
    // отклик при нажатии на строку или плитку на тёмном фоне
    static final int PRESS = 0x1FFFFFFF;

    private Ui() {}

    static int dp(Context c, float v) { return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f); }

    // ---------- формы ----------
    static GradientDrawable round(int color, float radiusPx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusPx);
        return g;
    }

    /** Скруглённая заливка с тонкой рамкой. */
    static GradientDrawable shape(int fill, float radiusPx, int stroke, int strokePx) {
        GradientDrawable g = round(fill, radiusPx);
        if (strokePx > 0) g.setStroke(strokePx, stroke);
        return g;
    }

    /** Диагональный градиент с тонкой рамкой (её цвет потом можно менять через setStroke). */
    static GradientDrawable gradient(int from, int to, float radiusPx, int stroke, int strokePx) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{from, to});
        g.setCornerRadius(radiusPx);
        g.setStroke(strokePx, stroke);
        return g;
    }

    private static boolean dark(int color) {
        int r = (color >> 16) & 255, g = (color >> 8) & 255, b = color & 255;
        return (r * 299 + g * 587 + b * 114) / 1000 < 140;
    }

    /** Заливка с эффектом нажатия, обрезанным по скруглению. */
    static Drawable ripple(Drawable content, float radiusPx, int rippleColor) {
        try {
            GradientDrawable mask = new GradientDrawable();
            mask.setColor(Color.WHITE);
            mask.setCornerRadius(radiusPx);
            return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
        } catch (RuntimeException e) {
            return content;
        }
    }

    static int rippleFor(int fill) { return dark(fill) ? 0x33FFFFFF : 0x331D2433; }

    // ---------- текст ----------
    private static Typeface medium;

    /** Средняя насыщенность (Roboto Medium) — для заголовков и кнопок мягче, чем жирный. */
    static Typeface medium() {
        if (medium == null) medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        return medium;
    }

    static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(medium());
        if (sp < 15) t.setLineSpacing(0, 1.1f);
        return t;
    }

    /** Крупный заголовок экрана. */
    static TextView title(Context c, String s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    /** Подпись раздела вне карточки: «ЗАПУСК». */
    static TextView label(Context c, String s) {
        TextView t = text(c, s.toUpperCase(new Locale("ru")), 11.5f, SUB, true);
        t.setLetterSpacing(0.08f);
        t.setPadding(dp(c, 4), dp(c, 16), 0, dp(c, 4));
        return t;
    }

    /** Заголовок внутри карточки: «1. ПОЛЕ». */
    static TextView head(Context c, String s) {
        TextView t = text(c, s.toUpperCase(new Locale("ru")), 11.5f, BRAND, true);
        t.setLetterSpacing(0.08f);
        t.setPadding(0, 0, 0, dp(c, 6));
        return t;
    }

    /** Плашка: короткое значение или состояние. */
    static TextView pill(Context c, String s, int fill, int color, float sp) {
        TextView t = text(c, s, sp, color, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(round(fill, dp(c, 100)));
        t.setPadding(dp(c, 10), dp(c, 4), dp(c, 10), dp(c, 4));
        return t;
    }

    /** Квадрат со скруглением и значком-эмодзи внутри. */
    static TextView iconBox(Context c, String emoji, int fill, int sizeDp, float sp, float radiusDp) {
        TextView t = new TextView(c);
        t.setText(emoji);
        t.setTextSize(sp);
        t.setGravity(Gravity.CENTER);
        t.setBackground(round(fill, dp(c, radiusDp)));
        t.setLayoutParams(new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        return t;
    }

    /** Цветная точка состояния. */
    static View dot(Context c, int color, int sizeDp) {
        View v = new View(c);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        v.setBackground(g);
        v.setLayoutParams(lp(c, dp(c, sizeDp), dp(c, sizeDp), 0, 0, 10, 0));
        return v;
    }

    static LinearLayout.LayoutParams lp(Context c, int w, int h, float l, float t, float r, float b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(dp(c, l), dp(c, t), dp(c, r), dp(c, b));
        return p;
    }

    /** Параметры для ряда (горизонтального): поровну делит ширину, высота у всех в ряду одинаковая (по самому высокому). */
    static LinearLayout.LayoutParams share(Context c, float l, float t, float r, float b) {
        LinearLayout.LayoutParams p = lp(c, 0, ViewGroup.LayoutParams.MATCH_PARENT, l, t, r, b);
        p.weight = 1;
        return p;
    }

    // ---------- экран ----------
    /** Цвет системных панелей под фон приложения, светлые значки на тёмном. */
    static void chrome(Activity a) {
        try {
            Window w = a.getWindow();
            w.setStatusBarColor(BG);
            w.setNavigationBarColor(BG);
            View d = w.getDecorView();
            int f = d.getSystemUiVisibility() & ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= 26) f &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            d.setSystemUiVisibility(f);
        } catch (RuntimeException e) { /* оформление необязательно */ }
    }

    /** Корень экрана без заголовка: прокрутка + вертикальный список. */
    static LinearLayout page(Activity a) {
        chrome(a);
        ScrollView sv = new ScrollView(a);
        sv.setBackgroundColor(BG);
        sv.setFillViewport(true);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(a, 16), dp(a, 20), dp(a, 16), dp(a, 28));
        sv.addView(col, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        a.setContentView(sv);
        return col;
    }

    /** Корень экрана с заголовком (первый — название, второй — пояснение). Возвращает список, куда класть карточки. */
    static LinearLayout screen(Activity a, String title, String sub) {
        LinearLayout col = page(a);
        TextView h = title(a, title, 26, TEXT);
        h.setPadding(dp(a, 2), dp(a, 4), 0, 0);
        col.addView(h);
        if (sub != null) {
            TextView s = text(a, sub, 13.5f, SUB, false);
            s.setPadding(dp(a, 2), dp(a, 2), 0, dp(a, 8));
            col.addView(s);
        }
        return col;
    }

    static LinearLayout card(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(shape(CARD, dp(c, 18), LINE, Math.max(1, dp(c, 1))));
        l.setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 14));
        l.setLayoutParams(lp(c, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 6, 0, 6));
        return l;
    }

    // ---------- кнопки ----------
    /** Вид кнопки по образцу цвета: {заливка, цвет текста}. */
    static int[] look(int variant) {
        if (variant == GREEN) return new int[]{GREEN, Color.WHITE};
        if (variant == RED) return new int[]{RED, Color.WHITE};
        if (variant == AMBER) return new int[]{AMBER, INK};
        if (variant == BLUE) return new int[]{TINT_BLUE, BLUE};
        if (variant == GRAY) return new int[]{TINT_GRAY, TEXT};
        return new int[]{variant, Color.WHITE};
    }

    private static void skin(Context c, TextView v, int variant, float radiusDp) {
        int[] lk = look(variant);
        float r = dp(c, radiusDp);
        v.setTextColor(lk[1]);
        v.setBackground(ripple(round(lk[0], r), r, rippleFor(lk[0])));
    }

    static TextView button(Context c, String s, int variant, View.OnClickListener l) {
        TextView v = text(c, s, 15, Color.WHITE, true);
        v.setGravity(Gravity.CENTER);
        skin(c, v, variant, 14);
        v.setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 12));
        v.setMinHeight(dp(c, 48));
        v.setOnClickListener(l);
        v.setLayoutParams(lp(c, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 4, 0, 4));
        return v;
    }

    /** Кнопка в ряду: делит ширину поровну с соседями. Класть в ряд из pair(). */
    static TextView half(Context c, String s, int variant, View.OnClickListener l) {
        TextView v = button(c, s, variant, l);
        v.setLayoutParams(share(c, 4, 4, 4, 4));
        return v;
    }

    /** Ряд для кнопок half(): отрицательные поля ряда гасят поля кнопок, крайние кнопки встают вровень с карточками. */
    static LinearLayout pair(Context c) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setLayoutParams(lp(c, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, -4, 0, -4, 0));
        return r;
    }

    /** Маленькая кнопка (↑ ↓ ✎ ✕) в строке списка. */
    static TextView mini(Context c, String s, int variant, View.OnClickListener l) {
        TextView v = text(c, s, 15, Color.WHITE, true);
        v.setGravity(Gravity.CENTER);
        skin(c, v, variant, 10);
        v.setMinWidth(dp(c, 38));
        v.setMinHeight(dp(c, 38));
        v.setPadding(dp(c, 8), dp(c, 4), dp(c, 8), dp(c, 4));
        v.setOnClickListener(l);
        v.setLayoutParams(lp(c, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 4, 0, 0, 0));
        return v;
    }

    /** Поле ввода в стиле карточки (без подчёркивания). */
    static void field(Context c, EditText e) {
        e.setBackground(shape(CARD, dp(c, 14), LINE, Math.max(1, dp(c, 1))));
        e.setPadding(dp(c, 14), dp(c, 11), dp(c, 14), dp(c, 11));
        e.setTextColor(TEXT);
        e.setHintTextColor(SUB);
    }

    static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(LINE);
        v.setLayoutParams(lp(c, ViewGroup.LayoutParams.MATCH_PARENT, 1, 0, 8, 0, 8));
        return v;
    }

    // ---------- диалоги ----------
    interface NumberResult { void done(double v); }

    /** Диалог ввода числа с подсказкой о допустимых значениях. */
    static void inputNumber(Activity a, String title, String hint, double cur, double min, double max,
                            boolean integer, final NumberResult r) {
        final EditText e = new EditText(a);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | (integer ? 0 : InputType.TYPE_NUMBER_FLAG_DECIMAL));
        e.setText(integer ? String.valueOf(Math.round(cur)) : trim(cur));
        e.setSelectAllOnFocus(true);
        final double lo = min, hi = max;
        final boolean ints = integer;
        new AlertDialog.Builder(a)
            .setTitle(title)
            .setMessage(hint + "\nДопустимо: " + trim(min) + "…" + trim(max))
            .setView(e)
            .setPositiveButton("Готово", new android.content.DialogInterface.OnClickListener() {
                @Override public void onClick(android.content.DialogInterface d, int w) {
                    try {
                        double v = Double.parseDouble(e.getText().toString().trim().replace(',', '.'));
                        v = Math.max(lo, Math.min(hi, v));
                        r.done(ints ? Math.round(v) : v);
                    } catch (NumberFormatException ex) { /* оставляем как было */ }
                }
            })
            .setNegativeButton("Отмена", null)
            .show();
    }

    interface TextResult { void done(String v); }

    /** Диалог ввода строки. Пустой ввод допускается, если empty = true. */
    static void inputText(Activity a, String title, String hint, String cur, final boolean empty, final TextResult r) {
        final EditText e = new EditText(a);
        e.setInputType(InputType.TYPE_CLASS_TEXT);
        e.setText(cur == null ? "" : cur);
        e.setSelectAllOnFocus(true);
        AlertDialog.Builder b = new AlertDialog.Builder(a).setTitle(title);
        if (hint != null && hint.length() > 0) b.setMessage(hint);
        b.setView(e)
            .setPositiveButton("Готово", new android.content.DialogInterface.OnClickListener() {
                @Override public void onClick(android.content.DialogInterface d, int w) {
                    String v = e.getText().toString().trim();
                    if (v.length() > 0 || empty) r.done(v);
                }
            })
            .setNegativeButton("Отмена", null)
            .show();
    }

    static String trim(double v) { return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v); }

    static void info(Activity a, String title, String msg) {
        new AlertDialog.Builder(a).setTitle(title).setMessage(msg).setPositiveButton("Понятно", null).show();
    }
}
