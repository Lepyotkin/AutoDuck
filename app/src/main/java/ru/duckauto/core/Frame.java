package ru.duckauto.core;

/**
 * Снимок экрана для распознавания поля мерджа. Кадр может быть меньше экрана (на телефоне — вдвое),
 * поэтому все методы принимают координаты ЭКРАНА в пикселях и сами переводят их в координаты кадра.
 */
public final class Frame {
    public final int w, h;          // размер кадра
    public final int[] px;          // цвета 0xRRGGBB, по строкам
    public final int screenW, screenH;
    /** Номер кадра: растёт с каждым новым снимком. Один и тот же кадр, прочитанный дважды, имеет один номер. */
    public final long seq;

    public Frame(int w, int h, int[] px, int screenW, int screenH, long seq) {
        this.w = w;
        this.h = h;
        this.px = px;
        this.screenW = Math.max(1, screenW);
        this.screenH = Math.max(1, screenH);
        this.seq = seq;
    }

    /** Цвет точки по координатам экрана. */
    public int at(double x, double y) {
        int fx = (int) Math.floor(x * w / screenW), fy = (int) Math.floor(y * h / screenH);
        if (fx < 0) fx = 0; else if (fx >= w) fx = w - 1;
        if (fy < 0) fy = 0; else if (fy >= h) fy = h - 1;
        return px[fy * w + fx];
    }

    /** Вырезка прямоугольника (координаты экрана) в размере кадра — для миниатюр. Возвращает {ширина, высота, пиксели…}. */
    public static final class Crop {
        public final int w, h;
        public final int[] px;
        Crop(int w, int h, int[] px) { this.w = w; this.h = h; this.px = px; }
    }

    public Crop crop(double x1, double y1, double x2, double y2) {
        int a = clamp((int) Math.floor(x1 * w / screenW), 0, w - 1), b = clamp((int) Math.floor(y1 * h / screenH), 0, h - 1);
        int c = clamp((int) Math.ceil(x2 * w / screenW), a + 1, w), d = clamp((int) Math.ceil(y2 * h / screenH), b + 1, h);
        int cw = c - a, ch = d - b;
        int[] out = new int[cw * ch];
        for (int y = 0; y < ch; y++) System.arraycopy(px, (b + y) * w + a, out, y * cw, cw);
        return new Crop(cw, ch, out);
    }

    private static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }
}
