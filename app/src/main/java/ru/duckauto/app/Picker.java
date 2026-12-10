package ru.duckauto.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Выбор точки или прямоугольника прямо на экране игры. Приложение уходит в фон; сверху показывается подсказка с кнопкой
 * «Выбрать», потом на весь экран — слой, на котором нужно коснуться (точка) или обвести (зона).
 */
final class Picker {
    interface Result {
        /** Доли экрана: для точки {x, y}, для зоны {x1, y1, x2, y2}; null — отмена. */
        void done(double[] v);
    }

    private final DuckService svc;
    private final WindowManager wm;
    private final Handler main = new Handler(Looper.getMainLooper());
    private View banner, layer;

    Picker(DuckService svc) {
        this.svc = svc;
        this.wm = (WindowManager) svc.getSystemService(Context.WINDOW_SERVICE);
    }

    void pickPoint(String hint, Result r) { start(hint, false, r); }

    void pickZone(String hint, Result r) { start(hint, true, r); }

    /** Подсказка с одной кнопкой: после нажатия подсказка убирается и приходит {1}. Нужна, чтобы снять экран без подсказки. */
    void confirm(final String hint, final String label, final Result res) {
        main.post(new Runnable() {
            @Override public void run() {
                removeViews();
                float d = svc.getResources().getDisplayMetrics().density;
                LinearLayout box = new LinearLayout(svc);
                box.setOrientation(LinearLayout.VERTICAL);
                box.setBackgroundColor(0xF0202028);
                box.setPadding((int) (12 * d), (int) (36 * d), (int) (12 * d), (int) (8 * d));
                TextView t = new TextView(svc);
                t.setText(hint);
                t.setTextColor(Color.WHITE);
                t.setTextSize(14);
                box.addView(t);
                LinearLayout row = new LinearLayout(svc);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.addView(btn(label, 0xFF2E7D32, new View.OnClickListener() {
                    @Override public void onClick(View v) { removeViews(); res.done(new double[]{1}); }
                }));
                row.addView(btn("Отмена", 0xFF555566, new View.OnClickListener() {
                    @Override public void onClick(View v) { removeViews(); res.done(null); }
                }));
                box.addView(row);
                banner = box;
                WindowManager.LayoutParams lp = params(false);
                lp.gravity = Gravity.TOP;
                try { wm.addView(banner, lp); } catch (RuntimeException e) { Logger.log("picker", "не удалось показать подсказку: " + e); banner = null; res.done(null); }
            }
        });
    }

