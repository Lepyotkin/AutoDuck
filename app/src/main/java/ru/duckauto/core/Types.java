package ru.duckauto.core;

/** Небольшие значения, которыми обмениваются ядро и Android-слой. */
public final class Types {
    private Types() {}

    /** Надпись на экране: текст и центр в пикселях. */
    public static final class Item {
        public final String t;
        public final double cx, cy;
        public Item(String t, double cx, double cy) { this.t = t; this.cx = cx; this.cy = cy; }
        @Override public String toString() { return t + "@" + Math.round(cx) + "," + Math.round(cy); }
    }

    /** Точка. В конфиге — в долях экрана, при нажатии — в пикселях. */
    public static final class Pt {
        public final double x, y;
        public Pt(double x, double y) { this.x = x; this.y = y; }
    }

    /** Прямоугольник (доли экрана или пиксели — смотря где используется). */
    public static final class Zone {
        public final double x1, y1, x2, y2;
        public Zone(double x1, double y1, double x2, double y2) { this.x1 = x1; this.y1 = y1; this.x2 = x2; this.y2 = y2; }
        public boolean contains(double x, double y) { return x >= x1 && x <= x2 && y >= y1 && y <= y2; }
    }

    /** Размер экрана в пикселях. */
    public static final class Size {
        public final int w, h;
        public Size(int w, int h) { this.w = w; this.h = h; }
    }

    /** Исключение, которым прерывается работа бота, когда его остановили (в тестах и при остановке потока). */
    public static final class Stopped extends RuntimeException {
        private static final long serialVersionUID = 1L;
        public Stopped() { super("stopped", null, false, false); }
    }
}
