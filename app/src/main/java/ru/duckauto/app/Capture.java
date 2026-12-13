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
    private static byte[] frame;
    private static int fw, fh, stride, pix, screenW, screenH;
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
            reader = ImageReader.newInstance(w, hh, PixelFormat.RGBA_8888, 2);
            vd = proj.createVirtualDisplay("duckauto", w, hh, dm.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, h);
            frame = null;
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
        vd = null; reader = null; proj = null; frame = null;
        if (was) Logger.log("capture", "захват экрана выключен");
    }

    /** Забирает самый свежий из готовых кадров; true — кадр получен. Вызывать под замком класса. */
    private static boolean pull() {
        Image img = reader.acquireLatestImage();
        if (img == null) return false;
        try {
            Image.Plane p = img.getPlanes()[0];
            ByteBuffer b = p.getBuffer();
            int need = b.remaining();
            if (frame == null || frame.length != need) frame = new byte[need];
            b.get(frame, 0, need);
            stride = p.getRowStride();
            pix = p.getPixelStride();
            fw = img.getWidth();
            fh = img.getHeight();
            seq++;
        } finally { img.close(); }
        return true;
    }

    /**
     * Забирает новый кадр, если он есть. true — есть какой-то кадр (новый или прежний). Вызывать под замком класса.
     * Очередь ImageReader, пока её давно не читали, заполняется и держит УСТАРЕВШИЕ кадры (первое чтение после
     * паузы отдаёт картинку минутной давности). Поэтому читаем несколько раз подряд с короткой паузой, пока идут новые.
     */
    private static boolean acquire() {
        pull();
        for (int i = 0; i < 6; i++) {
            try { Thread.sleep(45); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
            if (!pull()) break;
        }
        // Экран не менялся — новых кадров нет, и последний кадр остаётся верным
        return frame != null;
    }

    /** Цвета в сетке 10×10 точек внутри области (доли экрана): 300 чисел. null — кадра нет. */
    static synchronized int[] print(double x1, double y1, double x2, double y2) {
        if (!on || reader == null) return null;
        try {
            if (!acquire()) return null;
            int[] out = new int[300];
            int k = 0;
            for (int gy = 0; gy < 10; gy++) {
                for (int gx = 0; gx < 10; gx++) {
                    int x = (int) Math.floor(fw * (x1 + (x2 - x1) * (gx + 0.5) / 10));
                    int y = (int) Math.floor(fh * (y1 + (y2 - y1) * (gy + 0.5) / 10));
                    x = Math.max(0, Math.min(fw - 1, x));
                    y = Math.max(0, Math.min(fh - 1, y));
                    int off = y * stride + x * pix;
                    if (off + 2 >= frame.length) return null;
                    out[k++] = frame[off] & 0xFF;
                    out[k++] = frame[off + 1] & 0xFF;
                    out[k++] = frame[off + 2] & 0xFF;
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

    private static Frame build() {
        int[] px = new int[fw * fh];
        byte[] f = frame;
        int i = 0;
        for (int y = 0; y < fh; y++) {
            int off = y * stride;
            for (int x = 0; x < fw; x++, off += pix) {
                px[i++] = ((f[off] & 0xFF) << 16) | ((f[off + 1] & 0xFF) << 8) | (f[off + 2] & 0xFF);
            }
        }
        return new Frame(fw, fh, px, screenW, screenH, seq);
    }
}