    /** Показывает сетку поля поверх экрана на ms миллисекунд — проверить, что ячейки легли ровно. Касания не перехватывает. */
    void showGrid(final double[] z, final int rows, final int cols, final long ms) {
        main.post(new Runnable() {
            @Override public void run() {
                removeViews();
                final DisplayMetrics dm = new DisplayMetrics();
                wm.getDefaultDisplay().getRealMetrics(dm);
                final View v = new View(svc) {
                    final Paint p = new Paint();
                    @Override protected void onDraw(Canvas c) {
                        p.setColor(0xFFFFEB3B);
                        p.setStrokeWidth(4);
                        float x1 = (float) (z[0] * dm.widthPixels), y1 = (float) (z[1] * dm.heightPixels);
                        float x2 = (float) (z[2] * dm.widthPixels), y2 = (float) (z[3] * dm.heightPixels);
                        for (int i = 0; i <= cols; i++) { float x = x1 + (x2 - x1) * i / cols; c.drawLine(x, y1, x, y2, p); }
                        for (int j = 0; j <= rows; j++) { float y = y1 + (y2 - y1) * j / rows; c.drawLine(x1, y, x2, y, p); }
                    }
                };
                int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                    | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;
                final WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags, PixelFormat.TRANSLUCENT);
                try { wm.addView(v, lp); } catch (RuntimeException e) { Logger.log("picker", "не удалось показать сетку: " + e); return; }
                main.postDelayed(new Runnable() {
                    @Override public void run() { try { wm.removeView(v); } catch (RuntimeException e) { /* уже убрано */ } }
                }, ms);
            }
        });
    }

    void cancel() {
        main.post(new Runnable() {
            @Override public void run() { removeViews(); }
        });
    }

    private void removeViews() {
        if (banner != null) { try { wm.removeView(banner); } catch (RuntimeException e) { /* нет */ } banner = null; }
        if (layer != null) { try { wm.removeView(layer); } catch (RuntimeException e) { /* нет */ } layer = null; }
    }

    private void start(final String hint, final boolean zone, final Result res) {
        main.post(new Runnable() {
            @Override public void run() {
                removeViews();
                showBanner(hint, zone, res);
            }
        });
    }

    private WindowManager.LayoutParams params(boolean touchable) {
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;
        if (!touchable) flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;
        return new WindowManager.LayoutParams(
            touchable ? WindowManager.LayoutParams.MATCH_PARENT : WindowManager.LayoutParams.MATCH_PARENT,
            touchable ? WindowManager.LayoutParams.MATCH_PARENT : WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags, PixelFormat.TRANSLUCENT);
    }

    private TextView btn(String t, int bg, View.OnClickListener l) {
        float d = svc.getResources().getDisplayMetrics().density;
        TextView v = new TextView(svc);
        v.setText(t);
        v.setTextColor(Color.WHITE);
        v.setTextSize(15);
        v.setGravity(Gravity.CENTER);
        v.setBackgroundColor(bg);
        v.setPadding((int) (14 * d), (int) (8 * d), (int) (14 * d), (int) (8 * d));
        v.setOnClickListener(l);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
        p.setMargins((int) (4 * d), (int) (4 * d), (int) (4 * d), (int) (4 * d));
        v.setLayoutParams(p);
        return v;
    }

    private void showBanner(String hint, final boolean zone, final Result res) {
        float d = svc.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(svc);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(0xF0202028);
        box.setPadding((int) (12 * d), (int) (36 * d), (int) (12 * d), (int) (8 * d));
        TextView t = new TextView(svc);
        t.setText(hint + "\n\nОткройте нужный экран игры и нажмите «Выбрать».");
        t.setTextColor(Color.WHITE);
        t.setTextSize(14);
        box.addView(t);
        LinearLayout row = new LinearLayout(svc);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(btn("Выбрать", 0xFF2E7D32, new View.OnClickListener() {
            @Override public void onClick(View v) { showLayer(zone, res); }
        }));
        row.addView(btn("Отмена", 0xFF555566, new View.OnClickListener() {
            @Override public void onClick(View v) { removeViews(); res.done(null); }
        }));
        box.addView(row);
        banner = box;
        WindowManager.LayoutParams lp = params(false);
        lp.gravity = Gravity.TOP;
        try { wm.addView(banner, lp); } catch (RuntimeException e) { Logger.log("picker", "не удалось показать подсказку: " + e); banner = null; res.done(null); }
    }

    private void showLayer(boolean zone, Result res) {
        removeViews();
        final DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        layer = new PickView(svc, zone, dm, res);
        try { wm.addView(layer, params(true)); } catch (RuntimeException e) { Logger.log("picker", "не удалось показать слой: " + e); layer = null; res.done(null); }
    }

    private final class PickView extends View {
        private final boolean zone;
        private final DisplayMetrics dm;
        private final Result res;
        private final Paint fill = new Paint(), line = new Paint(), text = new Paint();
        private float x0, y0, x1, y1;
        private boolean drawing;

        PickView(Context c, boolean zone, DisplayMetrics dm, Result res) {
            super(c);
            this.zone = zone;
            this.dm = dm;
            this.res = res;
            setBackgroundColor(0x55000000);
            fill.setColor(0x4400C853);
            line.setColor(0xFF00E676);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(5);
            text.setColor(Color.WHITE);
            text.setTextSize(42);
        }

        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            c.drawText(zone ? "Проведите пальцем по углам зоны" : "Коснитесь нужной точки", 40, 120, text);
            if (!drawing) return;
            if (zone) {
                c.drawRect(Math.min(x0, x1), Math.min(y0, y1), Math.max(x0, x1), Math.max(y0, y1), fill);
                c.drawRect(Math.min(x0, x1), Math.min(y0, y1), Math.max(x0, x1), Math.max(y0, y1), line);
            } else {
                c.drawCircle(x1, y1, 28, line);
                c.drawLine(x1 - 50, y1, x1 + 50, y1, line);
                c.drawLine(x1, y1 - 50, x1, y1 + 50, line);
            }
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    x0 = x1 = e.getRawX(); y0 = y1 = e.getRawY(); drawing = true; invalidate();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    x1 = e.getRawX(); y1 = e.getRawY(); invalidate();
                    return true;
                case MotionEvent.ACTION_UP: {
                    x1 = e.getRawX(); y1 = e.getRawY();
                    double[] v;
                    if (zone) {
                        if (Math.abs(x1 - x0) < dm.widthPixels * 0.05 || Math.abs(y1 - y0) < dm.heightPixels * 0.03) {
                            drawing = false; invalidate();   // слишком мало — пробуем ещё раз
                            return true;
                        }
                        v = new double[]{Math.min(x0, x1) / dm.widthPixels, Math.min(y0, y1) / dm.heightPixels,
                                         Math.max(x0, x1) / dm.widthPixels, Math.max(y0, y1) / dm.heightPixels};
                    } else {
                        v = new double[]{x1 / dm.widthPixels, y1 / dm.heightPixels};
                    }
                    removeViews();
                    res.done(v);
                    return true;
                }
                default:
                    return true;
            }
        }
    }
}
