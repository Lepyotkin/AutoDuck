package ru.duckauto.app;

import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Маленькое окно поверх игры для панели: список выбора (режим) и ввод числа кнопками «−/+» (условия остановки).
 * Окно без фокуса — игра под ним не сбивается, клавиатура не нужна. Пока оно открыто, бот стоит на паузе (это делает панель).
 */
final class PanelDialog {
    interface Pick { void done(int index); }
    interface Num { void done(double value); }

    private final DuckService svc;
    private final WindowManager wm;
    private final float density;
    private View view;
    private Runnable onClose;

    PanelDialog(DuckService svc) {
        this.svc = svc;
        this.wm = (WindowManager) svc.getSystemService(android.content.Context.WINDOW_SERVICE);
        this.density = svc.getResources().getDisplayMetrics().density;
    }

    private int dp(float v) { return (int) (v * density + 0.5f); }

    boolean showing() { return view != null; }

    void dismiss() {
        View v = view;
        view = null;
        if (v != null) {
            try { wm.removeView(v); } catch (RuntimeException e) { /* уже убрано */ }
        }
        Runnable r = onClose;
        onClose = null;
        if (r != null) r.run();
    }

    private GradientDrawable shape(int fill, float radiusDp, int stroke, int strokeDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0) g.setStroke(dp(strokeDp), stroke);
        return g;
    }

    private TextView text(String s, float sp, int color, boolean medium) {
        TextView t = new TextView(svc);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (medium) t.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        return t;
    }

    private TextView button(String s, int fill, int color, float sp, View.OnClickListener l) {
        TextView v = text(s, sp, color, true);
        v.setGravity(Gravity.CENTER);
        v.setMinHeight(dp(42));
        v.setMinWidth(dp(56));
        v.setPadding(dp(10), dp(6), dp(10), dp(6));
        v.setBackground(Ui.ripple(shape(fill, 12, 0, 0), dp(12), 0x33FFFFFF));
        v.setOnClickListener(l);
        return v;
    }

    private LinearLayout.LayoutParams grow() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        p.setMargins(dp(3), dp(3), dp(3), dp(3));
        return p;
    }

    private LinearLayout card(String title, String hint) {
        LinearLayout c = new LinearLayout(svc);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(14), dp(12), dp(14), dp(12));
        c.setBackground(shape(0xF5151A26, 18, 0x44FFFFFF, 1));
        TextView t = text(title, 16, Color.WHITE, true);
        t.setPadding(dp(4), 0, dp(4), dp(4));
        c.addView(t);
        if (hint != null) {
            TextView h = text(hint, 12, 0xFF98A2B8, false);
            h.setPadding(dp(4), 0, dp(4), dp(8));
            h.setMaxWidth(dp(280));
            c.addView(h);
        }
        return c;
    }

    private void open(View content, Runnable close) {
        dismiss();
        onClose = close;
        view = content;
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.CENTER;
        try {
            wm.addView(content, lp);
        } catch (RuntimeException e) {
            Logger.log("panel", "не удалось показать окно: " + e);
            view = null;
            Runnable r = onClose;
            onClose = null;
            if (r != null) r.run();
        }
    }

    /** Список: выбранный пункт подсвечен. После выбора окно закрывается. close — когда окно закрыто (при выборе тоже). */
    void menu(String title, final String[] labels, int selected, final Pick cb, Runnable close) {
        LinearLayout c = card(title, null);
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            boolean on = i == selected;
            TextView b = button(labels[i], on ? 0xFF3A2F12 : 0xFF2B3347, on ? 0xFFFFC62B : Color.WHITE, 15, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    dismiss();
                    cb.done(idx);
                }
            });
            b.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            if (on) b.setBackground(Ui.ripple(shape(0xFF3A2F12, 12, 0xFFFFC62B, 1), dp(12), 0x33FFFFFF));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            p.setMargins(0, dp(3), 0, dp(3));
            c.addView(b, p);
        }
        TextView cancel = button("Отмена", 0x00000000, 0xFF98A2B8, 14, new View.OnClickListener() {
            @Override public void onClick(View v) { dismiss(); }
        });
        c.addView(cancel, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        open(c, close);
    }

    /**
     * Число кнопками: три шага вниз и три вверх, «Выкл.» ставит 0. Сохраняется по «Готово».
     * steps — три шага по возрастанию, например {1, 10, 100}.
     */
    void number(String title, String hint, double cur, final double min, final double max, final int[] steps, final String unit,
                final Num cb, Runnable close) {
        final double[] val = {Math.max(min, Math.min(max, cur))};
        LinearLayout c = card(title, hint);
        final TextView shown = text(fmt(val[0], unit), 26, 0xFFFFC62B, true);
        shown.setGravity(Gravity.CENTER);
        shown.setPadding(0, dp(2), 0, dp(8));
        c.addView(shown, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        for (int dir = -1; dir <= 1; dir += 2) {
            LinearLayout r = new LinearLayout(svc);
            r.setOrientation(LinearLayout.HORIZONTAL);
            for (int k = dir < 0 ? 2 : 0; k >= 0 && k <= 2; k += dir) {
                final int d = dir * steps[k];
                r.addView(button((d < 0 ? "−" : "+") + Math.abs(d), 0xFF2B3347, Color.WHITE, 15, new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        val[0] = Math.max(min, Math.min(max, val[0] + d));
                        shown.setText(fmt(val[0], unit));
                    }
                }), grow());
            }
            c.addView(r);
        }
        LinearLayout last = new LinearLayout(svc);
        last.setOrientation(LinearLayout.HORIZONTAL);
        last.addView(button("Выкл.", 0xFF4A2B33, Color.WHITE, 14, new View.OnClickListener() {
            @Override public void onClick(View v) {
                val[0] = 0;
                shown.setText(fmt(0, unit));
            }
        }), grow());
        last.addView(button("Отмена", 0xFF2B3347, 0xFFCDD3E2, 14, new View.OnClickListener() {
            @Override public void onClick(View v) { dismiss(); }
        }), grow());
        last.addView(button("Готово", 0xFF1F9D55, Color.WHITE, 14, new View.OnClickListener() {
            @Override public void onClick(View v) {
                double v2 = val[0];
                dismiss();
                cb.done(v2);
            }
        }), grow());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        c.addView(last, lp);
        open(c, close);
    }

    static String fmt(double v, String unit) {
        if (v <= 0) return "не останавливать";
        return (long) v + " " + unit;
    }
}
