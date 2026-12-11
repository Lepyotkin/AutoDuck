package ru.duckauto.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Мелочи для экранов, собираемых кодом: цвета, карточки, кнопки, ввод числа. Ресурсы разметки не нужны. */
final class Ui {
    static final int BG = 0xFFF4F3F8, CARD = 0xFFFFFFFF, TEXT = 0xFF1B1B1F, SUB = 0xFF6B6A75, LINE = 0xFFE3E2EA;
    static final int GREEN = 0xFF2E7D32, RED = 0xFFC62828, AMBER = 0xFFF9A825, GRAY = 0xFF55556A, BLUE = 0xFF1565C0;

    private Ui() {}

    static int dp(Context c, float v) { return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f); }

    static GradientDrawable round(int color, float radiusPx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusPx);
        return g;
    }

    static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    static LinearLayout.LayoutParams lp(Context c, int w, int h, float l, float t, float r, float b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(dp(c, l), dp(c, t), dp(c, r), dp(c, b));
        return p;
    }

    /** Корень экрана: прокрутка + вертикальный список. Возвращает список, куда класть карточки. */
    static LinearLayout screen(Activity a, String title, String sub) {
        ScrollView sv = new ScrollView(a);
        sv.setBackgroundColor(BG);
        sv.setFillViewport(true);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(a, 14), dp(a, 28), dp(a, 14), dp(a, 24));
        sv.addView(col, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView h = text(a, title, 24, TEXT, true);
        col.addView(h);
        if (sub != null) {
            TextView s = text(a, sub, 13.5f, SUB, false);
            s.setPadding(0, dp(a, 2), 0, dp(a, 8));
            col.addView(s);
        }
        a.setContentView(sv);
        return col;
    }

    static LinearLayout card(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(round(CARD, dp(c, 14)));
        l.setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 12));
        l.setLayoutParams(lp(c, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 6, 0, 6));
        return l;
    }

    static TextView button(Context c, String s, int bg, View.OnClickListener l) {
        TextView v = text(c, s, 15, Color.WHITE, true);
        v.setGravity(Gravity.CENTER);
        v.setBackground(round(bg, dp(c, 12)));
        v.setPadding(dp(c, 14), dp(c, 11), dp(c, 14), dp(c, 11));
        v.setOnClickListener(l);
        v.setLayoutParams(lp(c, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 4, 0, 4));
        return v;
    }

    static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(LINE);
        v.setLayoutParams(lp(c, ViewGroup.LayoutParams.MATCH_PARENT, 1, 0, 8, 0, 8));
        return v;
    }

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
