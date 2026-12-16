package ru.duckauto.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Выбор точки или прямоугольника прямо на экране игры. Приложение уходит в фон; сверху показывается подсказка с кнопкой
 * «Выбрать», потом на весь экран — слой, на котором нужно коснуться (точка) или обвести (зона).
 */
final class Picker {
    interface Result {
        /** Доли экрана: для точки {x, y}, для зоны {x1, y1, x2, y2} (+ {rows, cols}, если у зоны есть сетка); null — отмена. */
        void done(double[] v);
    }

    private final DuckService svc;
    private final WindowManager wm;
    private final Handler main = new Handler(Looper.getMainLooper());
    private View banner, layer;
    /** Стрелка на рамке зоны свайпа: 0 нет, 1 палец идёт справа налево, 2 слева направо. */
    private volatile int arrow;

    Picker(DuckService svc) {
        this.svc = svc;
        this.wm = (WindowManager) svc.getSystemService(Context.WINDOW_SERVICE);
    }

    void pickPoint(final String hint, final Result r) {
        main.post(new Runnable() {
            @Override public void run() {
                removeViews();
                showBannerPoint(hint, r);
            }
        });
    }

    void pickZone(String hint, Result r) { zone(hint, null, null, r); }

    /**
     * Зона с подгонкой по пикселям. init — текущая зона (доли экрана) или null: тогда сначала её надо обвести.
     * grid — {строк, столбцов} для поля мерджа: на подгонке рисуется сетка, её можно менять. Результат: {x1, y1, x2, y2[, rows, cols]}.
     */
    void zone(final String hint, final double[] init, final int[] grid, final Result res) { zone(hint, init, grid, 0, res); }

    /** Зона свайпа: на рамке рисуется стрелка движения пальца (rl — справа налево). */
    void swipeZone(String hint, double[] init, boolean rl, Result res) { zone(hint, init, null, rl ? 1 : 2, res); }

    private void zone(final String hint, final double[] init, final int[] grid, final int arrowDir, final Result res) {
        main.post(new Runnable() {
            @Override public void run() {
                removeViews();
                arrow = arrowDir;
                showBanner(hint, init, grid, res);
            }
        });
    }

