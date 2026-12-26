package ru.duckauto.app;

import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import ru.duckauto.core.Bot;
import ru.duckauto.core.Cfg;

/**
 * Плавающая панель поверх игры: ▶/⏸, ■, режим, настройки, перетаскивание. «◂» сворачивает её в маленькую стрелку у края экрана
 * (касание стрелки разворачивает, стрелку можно перетащить), «✕» закрывает совсем — вернуть можно из приложения.
 * Окно типа «overlay службы спецвозможностей» — отдельное разрешение «поверх других окон» не нужно.
 */
final class Panel {
    private static final String[] MODES = {Bot.FEED, Bot.ADS, Bot.MERGE, Bot.OPEN};
    private static final String[] MODE_ICONS = {"🍽", "📺", "🧩", "🎁"};

    private final DuckService svc;
    private final Cfg cfg;
    private final Bot bot;
    private final WindowManager wm;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final float density;

    private LinearLayout root, row, row2, row3;
    private TextView status, handle, bMode, bSnap, bName, bSort, bPlay, bStop, bMenu, bMin, bClose, arrow, cMerges, cQueue, cTime, cTour;
    private PanelDialog dlg;
    private boolean resumeAfter;   // бот стоял на паузе из-за открытого окна панели — после закрытия продолжаем
    private WindowManager.LayoutParams lp;
    private volatile int[] rect;
    private boolean added, collapsed, visible = true, closed, fitAfterLayout;
    private boolean right;   // стрелка у правого края
    private boolean keepOn;

    Panel(DuckService svc, Cfg cfg, Bot bot) {
        this.svc = svc;
        this.cfg = cfg;
        this.bot = bot;
        this.wm = (WindowManager) svc.getSystemService(android.content.Context.WINDOW_SERVICE);
        this.density = svc.getResources().getDisplayMetrics().density;
        this.collapsed = cfg.b("panelArrow");
        this.right = "r".equals(cfg.s("panelSide"));
    }

    private int dp(float v) { return (int) (v * density + 0.5f); }

    private DisplayMetrics screen() {
        DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        return dm;
    }

    int[] rect() { return visible && !closed ? rect : null; }

    // ---------- построение ----------
    private static GradientDrawable round(int color, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(r);
        return g;
    }

    /** Корпус панели: тёмное стекло с тонкой рамкой; при работе рамка зелёная, на паузе жёлтая. */
    private GradientDrawable panelBg(boolean run, boolean pause) {
        GradientDrawable g = round(0xEB151A26, dp(16));
        if (run) g.setStroke(dp(2), pause ? 0xFFFFC62B : 0xFF3DD68C);
        else g.setStroke(Math.max(1, dp(1)), 0x33FFFFFF);
        return g;
    }

    private TextView button(String text, int bg, View.OnClickListener l) {
        TextView v = new TextView(svc);
        v.setText(text);
        v.setTextSize(15);
        v.setTextColor(Color.WHITE);
        v.setGravity(Gravity.CENTER);
        v.setMinWidth(dp(38));
        v.setMinHeight(dp(36));
        v.setPadding(dp(6), dp(3), dp(6), dp(3));
        v.setBackground(Ui.ripple(round(bg, dp(12)), dp(12), 0x33FFFFFF));
        v.setOnClickListener(l);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        p.setMargins(dp(2), dp(2), dp(2), dp(2));
        v.setLayoutParams(p);
        return v;
    }

    void show() {
        main.post(new Runnable() {
            @Override public void run() { build(); }
        });
    }

    private void build() {
        if (added) return;
        root = new LinearLayout(svc);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(4), dp(4), dp(4), dp(4));
        root.setBackground(panelBg(false, false));
        root.setAlpha((float) Math.max(0.3, Math.min(1.0, cfg.d("panelAlpha"))));

