package ru.duckauto.app;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.app.KeyguardManager;
import android.graphics.Bitmap;
import android.graphics.Path;
import android.graphics.Rect;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import ru.duckauto.core.Cfg;
import ru.duckauto.core.Device;
import ru.duckauto.core.Frame;
import ru.duckauto.core.Types.Item;
import ru.duckauto.core.Types.Size;
import ru.duckauto.core.Types.Stopped;
import ru.duckauto.core.Types.Zone;

/** Телефон для ядра: чтение экрана и жесты через службу спецвозможностей, снимок для отпечатка карточки. */
final class AndroidDevice implements Device {
    private static final int MAX_NODES = 6000, MAX_DEPTH = 60;

    private final DuckService svc;
    private final Cfg cfg;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Executor mainExec = new Executor() {
        @Override public void execute(Runnable r) { main.post(r); }
    };
    private long lastShot, shotSeq;

    AndroidDevice(DuckService svc, Cfg cfg) {
        this.svc = svc;
        this.cfg = cfg;
    }

    // ---------- время ----------
    @Override public long now() { return SystemClock.elapsedRealtime(); }

    @Override public void sleep(long ms) {
        try {
            Thread.sleep(Math.max(0, ms));
        } catch (InterruptedException e) {
            throw new Stopped();
        }
    }

