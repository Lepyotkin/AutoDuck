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
 * Плавающая панель поверх игры: ▶/⏸, ■, режим, настройки, свернуть, перетаскивание.
 * Окно типа «overlay службы спецвозможностей» — отдельное разрешение «поверх других окон» не нужно.
 */
final class Panel {
    private static final String[] MODES = {Bot.FEED, Bot.ADS, Bot.COMBO, Bot.MERGE};
    private static final String[] MODE_ICONS = {"🍽", "📺", "🍽+📺", "🧩"};

    private final DuckService svc;
    private final Cfg cfg;
    private final Bot bot;
    private final WindowManager wm;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final float density;

    private LinearLayout root, row;
    private TextView status, handle, bMode, bPlay, bStop, bMenu, bMin;
    private WindowManager.LayoutParams lp;
    private volatile int[] rect;
    private boolean added, mini, visible = true;
    private boolean keepOn;

    Panel(DuckService svc, Cfg cfg, Bot bot) {
        this.svc = svc;
        this.cfg = cfg;
        this.bot = bot;
        this.wm = (WindowManager) svc.getSystemService(android.content.Context.WINDOW_SERVICE);
        this.density = svc.getResources().getDisplayMetrics().density;
        this.mini = cfg.b("panelMini");
    }

    private int dp(float v) { return (int) (v * density + 0.5f); }

    private DisplayMetrics screen() {
        DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        return dm;
    }

    int[] rect() { return visible ? rect : null; }

    // ---------- построение ----------
    private static GradientDrawable round(int color, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(r);
        return g;
    }

    private TextView button(String text, int bg, View.OnClickListener l) {
        TextView v = new TextView(svc);
        v.setText(text);
        v.setTextSize(15);
        v.setTextColor(Color.WHITE);
        v.setGravity(Gravity.CENTER);
        v.setMinWidth(dp(42));
        v.setMinHeight(dp(38));
        v.setPadding(dp(8), dp(4), dp(8), dp(4));
        v.setBackground(round(bg, dp(10)));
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
        root.setBackground(round(0xE61C1B22, dp(14)));
        root.setAlpha((float) Math.max(0.3, Math.min(1.0, cfg.d("panelAlpha"))));

        row = new LinearLayout(svc);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        handle = button("⋮⋮", 0xFF3A3947, null);
        bMode = button(MODE_ICONS[modeIndex()], 0xFF3A3947, new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (bot.isRunning()) { bot.dev.toast("Сначала остановите ■"); return; }
                int i = (modeIndex() + 1) % MODES.length;
                cfg.set("mode", MODES[i]);
                update();
                status.setText(Bot.modeName(MODES[i]) + ": нажмите ▶");
            }
        });
        bPlay = button("▶", 0xFF2E7D32, new View.OnClickListener() {
            @Override public void onClick(View v) { onPlay(); }
        });
        bStop = button("■", 0xFFC62828, new View.OnClickListener() {
            @Override public void onClick(View v) { bot.stop("остановлено вами"); }
        });
        bMenu = button("☰", 0xFF3A3947, new View.OnClickListener() {
            @Override public void onClick(View v) {
                Engine e = Engine.get();
                if (e != null) e.openApp();
            }
        });
        bMin = button("—", 0xFF3A3947, new View.OnClickListener() {
            @Override public void onClick(View v) {
                mini = !mini;
                cfg.set("panelMini", Boolean.valueOf(mini));
                update();
            }
        });
        row.addView(handle);
        row.addView(bMode);
        row.addView(bPlay);
        row.addView(bStop);
        row.addView(bMenu);
        row.addView(bMin);
        root.addView(row);

        status = new TextView(svc);
        status.setTextSize(11.5f);
        status.setTextColor(0xFFE6E6E6);
        status.setMaxLines(5);
        status.setPadding(dp(6), dp(2), dp(6), dp(4));
        status.setMaxWidth(dp(250));
        status.setText("Duck Auto готов. Откройте экран кормления и нажмите ▶");
        root.addView(status);

        setupDrag();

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
        try {
            wm.addView(root, lp);
            added = true;
        } catch (RuntimeException e) {
            Logger.log("panel", "не удалось показать панель: " + e);
            return;
        }
        root.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) { updateRect(); }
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

    // ---------- действия ----------
    private int modeIndex() {
        String m = cfg.s("mode");
        for (int i = 0; i < MODES.length; i++) if (MODES[i].equals(m)) return i;
        return 0;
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
            @Override public void run() { if (status != null) status.setText(text); }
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
        bPlay.setText(!run ? "▶" : pause ? "▶" : "❚❚");
        bPlay.setBackground(round(!run || pause ? 0xFF2E7D32 : 0xFFF9A825, dp(10)));
        bStop.setVisibility(run ? View.VISIBLE : View.GONE);
        bMenu.setVisibility(mini ? View.GONE : View.VISIBLE);
        bMode.setVisibility(mini ? View.GONE : View.VISIBLE);
        bMin.setText(mini ? "+" : "—");
        status.setVisibility(mini ? View.GONE : View.VISIBLE);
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
                if (root != null) root.setVisibility(v ? View.VISIBLE : View.GONE);
            }
        });
    }

    void remove() {
        main.post(new Runnable() {
            @Override public void run() {
                if (added && root != null) {
                    try { wm.removeView(root); } catch (RuntimeException e) { /* уже убрано */ }
                    added = false;
                }
            }
        });
    }
}
