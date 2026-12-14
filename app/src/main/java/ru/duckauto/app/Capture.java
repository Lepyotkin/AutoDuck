package ru.duckauto.app;

import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.WindowManager;

import java.nio.ByteBuffer;

import ru.duckauto.core.Frame;

/**
 * Захват экрана через MediaProjection: нужен только для отпечатка карточки утки (после свайпа проверяем,
 * что карточка сменилась). Кадр уменьшен вдвое. Если захвата нет — приложение пробует снимок через службу
 * спецвозможностей (Android 11+), а если и его нет, просто ждёт фиксированное время после свайпа.
 */
final class Capture {
    private static volatile boolean on;
    private static MediaProjection proj;
    private static VirtualDisplay vd;
    private static ImageReader reader;
    private static int fw, fh, screenW, screenH;
    private static long seq;

    static boolean isOn() { return on; }

    static synchronized boolean start(Context ctx, int resultCode, Intent data) {
        stop();
        try {
            MediaProjectionManager m = (MediaProjectionManager) ctx.getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            proj = m.getMediaProjection(resultCode, data);
            if (proj == null) return false;
            Handler h = new Handler(Looper.getMainLooper());
            // Android 14 требует обратного вызова до создания виртуального экрана
            proj.registerCallback(new MediaProjection.Callback() {
                @Override public void onStop() { Capture.stop(); }
            }, h);
            DisplayMetrics dm = new DisplayMetrics();
            ((WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(dm);
            screenW = dm.widthPixels;
            screenH = dm.heightPixels;
            int w = Math.max(2, (dm.widthPixels / 2) & ~1), hh = Math.max(2, (dm.heightPixels / 2) & ~1);
            reader = ImageReader.newInstance(w, hh, PixelFormat.RGBA_8888, 3);
            vd = proj.createVirtualDisplay("duckauto", w, hh, dm.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, h);
            last = null;
            lastAt = 0;
            on = true;
            Logger.log("capture", "захват экрана включён " + w + "×" + hh);
            return true;
        } catch (RuntimeException e) {
            Logger.log("capture", "не удалось включить захват: " + e);
            stop();
            return false;
        }
    }

    static synchronized void stop() {
        boolean was = on;
        on = false;
        try { if (vd != null) vd.release(); } catch (RuntimeException e) { /* уже закрыт */ }
        try { if (reader != null) reader.close(); } catch (RuntimeException e) { /* уже закрыт */ }
        try { if (proj != null) proj.stop(); } catch (RuntimeException e) { /* уже остановлен */ }
        try { if (last != null) last.close(); } catch (RuntimeException e) { /* уже закрыт */ }
        vd = null; reader = null; proj = null; last = null;
        if (was) Logger.log("capture", "захват экрана выключен");
    }

    /** Последний полученный кадр: его буфер читаем на месте, без копирования всего экрана. Закрывается при смене кадра и в stop(). */
    private static Image last;
    private static long lastAt;   // когда очередь кадров читали в последний раз

    /** Берёт самый свежий готовый кадр, если он новее прежнего. true — пришёл новый. Вызывать под замком класса. */
    private static boolean pull() {
        Image n = reader.acquireLatestImage();
        if (n == null) return false;
        if (last != null) last.close();
        last = n;
        fw = n.getWidth();
        fh = n.getHeight();
        seq++;
        return true;
    }

    /**
     * Обновляет last. Пока очередь ImageReader долго не читали, она заполнена УСТАРЕВШИМИ кадрами (первое чтение
     * после паузы отдаёт картинку минутной давности), поэтому после паузы ждём кадр новее — недолго, до ~100 мс.
     * При частом чтении лишних ожиданий нет. true — какой-то кадр есть (если экран не менялся, прежний остаётся верным).
     */
    private static boolean acquire() {
        long t = android.os.SystemClock.uptimeMillis();
        boolean idle = t - lastAt > 250;
        pull();
        if (idle) {
            for (int i = 0; i < 4; i++) {
                try { Thread.sleep(25); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
                if (pull()) break;
            }
        }
        lastAt = android.os.SystemClock.uptimeMillis();
        return last != null;
    }

    /** Цвета в сетке 10×10 точек внутри области (доли экрана): 300 чисел. null — кадра нет. */
    static synchronized int[] print(double x1, double y1, double x2, double y2) {
        if (!on || reader == null) return null;
        try {
            if (!acquire()) return null;
            Image.Plane pl = last.getPlanes()[0];
            ByteBuffer b = pl.getBuffer();
            int stride = pl.getRowStride(), pix = pl.getPixelStride(), lim = b.limit();
            int[] out = new int[300];
            int k = 0;
            for (int gy = 0; gy < 10; gy++) {
                for (int gx = 0; gx < 10; gx++) {
                    int x = (int) Math.floor(fw * (x1 + (x2 - x1) * (gx + 0.5) / 10));
                    int y = (int) Math.floor(fh * (y1 + (y2 - y1) * (gy + 0.5) / 10));
                    x = Math.max(0, Math.min(fw - 1, x));
                    y = Math.max(0, Math.min(fh - 1, y));
                    int off = y * stride + x * pix;
                    if (off + 2 >= lim) return null;
                    out[k++] = b.get(off) & 0xFF;
                    out[k++] = b.get(off + 1) & 0xFF;
                    out[k++] = b.get(off + 2) & 0xFF;
                }
            }
            return out;
        } catch (RuntimeException e) {
            Logger.log("capture", "ошибка чтения кадра: " + e);
            return null;
        }
    }

    /**
     * Последний кадр целиком (вдвое меньше экрана). Если кадров ещё не было — ждёт до waitMs: на неподвижном экране
     * первый кадр может прийти не сразу. null — захват не включён или кадра нет.
     */
    static Frame frame(long waitMs) {
        long end = System.currentTimeMillis() + Math.max(0, waitMs);
        while (true) {
            synchronized (Capture.class) {
                if (!on || reader == null) return null;
                try {
                    if (acquire()) return build();
                } catch (RuntimeException e) {
                    Logger.log("capture", "ошибка чтения кадра: " + e);
                    return null;
                }
            }
            if (System.currentTimeMillis() >= end) return null;
            try { Thread.sleep(40); } catch (InterruptedException e) { throw new ru.duckauto.core.Types.Stopped(); }
        }
    }

    /** Переводит last в Frame (RGB). Построчно копирует буфер в маленький массив — быстрее, чем по байту из direct-буфера. */
    private static Frame build() {
        Image.Plane pl = last.getPlanes()[0];
        ByteBuffer b = pl.getBuffer().duplicate();
        int stride = pl.getRowStride(), pix = pl.getPixelStride();
        int[] px = new int[fw * fh];
        byte[] row = new byte[stride];
        int i = 0;
        for (int y = 0; y < fh; y++) {
            b.position(y * stride);
            b.get(row, 0, Math.min(stride, b.remaining()));
            for (int x = 0, off = 0; x < fw; x++, off += pix) {
                px[i++] = ((row[off] & 0xFF) << 16) | ((row[off + 1] & 0xFF) << 8) | (row[off + 2] & 0xFF);
            }
        }
        return new Frame(fw, fh, px, screenW, screenH, seq);
    }
}