    @Override public Size size() {
        DisplayMetrics dm = new DisplayMetrics();
        ((WindowManager) svc.getSystemService(android.content.Context.WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(dm);
        return new Size(dm.widthPixels, dm.heightPixels);
    }

    // ---------- чтение экрана ----------
    private static final class Scan {
        Pattern re;
        int maxLen;
        Zone zone;
        List<Item> out = new ArrayList<>();
        int nodes;
        final Rect r = new Rect();
        boolean front;   // только то, что реально видно на экране
    }

    private List<AccessibilityNodeInfo> roots(boolean gameOnly) {
        String own = svc.getPackageName();
        String game = cfg.s("gamePkg");
        boolean filter = gameOnly && game != null && game.length() > 0;
        List<AccessibilityNodeInfo> out = new ArrayList<>();
        try {
            List<AccessibilityWindowInfo> ws = svc.getWindows();
            if (ws != null) {
                for (AccessibilityWindowInfo w : ws) {
                    AccessibilityNodeInfo r = w.getRoot();
                    if (accept(r, own, game, filter)) out.add(r);
                }
            }
        } catch (RuntimeException e) {
            Logger.log("scan", "окна недоступны: " + e);
        }
        if (out.isEmpty()) {   // запасной путь: только активное окно
            try {
                AccessibilityNodeInfo r = svc.getRootInActiveWindow();
                if (accept(r, own, game, filter)) out.add(r);
            } catch (RuntimeException e) { /* нет окна */ }
        }
        return out;
    }

    private static boolean accept(AccessibilityNodeInfo r, String own, String game, boolean filter) {
        if (r == null || r.getPackageName() == null) return false;
        String p = r.getPackageName().toString();
        if (p.equals(own)) return false;               // панель и приложение Duck Auto не читаем
        return !filter || p.equals(game);
    }

    @Override public List<Item> scan(Pattern re, int maxLen, Zone zone, boolean gameOnly) {
        return scan(re, maxLen, zone, gameOnly, cfg.b("readFront"));
    }

    @Override public List<Item> scanLoose(Pattern re, int maxLen, Zone zone, boolean gameOnly) {
        return scan(re, maxLen, zone, gameOnly, false);
    }

    private List<Item> scan(Pattern re, int maxLen, Zone zone, boolean gameOnly, boolean front) {
        Scan s = new Scan();
        s.re = re;
        s.maxLen = maxLen;
        s.zone = zone;
        s.front = front;
        for (AccessibilityNodeInfo root : roots(gameOnly)) walk(root, 0, s);
        return s.out;
    }

    @Override public boolean exists(Pattern re, boolean gameOnly) {
        return !scan(re, 400, null, gameOnly).isEmpty();
    }

    private void walk(AccessibilityNodeInfo n, int depth, Scan s) {
        if (n == null || s.nodes++ > MAX_NODES || depth > MAX_DEPTH) return;
        if (s.front && depth > 0 && !n.isVisibleToUser()) return;   // скрыто или перекрыто — вместе со всем поддеревом
        n.getBoundsInScreen(s.r);
        boolean has = !s.r.isEmpty();
        int count = n.getChildCount();
        if (has && s.zone != null && count > 0 && !intersects(s.r, s.zone)) return;   // поддерево целиком вне зоны чтения
        if (has) {
            double cx = s.r.centerX(), cy = s.r.centerY();
            if (s.zone == null || s.zone.contains(cx, cy)) {
                CharSequence t = n.getText(), d = n.getContentDescription();
                add(s, t, cx, cy);
                if (d != null && (t == null || !d.toString().contentEquals(t))) add(s, d, cx, cy);
            }
        }
        for (int i = 0; i < count; i++) {
            AccessibilityNodeInfo ch = n.getChild(i);
            if (ch != null) walk(ch, depth + 1, s);
        }
    }

    private static boolean intersects(Rect r, Zone z) {
        return r.right >= z.x1 && r.left <= z.x2 && r.bottom >= z.y1 && r.top <= z.y2;
    }

    private static void add(Scan s, CharSequence t, double cx, double cy) {
        if (t == null || t.length() == 0 || t.length() > s.maxLen) return;
        String str = t.toString();
        if (s.re.matcher(str).find()) s.out.add(new Item(str, cx, cy));
    }

    // ---------- жесты ----------
    private volatile boolean lastCancelled;
    private int cancelLogs;

    private boolean dispatch(GestureDescription g, long expectMs) {
        final CountDownLatch done = new CountDownLatch(1);
        lastCancelled = false;
        boolean accepted = svc.dispatchGesture(g, new AccessibilityService.GestureResultCallback() {
            @Override public void onCompleted(GestureDescription gd) { done.countDown(); }
            @Override public void onCancelled(GestureDescription gd) { lastCancelled = true; done.countDown(); }
        }, main);
        if (!accepted) return false;
        try {
            done.await(expectMs + 2000, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            throw new Stopped();
        }
        if (lastCancelled && cancelLogs++ < 5) Logger.log("gesture", "жест отменён системой (штрихов: " + g.getStrokeCount() + ")");
        return true;
    }

    private static Path point(int x, int y) {
        Path p = new Path();
        p.moveTo(x, y);
        return p;
    }

    @Override public void tap(int x, int y, int pressMs) {
        int d = Math.max(1, pressMs);
        try {
            GestureDescription.Builder b = new GestureDescription.Builder();
            b.addStroke(new GestureDescription.StrokeDescription(point(x, y), 0, d));
            if (!dispatch(b.build(), d)) Logger.log("gesture", "нажатие отклонено системой");
        } catch (IllegalArgumentException e) {
            Logger.log("gesture", "нажатие: " + e);
        }
    }

    @Override public boolean tapBatch(int[][] pts, int pressMs, int gapMs) {
        int d = Math.max(1, pressMs);
        long step = d + Math.max(0, gapMs);
        try {
            GestureDescription.Builder b = new GestureDescription.Builder();
            int n = 0;
            for (int i = 0; i < pts.length; i++) {
                if (pts[i] == null) continue;
                b.addStroke(new GestureDescription.StrokeDescription(point(pts[i][0], pts[i][1]), i * step, d));
                n++;
            }
            if (n == 0) { sleep(pts.length * step); return true; }
            return dispatch(b.build(), pts.length * step);
        } catch (IllegalArgumentException e) {
            Logger.log("gesture", "пачка нажатий: " + e);
            return false;
        }
    }

    @Override public void swipe(int x1, int y1, int x2, int y2, int durMs) {
        int d = Math.max(50, durMs);
        try {
            Path p = new Path();
            p.moveTo(x1, y1);
            p.lineTo(x2, y2);
            GestureDescription.Builder b = new GestureDescription.Builder();
            b.addStroke(new GestureDescription.StrokeDescription(p, 0, d));
            if (!dispatch(b.build(), d)) Logger.log("gesture", "свайп отклонён системой");
        } catch (IllegalArgumentException e) {
            Logger.log("gesture", "свайп: " + e);
        }
    }

    /** Простое перетаскивание одним штрихом: палец идёт по прямой за moveMs. Несколько таких штрихов можно собрать в один жест. */
    private long addDrag(GestureDescription.Builder b, int x1, int y1, int x2, int y2, long startMs, int moveMs) {
        int mv = Math.max(10, moveMs);
        Path move = new Path();
        move.moveTo(x1, y1);
        move.lineTo(x2, y2);
        b.addStroke(new GestureDescription.StrokeDescription(move, startMs, mv));
        return startMs + mv;
    }

    /**
     * Перетаскивание с удержанием: сначала палец стоит на предмете holdMs, потом идёт к цели. Так Android продолжает касание
     * между двумя жестами: первый (willContinue) держит палец, второй — продолжает его. Пачкой такое не собрать.
     * false — не вышло (система не приняла жест или он отменён).
     */
    private boolean holdDrag(int x1, int y1, int x2, int y2, int holdMs, int moveMs) {
        if (Build.VERSION.SDK_INT < 26) return false;
        try {
            int hold = Math.max(10, holdMs), mv = Math.max(10, moveMs);
            GestureDescription.StrokeDescription s1 = new GestureDescription.StrokeDescription(point(x1, y1), 0, hold, true);
            GestureDescription.Builder b1 = new GestureDescription.Builder();
            b1.addStroke(s1);
            if (!dispatch(b1.build(), hold) || lastCancelled) return false;
            Path move = new Path();
            move.moveTo(x1, y1);
            move.lineTo(x2, y2);
            GestureDescription.Builder b2 = new GestureDescription.Builder();
            b2.addStroke(s1.continueStroke(move, 0, mv, false));
            return dispatch(b2.build(), mv) && !lastCancelled;
        } catch (IllegalArgumentException | IllegalStateException e) {
            Logger.log("gesture", "перетаскивание с удержанием: " + e);
            return false;
        }
    }

    @Override public void drag(int x1, int y1, int x2, int y2, int holdMs, int moveMs) {
        if (holdMs > 0 && holdDrag(x1, y1, x2, y2, holdMs, moveMs)) return;
        try {
            GestureDescription.Builder b = new GestureDescription.Builder();
            long end = addDrag(b, x1, y1, x2, y2, 0, moveMs);
            if (!dispatch(b.build(), end)) Logger.log("gesture", "перетаскивание отклонено системой");
        } catch (IllegalArgumentException e) {
            Logger.log("gesture", "перетаскивание: " + e);
        }
    }

    @Override public boolean dragBatch(int[][] segs, int holdMs, int moveMs, int gapMs) {
        if (holdMs > 0) {
            // удержание не собрать в пачку — тянем по одному
            for (int i = 0; i < segs.length; i++) {
                drag(segs[i][0], segs[i][1], segs[i][2], segs[i][3], holdMs, moveMs);
                if (i + 1 < segs.length && gapMs > 0) sleep(gapMs);
            }
            return true;
        }
        int per = Math.max(1, GestureDescription.getMaxStrokeCount());
        try {
            for (int from = 0; from < segs.length; from += per) {
                GestureDescription.Builder b = new GestureDescription.Builder();
                long t = 0;
                int to = Math.min(segs.length, from + per);
                for (int i = from; i < to; i++) {
                    t = addDrag(b, segs[i][0], segs[i][1], segs[i][2], segs[i][3], t, moveMs);
                    if (i + 1 < to) t += Math.max(0, gapMs);
                }
                if (!dispatch(b.build(), t)) return false;
                if (to < segs.length && gapMs > 0) sleep(gapMs);
            }
            return true;
        } catch (IllegalArgumentException e) {
            Logger.log("gesture", "пачка перетаскиваний: " + e);
            return false;
        }
    }

    // ---------- снимок ----------
    @Override public int[] cardPrint(double x1, double y1, double x2, double y2) {
        int[] p = Capture.print(x1, y1, x2, y2);
        if (p != null || Capture.isOn()) return p;
        if (Build.VERSION.SDK_INT >= 30) return shotPrint(x1, y1, x2, y2);
        return null;
    }

    /** Снимок экрана средствами службы (Android 11+, не чаще раза в треть секунды). null — не вышло. */
    private Bitmap takeShot() {
        if (Build.VERSION.SDK_INT < 30) return null;
        for (int attempt = 0; attempt < 3; attempt++) {
            long wait = 360 - (now() - lastShot);
            if (wait > 0) sleep(wait);
            lastShot = now();
            final CountDownLatch l = new CountDownLatch(1);
            final Object[] res = new Object[2];
            try {
                svc.takeScreenshot(Display.DEFAULT_DISPLAY, mainExec, new AccessibilityService.TakeScreenshotCallback() {
                    @Override public void onSuccess(AccessibilityService.ScreenshotResult r) {
                        try {
                            HardwareBuffer hb = r.getHardwareBuffer();
                            Bitmap hw = Bitmap.wrapHardwareBuffer(hb, r.getColorSpace());
                            if (hw != null) { res[0] = hw.copy(Bitmap.Config.ARGB_8888, false); hw.recycle(); }
                            hb.close();
                        } catch (RuntimeException e) {
                            res[1] = Integer.valueOf(-1);
                        } finally { l.countDown(); }
                    }
                    @Override public void onFailure(int code) { res[1] = Integer.valueOf(code); l.countDown(); }
                });
                if (!l.await(2500, TimeUnit.MILLISECONDS)) return null;
            } catch (InterruptedException e) {
                throw new Stopped();
            } catch (RuntimeException e) {
                return null;
            }
            Bitmap bmp = (Bitmap) res[0];
            if (bmp != null) return bmp;
            Object code = res[1];
            if (code instanceof Integer && ((Integer) code) == AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) {
                sleep(400);
                continue;
            }
            return null;
        }
        return null;
    }

    private int[] shotPrint(double x1, double y1, double x2, double y2) {
        Bitmap bmp = takeShot();
        if (bmp == null) return null;
        int[] out = new int[300];
        int k = 0;
        for (int gy = 0; gy < 10; gy++) {
            for (int gx = 0; gx < 10; gx++) {
                int x = (int) Math.floor(bmp.getWidth() * (x1 + (x2 - x1) * (gx + 0.5) / 10));
                int y = (int) Math.floor(bmp.getHeight() * (y1 + (y2 - y1) * (gy + 0.5) / 10));
                int c = bmp.getPixel(Math.max(0, Math.min(bmp.getWidth() - 1, x)), Math.max(0, Math.min(bmp.getHeight() - 1, y)));
                out[k++] = (c >> 16) & 0xFF;
                out[k++] = (c >> 8) & 0xFF;
                out[k++] = c & 0xFF;
            }
        }
        bmp.recycle();
        return out;
    }

    /** Кадр целиком для мерджа: сначала захват экрана (быстро), иначе снимок через спецвозможности (Android 11+). */
    @Override public Frame frame() {
        Frame f = Capture.frame(700);
        if (f != null || Capture.isOn() && Build.VERSION.SDK_INT < 30) return f;
        Bitmap big = takeShot();
        if (big == null) return null;
        try {
            int sw = big.getWidth(), sh = big.getHeight();
            int w = Math.max(2, sw / 2), h = Math.max(2, sh / 2);
            Bitmap small = Bitmap.createScaledBitmap(big, w, h, true);
            int[] px = new int[w * h];
            small.getPixels(px, 0, w, 0, 0, w, h);
            for (int i = 0; i < px.length; i++) px[i] &= 0xFFFFFF;
            if (small != big) small.recycle();
            Size s = size();
            return new Frame(w, h, px, s.w, s.h, ++shotSeq);
        } finally {
            big.recycle();
        }
    }

    // ---------- состояние телефона ----------
    @Override public boolean screenAwake() {
        try {
            PowerManager pm = (PowerManager) svc.getSystemService(android.content.Context.POWER_SERVICE);
            KeyguardManager km = (KeyguardManager) svc.getSystemService(android.content.Context.KEYGUARD_SERVICE);
            return pm.isInteractive() && !km.isKeyguardLocked();
        } catch (RuntimeException e) {
            return true;
        }
    }

    @Override public String foregroundPackage() {
        String own = svc.getPackageName();
        try {
            List<AccessibilityWindowInfo> ws = svc.getWindows();
            if (ws != null) {
                for (AccessibilityWindowInfo w : ws) {
                    if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                    AccessibilityNodeInfo r = w.getRoot();
                    if (r == null || r.getPackageName() == null) continue;
                    String p = r.getPackageName().toString();
                    if (!p.equals(own)) return p;
                }
            }
            AccessibilityNodeInfo r = svc.getRootInActiveWindow();
            if (r != null && r.getPackageName() != null) return r.getPackageName().toString();
        } catch (RuntimeException e) { /* неизвестно */ }
        return null;
    }

    @Override public int[] panelRect() {
        Engine e = Engine.get();
        return e != null && e.panel != null ? e.panel.rect() : null;
    }

    // ---------- обратная связь ----------
    @Override public void status(String text) {
        Engine e = Engine.get();
        if (e != null && e.panel != null) e.panel.setStatus(text);
    }

    @Override public void toast(final String text) {
        main.post(new Runnable() {
            @Override public void run() { Toast.makeText(svc, text, Toast.LENGTH_LONG).show(); }
        });
    }

    @Override public void vibrate(int ms) {
        try {
            Vibrator v = (Vibrator) svc.getSystemService(android.content.Context.VIBRATOR_SERVICE);
            if (v == null) return;
            if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
            else v.vibrate(ms);
        } catch (RuntimeException e) { /* нет вибромотора или права */ }
    }

    @Override public void log(String tag, String message) { Logger.log(tag, message); }
}