    /** Подсказка с одной кнопкой: после нажатия подсказка убирается и приходит {1}. Нужна, чтобы снять экран без подсказки. */
    void confirm(final String hint, final String label, final Result res) {
        main.post(new Runnable() {
            @Override public void run() {
                removeViews();
                float d = svc.getResources().getDisplayMetrics().density;
                LinearLayout box = new LinearLayout(svc);
                box.setOrientation(LinearLayout.VERTICAL);
                box.setBackground(bannerBg(d));
                box.setPadding((int) (12 * d), (int) (36 * d), (int) (12 * d), (int) (8 * d));
                TextView t = new TextView(svc);
                t.setText(hint);
                t.setTextColor(Color.WHITE);
                t.setTextSize(14);
                box.addView(t);
                LinearLayout row = new LinearLayout(svc);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.addView(btn(label, 0xFF1F9D55, new View.OnClickListener() {
                    @Override public void onClick(View v) { removeViews(); res.done(new double[]{1}); }
                }));
                row.addView(btn("Отмена", 0xFF3A4157, new View.OnClickListener() {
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
                final float d = dm.density;
                final View v = new View(svc) {
                    final Paint p = new Paint();
                    @Override protected void onDraw(Canvas c) {
                        toScreen(this, c);
                        drawZone(c, p, (float) (z[0] * dm.widthPixels), (float) (z[1] * dm.heightPixels),
                            (float) (z[2] * dm.widthPixels), (float) (z[3] * dm.heightPixels), rows, cols, 0, d);
                    }
                };
                int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                    | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;
                final WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags, PixelFormat.TRANSLUCENT);
                cutout(lp);
                try { wm.addView(v, lp); } catch (RuntimeException e) { Logger.log("picker", "не удалось показать сетку: " + e); return; }
                main.postDelayed(new Runnable() {
                    @Override public void run() { try { wm.removeView(v); } catch (RuntimeException e) { /* уже убрано */ } }
                }, ms);
            }
        });
    }

    /**
     * Показывает на экране, как бот будет листать: зону свайпа со стрелкой и/или точки нажатий (крестики с подписью).
     * Касания не перехватывает. z — {x1,y1,x2,y2} или null; pts — {{x, y}, …} в долях экрана; labels — подписи к точкам.
     */
    void showSwipe(final double[] z, final boolean rl, final double[][] pts, final String[] labels, final long ms) {
        main.post(new Runnable() {
            @Override public void run() {
                removeViews();
                final DisplayMetrics dm = new DisplayMetrics();
                wm.getDefaultDisplay().getRealMetrics(dm);
                final float d = dm.density;
                final View v = new View(svc) {
                    final Paint p = new Paint();
                    @Override protected void onDraw(Canvas c) {
                        toScreen(this, c);
                        if (z != null) {
                            float x1 = (float) (z[0] * dm.widthPixels), y1 = (float) (z[1] * dm.heightPixels);
                            float x2 = (float) (z[2] * dm.widthPixels), y2 = (float) (z[3] * dm.heightPixels);
                            drawZone(c, p, x1, y1, x2, y2, 0, 0, 0, d);
                            drawArrow(c, p, x1, y1, x2, y2, rl ? 1 : 2, d);
                        }
                        if (pts != null) {
                            for (int i = 0; i < pts.length; i++) {
                                drawMark(c, p, (float) (pts[i][0] * dm.widthPixels), (float) (pts[i][1] * dm.heightPixels),
                                    labels != null && i < labels.length ? labels[i] : null, d);
                            }
                        }
                    }
                };
                int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                    | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;
                final WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags, PixelFormat.TRANSLUCENT);
                cutout(lp);
                try { wm.addView(v, lp); } catch (RuntimeException e) { Logger.log("picker", "не удалось показать свайп: " + e); return; }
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

    private WindowManager.LayoutParams params(boolean touchable) {
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;
        if (!touchable) flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            touchable ? WindowManager.LayoutParams.MATCH_PARENT : WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags, PixelFormat.TRANSLUCENT);
        cutout(lp);
        return lp;
    }

    /** Окно поверх выреза экрана: иначе его начало сдвинуто относительно экрана, и нарисованное «уезжает» от пальца. */
    private static void cutout(WindowManager.LayoutParams lp) {
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = 0;
        lp.y = 0;
        if (Build.VERSION.SDK_INT >= 30) lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        else if (Build.VERSION.SDK_INT >= 28) lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
    }

    /** Переводит рисование в координаты экрана: касания (getRawX/Y), размеры и рисунок теперь в одной системе. */
    private static void toScreen(View v, Canvas c) {
        int[] loc = new int[2];
        v.getLocationOnScreen(loc);
        c.translate(-loc[0], -loc[1]);
    }

    /** Рамка с тёмной подложкой: видна на любом фоне. */
    private static void halo(Canvas c, float x1, float y1, float x2, float y2, Paint p, int color, float w) {
        p.setStyle(Paint.Style.STROKE);
        p.setColor(0xCC000000);
        p.setStrokeWidth(w + 3);
        c.drawLine(x1, y1, x2, y2, p);
        p.setColor(color);
        p.setStrokeWidth(w);
        c.drawLine(x1, y1, x2, y2, p);
    }

    /** Рамка зоны с сеткой. sel: 1 лево, 2 право, 3 верх, 4 низ — подсвечивается. */
    static void drawZone(Canvas c, Paint p, float x1, float y1, float x2, float y2, int rows, int cols, int sel, float d) {
        if (rows > 0 && cols > 0) {
            for (int i = 1; i < cols; i++) { float x = x1 + (x2 - x1) * i / cols; halo(c, x, y1, x, y2, p, 0xFFFFEB3B, 1.5f); }
            for (int j = 1; j < rows; j++) { float y = y1 + (y2 - y1) * j / rows; halo(c, x1, y, x2, y, p, 0xFFFFEB3B, 1.5f); }
        }
        if (rows > 0 && cols > 0) {
            // точки в центрах ячеек — именно сюда бот ставит палец; они должны лежать на предметах
            p.setStyle(Paint.Style.FILL);
            float r = 4.5f * d;
            for (int j = 0; j < rows; j++) {
                for (int i = 0; i < cols; i++) {
                    float cx = x1 + (x2 - x1) * (i + 0.5f) / cols, cy = y1 + (y2 - y1) * (j + 0.5f) / rows;
                    p.setColor(0xCC000000);
                    c.drawCircle(cx, cy, r + 1.5f * d, p);
                    p.setColor(0xFFFF1744);
                    c.drawCircle(cx, cy, r, p);
                }
            }
        }
        float w = 2.5f;
        halo(c, x1, y1, x2, y1, p, sel == 3 ? 0xFFFF9100 : 0xFF00E676, sel == 3 ? 5 : w);
        halo(c, x1, y2, x2, y2, p, sel == 4 ? 0xFFFF9100 : 0xFF00E676, sel == 4 ? 5 : w);
        halo(c, x1, y1, x1, y2, p, sel == 1 ? 0xFFFF9100 : 0xFF00E676, sel == 1 ? 5 : w);
        halo(c, x2, y1, x2, y2, p, sel == 2 ? 0xFFFF9100 : 0xFF00E676, sel == 2 ? 5 : w);
        float t = 10 * d;   // засечки по углам — видно, где именно угол
        halo(c, x1 - t, y1, x1 + t, y1, p, 0xFFFFFFFF, 1.5f); halo(c, x1, y1 - t, x1, y1 + t, p, 0xFFFFFFFF, 1.5f);
        halo(c, x2 - t, y2, x2 + t, y2, p, 0xFFFFFFFF, 1.5f); halo(c, x2, y2 - t, x2, y2 + t, p, 0xFFFFFFFF, 1.5f);
    }

    /** Стрелка свайпа вдоль середины зоны: кружок — где палец касается, остриё — где отпускает. dir: 1 справа налево, 2 слева направо. */
    static void drawArrow(Canvas c, Paint p, float x1, float y1, float x2, float y2, int dir, float d) {
        if (dir == 0) return;
        float yc = (y1 + y2) / 2;
        float from = dir == 1 ? x2 : x1, to = dir == 1 ? x1 : x2;
        halo(c, from, yc, to, yc, p, 0xFFFF9100, 4);
        float s = dir == 1 ? 1 : -1;   // остриё смотрит влево при dir=1
        float t = 16 * d;
        halo(c, to, yc, to + s * t, yc - t * 0.7f, p, 0xFFFF9100, 4);
        halo(c, to, yc, to + s * t, yc + t * 0.7f, p, 0xFFFF9100, 4);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xCC000000);
        c.drawCircle(from, yc, 9 * d, p);
        p.setColor(0xFFFF9100);
        c.drawCircle(from, yc, 7 * d, p);
    }

    /** Метка точки нажатия: круг с перекрестием и подписью. */
    static void drawMark(Canvas c, Paint p, float x, float y, String label, float d) {
        p.setStyle(Paint.Style.STROKE);
        p.setColor(0xCC000000);
        p.setStrokeWidth(6);
        c.drawCircle(x, y, 16 * d, p);
        p.setColor(0xFFFF9100);
        p.setStrokeWidth(3);
        c.drawCircle(x, y, 16 * d, p);
        halo(c, x - 22 * d, y, x + 22 * d, y, p, 0xFFFF9100, 2);
        halo(c, x, y - 22 * d, x, y + 22 * d, p, 0xFFFF9100, 2);
        if (label != null) {
            p.setStyle(Paint.Style.FILL);
            p.setTextSize(13 * d);
            p.setColor(0xCC000000);
            float w = p.measureText(label);
            float lx = Math.max(4 * d, x - w / 2 - 4 * d);
            c.drawRect(lx, y - 52 * d, lx + w + 8 * d, y - 30 * d, p);
            p.setColor(0xFFFFFFFF);
            c.drawText(label, lx + 4 * d, y - 35 * d, p);
        }
    }

    /** Фон подсказки сверху: тёмное стекло, нижние углы скруглены. */
    private static GradientDrawable bannerBg(float d) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xF2151A26);
        float r = 20 * d;
        g.setCornerRadii(new float[]{0, 0, 0, 0, r, r, r, r});
        return g;
    }

    private TextView btn(String t, int bg, View.OnClickListener l) {
        float d = svc.getResources().getDisplayMetrics().density;
        TextView v = new TextView(svc);
        v.setText(t);
        v.setTextColor(Color.WHITE);
        v.setTextSize(15);
        v.setTypeface(Ui.medium());
        v.setGravity(Gravity.CENTER);
        v.setBackground(Ui.ripple(Ui.round(bg, 12 * d), 12 * d, 0x33FFFFFF));
        v.setPadding((int) (14 * d), (int) (10 * d), (int) (14 * d), (int) (10 * d));
        v.setOnClickListener(l);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
        p.setMargins((int) (4 * d), (int) (4 * d), (int) (4 * d), (int) (4 * d));
        v.setLayoutParams(p);
        return v;
    }

    private void showBanner(final String hint, final double[] init, final int[] grid, final Result res) {
        float d = svc.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(svc);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(bannerBg(d));
        box.setPadding((int) (12 * d), (int) (36 * d), (int) (12 * d), (int) (8 * d));
        TextView t = new TextView(svc);
        t.setText(hint + "\n\nОткройте нужный экран игры и нажмите кнопку ниже."
            + (init != null ? "\nТекущая зона покажется рамкой — её можно подвинуть и растянуть по пикселям." : ""));
        t.setTextColor(Color.WHITE);
        t.setTextSize(14);
        box.addView(t);
        LinearLayout row = new LinearLayout(svc);
        row.setOrientation(LinearLayout.HORIZONTAL);
        final Result afterDraw = new Result() {
            @Override public void done(double[] v) {
                if (v == null) { res.done(null); return; }
                showAdjust(hint, v, grid, res);
            }
        };
        if (init != null) {
            row.addView(btn("Подправить", 0xFF1F9D55, new View.OnClickListener() {
                @Override public void onClick(View v) { showAdjust(hint, init, grid, res); }
            }));
            row.addView(btn("Обвести заново", 0xFF2B3347, new View.OnClickListener() {
                @Override public void onClick(View v) { showLayer(true, afterDraw); }
            }));
        } else {
            row.addView(btn("Выбрать", 0xFF1F9D55, new View.OnClickListener() {
                @Override public void onClick(View v) { showLayer(true, afterDraw); }
            }));
        }
        row.addView(btn("Отмена", 0xFF3A4157, new View.OnClickListener() {
            @Override public void onClick(View v) { removeViews(); res.done(null); }
        }));
        box.addView(row);
        banner = box;
        WindowManager.LayoutParams lp = params(false);
        lp.gravity = Gravity.TOP;
        try { wm.addView(banner, lp); } catch (RuntimeException e) { Logger.log("picker", "не удалось показать подсказку: " + e); banner = null; res.done(null); }
    }

    private void showBannerPoint(String hint, final Result res) {
        float d = svc.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(svc);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(bannerBg(d));
        box.setPadding((int) (12 * d), (int) (36 * d), (int) (12 * d), (int) (8 * d));
        TextView t = new TextView(svc);
        t.setText(hint + "\n\nОткройте нужный экран игры и нажмите «Выбрать».");
        t.setTextColor(Color.WHITE);
        t.setTextSize(14);
        box.addView(t);
        LinearLayout row = new LinearLayout(svc);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(btn("Выбрать", 0xFF1F9D55, new View.OnClickListener() {
            @Override public void onClick(View v) { showLayer(false, res); }
        }));
        row.addView(btn("Отмена", 0xFF3A4157, new View.OnClickListener() {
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

    // ---------- подгонка по пикселям ----------
    private void showAdjust(String hint, double[] zone, int[] grid, Result res) {
        removeViews();
        final DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        layer = new Adjust(svc, dm, zone, grid, hint, res);
        WindowManager.LayoutParams lp = params(true);
        try { wm.addView(layer, lp); } catch (RuntimeException e) { Logger.log("picker", "не удалось показать подгонку: " + e); layer = null; res.done(null); }
    }

    /**
     * Рамка зоны (и сетка) поверх игры и панель со стрелками: выбираем, что двигать (всё / левый / правый / верхний /
     * нижний край), шаг в пикселях и жмём стрелки — удержание повторяет. Панель можно перетащить за заголовок или свернуть.
     */
    private final class Adjust extends FrameLayout {
        private final DisplayMetrics dm;
        private final float d;
        private final Result res;
        private final float[] z = new float[4];     // x1, y1, x2, y2 в пикселях экрана
        private int rows, cols, sel, step = 5;
        private final boolean hasGrid;
        private final DrawView draw;
        private final LinearLayout panel, body;
        private final TextView info, rowsText, colsText;
        private final TextView[] chips = new TextView[5], steps = new TextView[3];
        private final TextView up, down, left, right;
        private final String hint;

        Adjust(Context c, DisplayMetrics dm, double[] zone, int[] grid, String hint, Result res) {
            super(c);
            this.dm = dm;
            this.d = dm.density;
            this.res = res;
            this.hint = hint;
            z[0] = (float) (zone[0] * dm.widthPixels);
            z[1] = (float) (zone[1] * dm.heightPixels);
            z[2] = (float) (zone[2] * dm.widthPixels);
            z[3] = (float) (zone[3] * dm.heightPixels);
            hasGrid = grid != null;
            rows = hasGrid ? Math.max(1, grid[0]) : 0;
            cols = hasGrid ? Math.max(1, grid[1]) : 0;
            draw = new DrawView(c);
            addView(draw, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            panel = new LinearLayout(c);
            panel.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xF0151A26);
            bg.setCornerRadius(14 * d);
            bg.setStroke((int) Math.max(1, d), 0x40FFFFFF);
            panel.setBackground(bg);
            panel.setPadding(i(8), i(4), i(8), i(8));

            // заголовок: за него панель перетаскивается
            LinearLayout head = new LinearLayout(c);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);
            TextView title = label("✥  Подгонка зоны  (тяните за заголовок)", 13, 0xFFB0BEC5);
            head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            final TextView fold = label("▾", 22, Color.WHITE);
            fold.setPadding(i(14), i(2), i(6), i(2));
            head.addView(fold);
            panel.addView(head);
            installDrag(head);

            body = new LinearLayout(c);
            body.setOrientation(LinearLayout.VERTICAL);
            panel.addView(body);
            fold.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    boolean show = body.getVisibility() != View.VISIBLE;
                    body.setVisibility(show ? View.VISIBLE : View.GONE);
                    fold.setText(show ? "▾" : "▴");
                }
            });

            info = label("", 13, 0xFFFFF59D);
            info.setTypeface(Typeface.MONOSPACE);
            body.addView(info);

            // что двигаем
            LinearLayout chipRow = new LinearLayout(c);
            chipRow.setOrientation(LinearLayout.HORIZONTAL);
            String[] names = {"Всё", "← Лево", "Право →", "↑ Верх", "Низ ↓"};
            for (int k = 0; k < 5; k++) {
                final int kk = k;
                chips[k] = chip(names[k], new OnClickListener() { @Override public void onClick(View v) { sel = kk; refresh(); } });
                chipRow.addView(chips[k]);
            }
            body.addView(chipRow);

            // стрелки: в один ряд, поровну — ни одна не может уехать за край панели
            LinearLayout arrows = new LinearLayout(c);
            arrows.setOrientation(LinearLayout.HORIZONTAL);
            left = arrow("←", -1, 0);
            up = arrow("↑", 0, -1);
            down = arrow("↓", 0, 1);
            right = arrow("→", 1, 0);
            arrows.addView(left, arrowLp());
            arrows.addView(up, arrowLp());
            arrows.addView(down, arrowLp());
            arrows.addView(right, arrowLp());
            body.addView(arrows);

            // шаг
            LinearLayout stepRow = new LinearLayout(c);
            stepRow.setOrientation(LinearLayout.HORIZONTAL);
            stepRow.setGravity(Gravity.CENTER_VERTICAL);
            stepRow.addView(label("Шаг, px", 12, 0xFFB0BEC5));
            final int[] sv = {1, 5, 20};
            for (int k = 0; k < 3; k++) {
                final int v = sv[k];
                steps[k] = chip(String.valueOf(v), new OnClickListener() { @Override public void onClick(View x) { step = v; refresh(); } });
                stepRow.addView(steps[k]);
            }
            body.addView(stepRow);

            // сетка поля
            if (hasGrid) {
                rowsText = label("", 15, Color.WHITE);
                colsText = label("", 15, Color.WHITE);
                LinearLayout gridRow = new LinearLayout(c);
                gridRow.setOrientation(LinearLayout.HORIZONTAL);
                gridRow.addView(stepper("Строк", rowsText, true), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                gridRow.addView(stepper("Столбцов", colsText, false), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                body.addView(gridRow);
            } else {
                rowsText = colsText = null;
            }

            // кнопки
            LinearLayout act = new LinearLayout(c);
            act.setOrientation(LinearLayout.HORIZONTAL);
            act.addView(wide("Готово", 0xFF1F9D55, new OnClickListener() { @Override public void onClick(View v) { finish(); } }));
            act.addView(wide("Заново", 0xFF2B3347, new OnClickListener() {
                @Override public void onClick(View v) {
                    Picker.this.removeViews();
                    final boolean g = hasGrid;
                    final int r0 = rows, c0 = cols;
                    showLayer(true, new Result() {
                        @Override public void done(double[] v) {
                            if (v == null) { res.done(null); return; }
                            showAdjust(Adjust.this.hint, v, g ? new int[]{r0, c0} : null, res);
                        }
                    });
                }
            }));
            act.addView(wide("Отмена", 0xFF3A4157, new OnClickListener() { @Override public void onClick(View v) { Picker.this.removeViews(); res.done(null); } }));
            body.addView(act);

            // панель — у той кромки экрана, что дальше от зоны
            boolean zoneLow = (z[1] + z[3]) / 2 > dm.heightPixels / 2f;
            FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                (zoneLow ? Gravity.TOP : Gravity.BOTTOM) | Gravity.CENTER_HORIZONTAL);
            plp.setMargins(i(8), zoneLow ? i(40) : i(8), i(8), i(zoneLow ? 8 : 24));
            addView(panel, plp);
            refresh();
        }

        private int i(float v) { return (int) (v * d); }

        private TextView label(String t, float sp, int color) {
            TextView v = new TextView(getContext());
            v.setText(t);
            v.setTextColor(color);
            v.setTextSize(sp);
            v.setPadding(i(2), i(3), i(2), i(3));
            return v;
        }

        private TextView chip(String t, OnClickListener l) {
            TextView v = label(t, 13, Color.WHITE);
            v.setGravity(Gravity.CENTER);
            v.setPadding(i(6), i(9), i(6), i(9));
            v.setOnClickListener(l);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            p.setMargins(i(2), i(2), i(2), i(2));
            v.setLayoutParams(p);
            return v;
        }

        private TextView wide(String t, int color, OnClickListener l) {
            TextView v = btn(t, color, l);
            v.setTextSize(14);
            return v;
        }

        private LinearLayout.LayoutParams arrowLp() {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, i(52), 1);
            p.setMargins(i(3), i(3), i(3), i(3));
            return p;
        }

        /** Стрелка: нажатие — один шаг, удержание — повтор. */
        private TextView arrow(String t, final int dx, final int dy) {
            final TextView v = label(t, 26, Color.WHITE);
            v.setTypeface(Typeface.DEFAULT_BOLD);
            v.setGravity(Gravity.CENTER);
            GradientDrawable b = new GradientDrawable();
            b.setColor(0xFF3949AB);
            b.setCornerRadius(8 * d);
            v.setBackground(b);
            final Runnable[] rep = new Runnable[1];
            rep[0] = new Runnable() {
                @Override public void run() { nudge(dx, dy); main.postDelayed(rep[0], 70); }
            };
            v.setOnTouchListener(new OnTouchListener() {
                @Override public boolean onTouch(View x, MotionEvent e) {
                    switch (e.getActionMasked()) {
                        case MotionEvent.ACTION_DOWN:
                            nudge(dx, dy);
                            main.postDelayed(rep[0], 380);
                            return true;
                        case MotionEvent.ACTION_UP:
                        case MotionEvent.ACTION_CANCEL:
                            main.removeCallbacks(rep[0]);
                            return true;
                        default:
                            return true;
                    }
                }
            });
            return v;
        }

        private LinearLayout stepper(String name, final TextView value, final boolean isRows) {
            LinearLayout r = new LinearLayout(getContext());
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setGravity(Gravity.CENTER_VERTICAL);
            TextView n = label(name, 11.5f, 0xFFB0BEC5);
            r.addView(n, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            TextView minus = chip("−", new OnClickListener() { @Override public void onClick(View v) { grid(isRows, -1); } });
            TextView plus = chip("+", new OnClickListener() { @Override public void onClick(View v) { grid(isRows, 1); } });
            minus.setLayoutParams(new LinearLayout.LayoutParams(i(34), ViewGroup.LayoutParams.WRAP_CONTENT));
            plus.setLayoutParams(new LinearLayout.LayoutParams(i(34), ViewGroup.LayoutParams.WRAP_CONTENT));
            value.setGravity(Gravity.CENTER);
            r.addView(minus);
            r.addView(value, new LinearLayout.LayoutParams(i(26), ViewGroup.LayoutParams.WRAP_CONTENT));
            r.addView(plus);
            return r;
        }

        private void installDrag(View handle) {
            handle.setOnTouchListener(new OnTouchListener() {
                float sx, sy, tx, ty;
                @Override public boolean onTouch(View v, MotionEvent e) {
                    switch (e.getActionMasked()) {
                        case MotionEvent.ACTION_DOWN:
                            sx = e.getRawX(); sy = e.getRawY(); tx = panel.getTranslationX(); ty = panel.getTranslationY();
                            return true;
                        case MotionEvent.ACTION_MOVE:
                            panel.setTranslationX(tx + e.getRawX() - sx);
                            panel.setTranslationY(ty + e.getRawY() - sy);
                            return true;
                        default:
                            return true;
                    }
                }
            });
        }

        private void grid(boolean isRows, int delta) {
            if (isRows) rows = Math.max(1, Math.min(30, rows + delta));
            else cols = Math.max(1, Math.min(30, cols + delta));
            refresh();
        }

        /** Сдвиг по стрелке: край (или вся зона) на step пикселей. */
        void nudge(int dx, int dy) {
            float min = 20 * d, W = dm.widthPixels, H = dm.heightPixels;
            float sx = dx * step, sy = dy * step;
            switch (sel) {
                case 0: {
                    float w = z[2] - z[0], h = z[3] - z[1];
                    z[0] = Math.max(0, Math.min(W - w, z[0] + sx));
                    z[1] = Math.max(0, Math.min(H - h, z[1] + sy));
                    z[2] = z[0] + w;
                    z[3] = z[1] + h;
                    break;
                }
                case 1: z[0] = Math.max(0, Math.min(z[2] - min, z[0] + sx)); break;
                case 2: z[2] = Math.max(z[0] + min, Math.min(W, z[2] + sx)); break;
                case 3: z[1] = Math.max(0, Math.min(z[3] - min, z[1] + sy)); break;
                default: z[3] = Math.max(z[1] + min, Math.min(H, z[3] + sy)); break;
            }
            refresh();
        }

        private void paintChip(TextView v, boolean on) {
            GradientDrawable b = new GradientDrawable();
            b.setColor(on ? 0xFFEF6C00 : 0xFF2B3347);
            b.setCornerRadius(8 * d);
            v.setBackground(b);
        }

        private void dim(TextView v, boolean on) { v.setAlpha(on ? 1f : 0.3f); }

        void refresh() {
            for (int k = 0; k < 5; k++) paintChip(chips[k], k == sel);
            int[] sv = {1, 5, 20};
            for (int k = 0; k < 3; k++) paintChip(steps[k], sv[k] == step);
            dim(up, sel == 0 || sel == 3 || sel == 4);
            dim(down, sel == 0 || sel == 3 || sel == 4);
            dim(left, sel == 0 || sel == 1 || sel == 2);
            dim(right, sel == 0 || sel == 1 || sel == 2);
            float w = z[2] - z[0], h = z[3] - z[1];
            StringBuilder b = new StringBuilder();
            b.append("x ").append(Math.round(z[0])).append("…").append(Math.round(z[2]))
                .append("  y ").append(Math.round(z[1])).append("…").append(Math.round(z[3]))
                .append("\n").append(Math.round(w)).append("×").append(Math.round(h)).append(" px");
            if (hasGrid) b.append("   ячейка ").append(String.format("%.1f×%.1f", w / cols, h / rows));
            info.setText(b.toString());
            if (rowsText != null) { rowsText.setText(String.valueOf(rows)); colsText.setText(String.valueOf(cols)); }
            draw.invalidate();
        }

        private void finish() {
            double W = dm.widthPixels, H = dm.heightPixels;
            double[] v = hasGrid
                ? new double[]{z[0] / W, z[1] / H, z[2] / W, z[3] / H, rows, cols}
                : new double[]{z[0] / W, z[1] / H, z[2] / W, z[3] / H};
            Picker.this.removeViews();
            res.done(v);
        }

        private final class DrawView extends View {
            private final Paint p = new Paint();
            DrawView(Context c) {
                super(c);
                p.setAntiAlias(false);
            }
            @Override protected void onDraw(Canvas c) {
                toScreen(this, c);
                Paint f = new Paint();
                f.setColor(0x1800E676);
                c.drawRect(z[0], z[1], z[2], z[3], f);
                drawZone(c, p, z[0], z[1], z[2], z[3], rows, cols, sel, d);
                drawArrow(c, p, z[0], z[1], z[2], z[3], arrow, d);
            }
        }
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
            toScreen(this, c);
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
