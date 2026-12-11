package ru.duckauto.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Окна наград «по виду»: крупная жёлтая кнопка («Забрать») и белый крестик закрытия. Порт из скрипта.
 * Размеры считаются в долях кадра, поэтому от разрешения не зависят. Работает на кадре {@link Frame}.
 */
public final class Rewards {
    private Rewards() {}

    /** Найденная кнопка или крестик; координаты — экран, пиксели. */
    public static final class Hit {
        public final boolean button;
        public final double x, y, w, h;
        Hit(boolean button, double x, double y, double w, double h) { this.button = button; this.x = x; this.y = y; this.w = w; this.h = h; }
    }

    private interface Test { boolean ok(int r, int g, int b); }

    private static final class Blob { int id, x0, x1, y0, y1, n; }

    private static final class Labels {
        final int[] lab;
        final List<Blob> blobs = new ArrayList<>();
        Labels(int n) { lab = new int[n]; }
    }

    private static Labels label(int[] arr, int w, int h, int y0, int y1, Test test) {
        Labels L = new Labels(w * h);
        int[] stack = new int[1024];
        for (int y = y0; y < y1; y++) {
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                if (L.lab[i] != 0) continue;
                int c = arr[i];
                if (!test.ok((c >> 16) & 255, (c >> 8) & 255, c & 255)) { L.lab[i] = -1; continue; }
                Blob b = new Blob();
                b.id = L.blobs.size() + 1;
                b.x0 = b.x1 = x;
                b.y0 = b.y1 = y;
                L.blobs.add(b);
                L.lab[i] = b.id;
                int sp = 0;
                stack[sp++] = i;
                while (sp > 0) {
                    int p = stack[--sp], px = p % w, py = p / w;
                    b.n++;
                    if (px < b.x0) b.x0 = px;
                    if (px > b.x1) b.x1 = px;
                    if (py < b.y0) b.y0 = py;
                    if (py > b.y1) b.y1 = py;
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dx = -1; dx <= 1; dx++) {
                            int qx = px + dx, qy = py + dy;
                            if (qx < 0 || qy < y0 || qx >= w || qy >= y1) continue;
                            int q = qy * w + qx;
                            if (L.lab[q] != 0) continue;
                            int cc = arr[q];
                            if (test.ok((cc >> 16) & 255, (cc >> 8) & 255, cc & 255)) {
                                L.lab[q] = b.id;
                                if (sp == stack.length) stack = java.util.Arrays.copyOf(stack, sp * 2);
                                stack[sp++] = q;
                            } else L.lab[q] = -1;
                        }
                    }
                }
            }
        }
        return L;
    }

    /** Кнопка: жёлтый прямоугольник шире 25 % кадра, высотой 3,5–9 %, заполнен почти полностью. Координаты в пикселях массива. */
    static double[] findButton(int[] arr, int w, int h, boolean band) {
        int y0 = band ? (int) Math.floor(h * 0.68) : (int) Math.floor(h * 0.2), y1 = band ? (int) Math.floor(h * 0.97) : h;
        Labels L = label(arr, w, h, y0, y1, new Test() {
            @Override public boolean ok(int r, int g, int b) { return r >= 225 && g >= 180 && g <= 235 && b <= 130 && r - b >= 110; }
        });
        final int rowH = Math.max(1, (int) Math.round(0.04 * h));
        List<double[]> cands = new ArrayList<>();
        for (Blob b : L.blobs) {
            int bw = b.x1 - b.x0 + 1, bh = b.y1 - b.y0 + 1;
            if (bw < 0.25 * w || bh < 0.035 * h || bh > 0.09 * h) continue;
            if (b.n / (double) (bw * bh) < 0.85) continue;
            cands.add(new double[]{(b.x0 + b.x1 + 1) / 2.0, (b.y0 + b.y1 + 1) / 2.0, bw, bh});
        }
        if (cands.isEmpty()) return null;
        // сверху вниз, в одном ряду — слева направо (слева «Забрать», справа обычно «Ещё…»)
        Collections.sort(cands, new Comparator<double[]>() {
            @Override public int compare(double[] a, double[] b) {
                long ra = Math.round(a[1] / rowH), rb = Math.round(b[1] / rowH);
                return ra != rb ? Long.compare(ra, rb) : Double.compare(a[0], b[0]);
            }
        });
        return cands.get(0);
    }

    /** Крестик: тонкий белый «X» размером 2,5–7 % ширины. arr — фрагмент кадра, fullW — ширина всего кадра. */
    static double[] findCross(int[] arr, final int w, int h, int fullW) {
        final Labels L = label(arr, w, h, 0, h, new Test() {
            @Override public boolean ok(int r, int g, int b) { return r >= 235 && g >= 235 && b >= 235; }
        });
        for (Blob b : L.blobs) {
            int bw = b.x1 - b.x0 + 1, bh = b.y1 - b.y0 + 1;
            if (bw < 0.025 * fullW || bw > 0.07 * fullW || bh < 0.025 * fullW || bh > 0.07 * fullW) continue;
            double ratio = bw / (double) bh;
            if (ratio < 0.75 || ratio > 1.33) continue;
            double fill = b.n / (double) (bw * bh);
            if (fill < 0.12 || fill > 0.55) continue;
            if (!has(L, w, h, b, 0.12, 0.12, 1) || !has(L, w, h, b, 0.88, 0.12, 1) || !has(L, w, h, b, 0.12, 0.88, 1)
                || !has(L, w, h, b, 0.88, 0.88, 1) || !has(L, w, h, b, 0.5, 0.5, 1)) continue;
            if (has(L, w, h, b, 0.5, 0.06, 0) || has(L, w, h, b, 0.5, 0.94, 0) || has(L, w, h, b, 0.06, 0.5, 0) || has(L, w, h, b, 0.94, 0.5, 0)) continue;
            return new double[]{(b.x0 + b.x1 + 1) / 2.0, (b.y0 + b.y1 + 1) / 2.0, bw, bh};
        }
        return null;
    }

    private static boolean has(Labels L, int w, int h, Blob bl, double fx, double fy, int tol) {
        int cx = (int) Math.round(bl.x0 + fx * (bl.x1 - bl.x0)), cy = (int) Math.round(bl.y0 + fy * (bl.y1 - bl.y0));
        for (int dy = -tol; dy <= tol; dy++) {
            for (int dx = -tol; dx <= tol; dx++) {
                int qx = cx + dx, qy = cy + dy;
                if (qx >= 0 && qy >= 0 && qx < w && qy < h && L.lab[qy * w + qx] == bl.id) return true;
            }
        }
        return false;
    }

    /**
     * Ищет на кадре «Забрать» или крестик. band — только нижняя полоса, где бывают кнопки (быстро); без band ещё и крестик
     * в правом верхнем углу под шапкой. null — ничего не найдено.
     */
    public static Hit find(Frame f, boolean band) {
        // кнопку ищем на кадре, уменьшенном ещё вдвое: она крупная
        int sw = Math.max(1, f.w / 2), sh = Math.max(1, f.h / 2);
        int[] small = new int[sw * sh];
        for (int y = 0; y < sh; y++) for (int x = 0; x < sw; x++) small[y * sw + x] = f.px[Math.min(f.h - 1, y * 2) * f.w + Math.min(f.w - 1, x * 2)];
        double[] b = findButton(small, sw, sh, band);
        double kx = f.screenW / (double) sw, ky = f.screenH / (double) sh;
        if (b != null) return new Hit(true, b[0] * kx, b[1] * ky, b[2] * kx, b[3] * ky);
        if (band) return null;
        int rx = (int) Math.round(f.w * 0.76), ry = (int) Math.round(f.h * 0.11), rw = f.w - rx, rh = Math.min((int) Math.round(f.h * 0.23), f.h - ry);
        if (rw < 4 || rh < 4) return null;
        int[] clip = new int[rw * rh];
        for (int y = 0; y < rh; y++) System.arraycopy(f.px, (ry + y) * f.w + rx, clip, y * rw, rw);
        double[] c = findCross(clip, rw, rh, f.w);
        if (c == null) return null;
        double fx = f.screenW / (double) f.w, fy = f.screenH / (double) f.h;
        return new Hit(false, (rx + c[0]) * fx, (ry + c[1]) * fy, c[2] * fx, c[3] * fy);
    }
}
