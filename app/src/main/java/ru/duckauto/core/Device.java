package ru.duckauto.core;

import java.util.List;
import java.util.regex.Pattern;

import ru.duckauto.core.Types.Item;
import ru.duckauto.core.Types.Size;
import ru.duckauto.core.Types.Zone;

/**
 * Всё, что ядру нужно от телефона. Android-слой реализует это поверх службы спецвозможностей;
 * в тестах — имитация игры. Ядро ни разу не обращается к Android напрямую.
 */
public interface Device {
    long now();

    /** Пауза. Реализация может бросить {@link Types.Stopped}, если поток остановили. */
    void sleep(long ms);

    Size size();

    // ---------- чтение экрана ----------
    /**
     * Надписи (text или contentDescription), подходящие под шаблон. Шаблон проверяется на тексте как есть
     * (регистр учитывается самим шаблоном). Длиннее maxLen — не возвращаются.
     * zone — в пикселях (null — весь экран); поддеревья вне зоны можно не открывать.
     * gameOnly — смотреть только окно игры.
     */
    List<Item> scan(Pattern re, int maxLen, Zone zone, boolean gameOnly);

    /** То же, но без отсева «невидимых» узлов: карусели и веб-вью иногда помечают видимые кнопки как скрытые. */
    default List<Item> scanLoose(Pattern re, int maxLen, Zone zone, boolean gameOnly) { return scan(re, maxLen, zone, gameOnly); }

    /** Быстрая проверка: есть ли на экране надпись по шаблону (для «окно ещё открыто?»). */
    boolean exists(Pattern re, boolean gameOnly);

    // ---------- действия ----------
    /** Нажатие в пикселях. */
    void tap(int x, int y, int pressMs);

    /**
     * Серия нажатий одним жестом: нажатие i начинается через i·(pressMs+gapMs).
     * Элемент null — пропуск (пауза без нажатия). Возвращается, когда жест закончился.
     * false — система отклонила жест, ядро перейдёт на одиночные нажатия.
     */
    boolean tapBatch(int[][] pts, int pressMs, int gapMs);

    void swipe(int x1, int y1, int x2, int y2, int durMs);

    // ---------- снимок экрана ----------
    /**
     * Отпечаток карточки утки: цвета (R,G,B) в сетке 10×10 точек внутри области (доли экрана);
     * 300 чисел. null — снимок недоступен (нет разрешения на захват экрана).
     */
    int[] cardPrint(double x1, double y1, double x2, double y2);

    // ---------- мердж: полный кадр и перетаскивание ----------
    /**
     * Свежий снимок экрана целиком (для распознавания поля мерджа). null — снимки недоступны.
     * Если экран не менялся, можно вернуть прежний кадр с прежним номером.
     */
    default Frame frame() { return null; }

    /** Перетаскивание: палец стоит в начале holdMs, затем за moveMs переходит в конец. */
    default void drag(int x1, int y1, int x2, int y2, int holdMs, int moveMs) {
        swipe(x1, y1, x2, y2, holdMs + moveMs);
    }

    /**
     * Несколько перетаскиваний одним жестом, одно за другим с паузой gapMs. Каждый элемент — {x1, y1, x2, y2}.
     * Возвращается, когда жест закончился. false — система отклонила жест (ядро перейдёт на одиночные).
     */
    default boolean dragBatch(int[][] segs, int holdMs, int moveMs, int gapMs) {
        for (int i = 0; i < segs.length; i++) {
            drag(segs[i][0], segs[i][1], segs[i][2], segs[i][3], holdMs, moveMs);
            if (i + 1 < segs.length && gapMs > 0) sleep(gapMs);
        }
        return true;
    }

    // ---------- состояние телефона ----------
    boolean screenAwake();

    /** Пакет приложения на переднем плане; null/пусто — неизвестно. */
    String foregroundPackage();

    /** Прямоугольник панели управления на экране {x, y, w, h}; null — панели нет. Под ней кликать нельзя. */
    int[] panelRect();

    // ---------- обратная связь ----------
    void status(String text);

    void toast(String text);

    void vibrate(int ms);

    void log(String tag, String message);
}