        row = new LinearLayout(svc);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        handle = button("⋮⋮", 0xFF2B3347, null);
        bMode = button(MODE_ICONS[modeIndex()], 0xFF2B3347, new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (bot.isRunning()) { bot.dev.toast("Сначала остановите ■"); return; }
                int i = (modeIndex() + 1) % MODES.length;
                cfg.set("mode", MODES[i]);
                update();
                status.setText(Bot.modeName(MODES[i]) + ": нажмите ▶");
            }
        });
        bMode.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                modeMenu();
                return true;
            }
        });
        bSnap = button("📷 Снять поле", 0xFF2B3347, new View.OnClickListener() {
            @Override public void onClick(View v) { snapField(false); }
        });
        bName = button("🏷 Названия", 0xFF2B3347, new View.OnClickListener() {
            @Override public void onClick(View v) { snapField(true); }
        });
        bSort = button("🧹 Порядок", 0xFF2B3347, new View.OnClickListener() {
            @Override public void onClick(View v) { sortField(); }
        });
        bPlay = button("▶", 0xFF1F9D55, new View.OnClickListener() {
            @Override public void onClick(View v) { onPlay(); }
        });
        bStop = button("■", 0xFFD64545, new View.OnClickListener() {
            @Override public void onClick(View v) { bot.stop("остановлено вами"); }
        });
        bMenu = button("☰", 0xFF2B3347, new View.OnClickListener() {
            @Override public void onClick(View v) {
                Engine e = Engine.get();
                if (e != null) e.openApp();
            }
        });
        bMin = button("◂", 0xFF2B3347, new View.OnClickListener() {
            @Override public void onClick(View v) { collapse(); }
        });
        bMin.setMinWidth(dp(34));
        bClose = button("✕", 0xFF4A2B33, new View.OnClickListener() {
            @Override public void onClick(View v) { close(); }
        });
        bClose.setMinWidth(dp(34));
        row.addView(handle);
        row.addView(bMode);
        row.addView(bPlay);
        row.addView(bStop);
        row.addView(bMenu);
        row.addView(bMin);
        row.addView(bClose);
        root.addView(row);

        // второй ряд — пока бот стоит: съём поля, автоназвание и (в «Мердже») упорядочивание
        row2 = new LinearLayout(svc);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setGravity(Gravity.CENTER_VERTICAL);
        bSnap.setTextSize(13);
        bName.setTextSize(13);
        row2.addView(bSnap);
        row2.addView(bName);
        bSort.setTextSize(13);
        row2.addView(bSort);
        root.addView(row2);

        // третий ряд — условия остановки мерджа: нажатие открывает окно с кнопками «−/+»
        row3 = new LinearLayout(svc);
        row3.setOrientation(LinearLayout.HORIZONTAL);
        row3.setGravity(Gravity.CENTER_VERTICAL);
        cMerges = chip(new View.OnClickListener() {
            @Override public void onClick(View v) {
                editStop("mStopMerges", "Остановить после соединений", "Столько соединений за этот запуск. Менять можно и во время работы",
                    100000, new int[]{1, 10, 100}, "шт.");
            }
        });
        cQueue = chip(new View.OnClickListener() {
            @Override public void onClick(View v) {
                editStop("mStopQueue", "Остановить, когда в очереди яиц не больше", "Число из надписи «Следующее яйцо и ещё N»",
                    1000000, new int[]{1, 10, 100}, "шт.");
            }
        });
        cTime = chip(new View.OnClickListener() {
            @Override public void onClick(View v) {
                editStop("stopMinutes", "Остановить через", "Минуты с начала запуска",
                    1440, new int[]{1, 10, 60}, "мин");
            }
        });
        row3.addView(cMerges);
        row3.addView(cQueue);
        row3.addView(cTime);
        cTour = chip(new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean on = !cfg.b("mTourAlso");
                cfg.set("mTourAlso", Boolean.valueOf(on));
                updateChips();
                bot.dev.toast(on ? "Сдача заказов турнира включена" : "Сдача заказов турнира выключена");
            }
        });
        row3.addView(cTour);
        root.addView(row3);
        dlg = new PanelDialog(svc);

        status = new TextView(svc);
        status.setTextSize(11.5f);
        status.setTextColor(0xFFCDD3E2);
        status.setMaxLines(5);
        status.setPadding(dp(6), dp(2), dp(6), dp(4));
        status.setMaxWidth(dp(250));
        status.setText("Duck Auto готов. Откройте экран кормления и нажмите ▶");
        root.addView(status);

        // свёрнутая панель: одна маленькая стрелка у края
        arrow = new TextView(svc);
        arrow.setTextSize(22);
        arrow.setTextColor(Color.WHITE);
        arrow.setGravity(Gravity.CENTER);
        arrow.setLayoutParams(new LinearLayout.LayoutParams(dp(30), dp(52)));
        arrow.setVisibility(View.GONE);
        root.addView(arrow);

        setupDrag();
        setupArrow();

        DisplayMetrics dm = screen();
        lp = new WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        double px = cfg.d("panelX"), py = cfg.d("panelY");
        lp.x = px >= 0 ? (int) (px * dm.widthPixels) : dp(8);
        lp.y = py >= 0 ? (int) (py * dm.heightPixels) : (int) (dm.heightPixels * 0.10);
        keepClamped(dm);
        if (collapsed) snapArrow(dm);
        try {
            wm.addView(root, lp);
            added = true;
        } catch (RuntimeException e) {
            Logger.log("panel", "не удалось показать панель: " + e);
            return;
        }
        root.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                if (fitAfterLayout && !collapsed && root.getWidth() > 0) {
                    // только что развернули у края: панель должна целиком уместиться на экране
                    fitAfterLayout = false;
                    DisplayMetrics dm = screen();
                    int nx = Math.max(0, Math.min(dm.widthPixels - root.getWidth(), lp.x));
                    int ny = Math.max(0, Math.min(dm.heightPixels - root.getHeight(), lp.y));
                    if (nx != lp.x || ny != lp.y) {
                        lp.x = nx;
                        lp.y = ny;
                        try { wm.updateViewLayout(root, lp); } catch (RuntimeException ex) { /* окна нет */ }
                    }
                    cfg.set("panelX", Double.valueOf(lp.x / (double) dm.widthPixels));
                    cfg.set("panelY", Double.valueOf(lp.y / (double) dm.heightPixels));
                }
                updateRect();
            }
        });
        update();
    }

    private void keepClamped(DisplayMetrics dm) {
        lp.x = Math.max(0, Math.min(dm.widthPixels - dp(60), lp.x));
        lp.y = Math.max(0, Math.min(dm.heightPixels - dp(60), lp.y));
    }

    private void updateRect() {
        if (root != null && lp != null) rect = new int[]{lp.x, lp.y, root.getWidth(), root.getHeight()};
    }

    private void setupDrag() {
        handle.setOnTouchListener(new View.OnTouchListener() {
            float sx, sy;
            int ox, oy;
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        sx = e.getRawX(); sy = e.getRawY(); ox = lp.x; oy = lp.y;
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        lp.x = ox + (int) (e.getRawX() - sx);
                        lp.y = oy + (int) (e.getRawY() - sy);
                        keepClamped(screen());
                        try { wm.updateViewLayout(root, lp); } catch (RuntimeException ex) { /* окно уже убрано */ }
                        updateRect();
                        return true;
                    }
                    case MotionEvent.ACTION_UP: {
                        DisplayMetrics dm = screen();
                        cfg.set("panelX", Double.valueOf(lp.x / (double) dm.widthPixels));
                        cfg.set("panelY", Double.valueOf(lp.y / (double) dm.heightPixels));
                        return true;
                    }
                    default:
                        return false;
                }
            }
        });
    }

    // ---------- стрелка и закрытие ----------
    /** Стрелка прижимается к левому или правому краю; y — как у панели. */
    private void snapArrow(DisplayMetrics dm) {
        lp.x = right ? dm.widthPixels - dp(30) : 0;
        lp.y = Math.max(0, Math.min(dm.heightPixels - dp(52), lp.y));
    }

    private void collapse() {
        DisplayMetrics dm = screen();
        int w = root.getWidth() > 0 ? root.getWidth() : dp(240);
        right = lp.x + w / 2 > dm.widthPixels / 2;
        collapsed = true;
        cfg.set("panelArrow", Boolean.TRUE);
        cfg.set("panelSide", right ? "r" : "l");
        snapArrow(dm);
        applyState();
        try { wm.updateViewLayout(root, lp); } catch (RuntimeException e) { /* окна нет */ }
        updateRect();
    }

    private void expand() {
        DisplayMetrics dm = screen();
        collapsed = false;
        cfg.set("panelArrow", Boolean.FALSE);
        // у правого края панель выезжает влево: сначала просим «как можно правее», после разметки подгоняем (fitAfterLayout)
        lp.x = right ? dm.widthPixels : dp(4);
        fitAfterLayout = true;
        applyState();
        try { wm.updateViewLayout(root, lp); } catch (RuntimeException e) { /* окна нет */ }
    }

    private void setupArrow() {
        arrow.setOnTouchListener(new View.OnTouchListener() {
            float sx, sy;
            int oy;
            boolean moved;
            @Override public boolean onTouch(View v, MotionEvent e) {
                DisplayMetrics dm = screen();
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        sx = e.getRawX(); sy = e.getRawY(); oy = lp.y; moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (!moved && Math.hypot(e.getRawX() - sx, e.getRawY() - sy) < dp(8)) return true;
                        moved = true;
                        right = e.getRawX() > dm.widthPixels / 2f;
                        lp.y = oy + (int) (e.getRawY() - sy);
                        snapArrow(dm);
                        arrow.setText(right ? "‹" : "›");
                        try { wm.updateViewLayout(root, lp); } catch (RuntimeException ex) { /* окна нет */ }
                        updateRect();
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (moved) {
                            cfg.set("panelSide", right ? "r" : "l");
                            cfg.set("panelY", Double.valueOf(lp.y / (double) dm.heightPixels));
                        } else expand();
                        return true;
                    default:
                        return true;
                }
            }
        });
    }

    /** Закрывает панель совсем; бот при этом продолжает работать. Вернуть — «Показать панель» в приложении. */
    void close() {
        closed = true;
        applyVisibility();
        bot.dev.toast(bot.isRunning()
            ? "Панель закрыта, бот продолжает работать. Остановить и вернуть панель — в приложении Duck Auto"
            : "Панель закрыта. Вернуть: приложение Duck Auto → «Показать панель»");
    }

    /** Снова показывает закрытую панель (развёрнутой). resetPos — вернуть на место по умолчанию (если потерялась). */
    void reopen(final boolean resetPos) {
        main.post(new Runnable() {
            @Override public void run() {
                if (!closed && !resetPos) return;
                closed = false;
                if (resetPos && lp != null) {
                    DisplayMetrics dm = screen();
                    lp.x = dp(8);
                    lp.y = (int) (dm.heightPixels * 0.10);
                    right = false;
                    collapsed = false;
                    cfg.set("panelArrow", Boolean.FALSE);
                    fitAfterLayout = true;
                    try { if (added) wm.updateViewLayout(root, lp); } catch (RuntimeException e) { /* окна нет */ }
                }
                applyVisibility();
                applyState();
            }
        });
    }

    private void applyVisibility() {
        main.post(new Runnable() {
            @Override public void run() { if (root != null) root.setVisibility(visible && !closed ? View.VISIBLE : View.GONE); }
        });
    }

    // ---------- действия ----------
    private int modeIndex() {
        String m = cfg.s("mode");
        for (int i = 0; i < MODES.length; i++) if (MODES[i].equals(m)) return i;
        return 0;
    }

    /** 📷: снять предметы (🏷 — то же, но с автоназванием по карточкам) с поля (как «Снять поле» в приложении) и открыть список найденного. Сама панель на время снимка прячется. */
    private void snapField(final boolean name) {
        final Engine e = Engine.get();
        if (e == null) return;
        if (bot.isRunning()) { bot.dev.toast("Сначала остановите ■, потом снимайте поле"); return; }
        if (cfg.zone("mRegion") == null) { bot.dev.toast("Сначала обведите поле: приложение → Мердж → шаг 1"); return; }
        root.setVisibility(View.INVISIBLE);
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    Thread.sleep(450);   // панель успела исчезнуть с экрана
                    ru.duckauto.core.Frame f = e.dev.frame();
                    if (f == null) {
                        bot.dev.toast("Снимок экрана недоступен. Включите «Разрешить захват экрана» на главном экране");
                        return;
                    }
                    if (name) {
                        MergeActivity.autoNameRun(e, f);
                        if (e.cands != null && !e.cands.isEmpty()) e.openMerge();
                        return;
                    }
                    java.util.List<MergeActivity.Cand> out = MergeActivity.candsFrom(e, f);
                    e.cands = out;
                    bot.dev.toast(out.isEmpty() ? "Новых предметов не найдено — всё на поле уже известно" : "Найдено видов: " + out.size());
                    if (!out.isEmpty()) e.openMerge();
                } catch (Exception ex) {
                    Logger.log("merge", "снимок с панели: " + ex);
                    bot.dev.toast("Не получилось: " + ex);
                } finally {
                    main.post(new Runnable() {
                        @Override public void run() { if (root != null) root.setVisibility(visible && !closed ? View.VISIBLE : View.GONE); }
                    });
                }
            }
        }, "duckauto-panel-snap").start();
    }

    /** Окно поверх игры; пока оно открыто, работающий бот ставится на паузу и потом продолжает. */
    private Runnable afterDialog() {
        return new Runnable() {
            @Override public void run() {
                if (resumeAfter) {
                    resumeAfter = false;
                    if (bot.isRunning() && bot.isPaused()) bot.resume();
                }
                update();
            }
        };
    }

    private void holdBot() {
        if (bot.isRunning() && !bot.isPaused()) {
            bot.pause();
            resumeAfter = true;
        }
    }

    private void modeMenu() {
        if (bot.isRunning()) { bot.dev.toast("Сначала остановите ■"); return; }
        String[] labels = new String[MODES.length];
        for (int i = 0; i < MODES.length; i++) labels[i] = MODE_ICONS[i] + "  " + Bot.modeName(MODES[i]);
        dlg.menu("Режим", labels, modeIndex(), new PanelDialog.Pick() {
            @Override public void done(int i) {
                cfg.set("mode", MODES[i]);
                update();
                status.setText(Bot.modeName(MODES[i]) + ": нажмите ▶");
            }
        }, afterDialog());
    }

    private void editStop(final String key, String title, String hint, double max, int[] steps, String unit) {
        holdBot();
        dlg.number(title, hint, cfg.d(key), 0, max, steps, unit, new PanelDialog.Num() {
            @Override public void done(double v) { cfg.set(key, Double.valueOf(v)); }
        }, afterDialog());
    }

    private TextView chip(View.OnClickListener l) {
        TextView v = button("", 0xFF232B3F, l);
        v.setTextSize(12.5f);
        v.setTextColor(0xFFCDD3E2);
        return v;
    }

    private static String lim(double v) { return v > 0 ? String.valueOf((long) v) : "—"; }

    /** Подписи на кнопках условий остановки: во время работы у соединений видно «сделано/предел». */
    private void updateChips() {
        if (cMerges == null) return;
        double m = cfg.d("mStopMerges");
        boolean run = bot.isRunning();
        cMerges.setText("🔁 " + (run && m > 0 ? bot.stats.merges + "/" : "") + lim(m));
        cQueue.setText("🥚 ≤" + lim(cfg.d("mStopQueue")));
        boolean tour = cfg.b("mTourAlso");
        cTour.setText(tour ? "🏆 вкл" : "🏆 выкл");
        cTour.setTextColor(tour ? 0xFF1D2433 : 0xFFCDD3E2);
        cTour.setBackground(Ui.ripple(round(tour ? 0xFFFFC62B : 0xFF232B3F, dp(12)), dp(12), 0x33FFFFFF));
        cTime.setText("⏱ " + lim(cfg.d("stopMinutes")) + (cfg.d("stopMinutes") > 0 ? " мин" : ""));
    }

    /** 🧹: разовая расстановка предметов по порядку; выбранный режим не меняется. */
    private void sortField() {
        if (bot.isRunning()) { bot.dev.toast("Сначала остановите ■"); return; }
        Engine e = Engine.get();
        String p = e != null ? e.start(Bot.SORT) : "Служба не готова";
        if (p != null) status.setText(p);
    }

    private void onPlay() {
        if (!bot.isRunning()) {
            Engine e = Engine.get();
            String p = e != null ? e.start(cfg.s("mode")) : "Служба не готова";
            if (p != null) status.setText(p);
        } else if (bot.isPaused()) bot.resume();
        else bot.pause();
    }

    // ---------- обновление ----------
    void setStatus(final String text) {
        main.post(new Runnable() {
            @Override public void run() {
                if (status != null) status.setText(text);
                if (row3 != null && row3.getVisibility() == View.VISIBLE) updateChips();
            }
        });
    }

    /** Обновить кнопки по состоянию бота (можно из любого потока). */
    void update() {
        main.post(new Runnable() {
            @Override public void run() { applyState(); }
        });
    }

    private void applyState() {
        if (root == null) return;
        boolean run = bot.isRunning(), pause = bot.isPaused();
        bMode.setText(MODE_ICONS[modeIndex()]);
        bMode.setAlpha(run ? 0.4f : 1f);
        boolean merge = Bot.MERGE.equals(cfg.s("mode")) || Bot.OPEN.equals(cfg.s("mode"));
        bSnap.setVisibility(cfg.b("panelSnap") && merge ? View.VISIBLE : View.GONE);
        bName.setVisibility(cfg.b("panelName") && merge ? View.VISIBLE : View.GONE);
        boolean mergeMode = Bot.MERGE.equals(cfg.s("mode"));
        bSort.setVisibility(mergeMode ? View.VISIBLE : View.GONE);
        cTour.setVisibility(mergeMode ? View.VISIBLE : View.GONE);
        row2.setVisibility(!collapsed && !run && merge && (mergeMode || cfg.b("panelSnap") || cfg.b("panelName")) ? View.VISIBLE : View.GONE);
        row3.setVisibility(!collapsed && merge ? View.VISIBLE : View.GONE);
        updateChips();
        bPlay.setText(!run ? "▶" : pause ? "▶" : "❚❚");
        bPlay.setBackground(Ui.ripple(round(!run || pause ? 0xFF1F9D55 : 0xFFFFC62B, dp(12)), dp(12), 0x33FFFFFF));
        bPlay.setTextColor(!run || pause ? Color.WHITE : 0xFF1D2433);
        bStop.setVisibility(run ? View.VISIBLE : View.GONE);
        row.setVisibility(collapsed ? View.GONE : View.VISIBLE);
        status.setVisibility(collapsed ? View.GONE : View.VISIBLE);
        arrow.setVisibility(collapsed ? View.VISIBLE : View.GONE);
        arrow.setText(right ? "‹" : "›");
        // цвет стрелки показывает состояние: серая — стоит, зелёная — работает, жёлтая — пауза
        arrow.setBackground(round(!run ? 0xE62B3347 : pause ? 0xE6FFC62B : 0xE61F9D55, dp(12)));
        // рамка панели показывает состояние: зелёная — работает, жёлтая — пауза
        root.setBackground(collapsed ? null : panelBg(run, pause));
        status.setTextColor(!run ? 0xFFCDD3E2 : pause ? 0xFFFFD66B : 0xFF9FE8B8);
        root.setPadding(collapsed ? 0 : dp(4), collapsed ? 0 : dp(4), collapsed ? 0 : dp(4), collapsed ? 0 : dp(4));
        // Пока бот работает, экран не гаснет
        if (run != keepOn && lp != null && added) {
            keepOn = run;
            if (run) lp.flags |= WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
            else lp.flags &= ~WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
            try { wm.updateViewLayout(root, lp); } catch (RuntimeException e) { /* окна нет */ }
        }
        updateRect();
    }

    void setVisible(final boolean v) {
        main.post(new Runnable() {
            @Override public void run() {
                visible = v;
                if (root != null) root.setVisibility(v && !closed ? View.VISIBLE : View.GONE);
            }
        });
    }

    void remove() {
        main.post(new Runnable() {
            @Override public void run() {
                if (dlg != null) dlg.dismiss();
                if (added && root != null) {
                    try { wm.removeView(root); } catch (RuntimeException e) { /* уже убрано */ }
                    added = false;
                }
            }
        });
    }
}
