package ru.duckauto.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import java.util.regex.Pattern;

import ru.duckauto.core.Types.Item;
import ru.duckauto.core.Types.Stopped;
import ru.duckauto.core.Types.Zone;

/**
 * Имитация поля мерджа: сетка ячеек с предметами разных типов. Снимок экрана рисуется в половинном размере с шумом,
 * как на телефоне. Одинаковые соседи по типу, у которых есть «следующий», при перетаскивании сливаются: на месте
 * приёмника — следующий тип, на месте взятого — предмет из очереди (или пусто). Несколько кадров после соединения
 * обе ячейки «мигают» — как анимация в игре. Жесты можно терять (dropProb), пачку — отклонять.
 */
public class MergeSim extends SimDevice {
    public final int rows, cols;
    public final int[] board;
    public final Map<Integer, Integer> next = new HashMap<>();   // тип → следующий тип
    public final List<Integer> queue = new ArrayList<>();        // что появляется на месте взятого предмета
    private int qi;
    public double fx1 = 0.05, fy1 = 0.28, fx2 = 0.95, fy2 = 0.28 + 0.90 * 0.5;   // поле (доли экрана)
    public long animMs = 350;
    public double dropProb;                // доля жестов, которые «не дошли» до игры
    public boolean frameOk = true;         // снимки доступны
    public boolean needHold, noHold;       // игра принимает жест только с удержанием / только без него
    public int ignoredDrags, holdDrags;    // жесты, которые игра не приняла; жесты с удержанием
    public long busyUntil;                 // до этого времени симуляции игра «завершает объединения»: плашка сверху, соединения не принимаются
    public int busyRejected;
    public boolean overlay;                // что-то перекрывает поле (окно)
    public int reward;                     // окно награды: 1 — жёлтая кнопка внизу, 2 — крестик справа вверху
    public boolean rewardSticky;           // окно награды не закрывается нажатием
    public String rewardLabel;             // надпись на кнопке (для проверки «это покупка»)
    public int rewardTaps;                 // сколько раз нажали на кнопку/крестик награды
    public boolean rewardCover = true;     // окно награды закрывает поле (иначе поле видно, как при «мелкой» награде)
    public final Map<Integer, String> cardText = new HashMap<>();   // тип → надпись карточки внизу после нажатия на предмет
    public int selIdx = -1;                                        // выбранная нажатием ячейка
    public int queueLeft = -1;             // «СЛЕДУЮЩЕЕ ЯЙЦО И ЕЩЁ N»; −1 — надписи нет
    public int openType = -1, opened;
    public int afterOpenType = 0;          // что остаётся в ячейке после открытия (сундук с таймером)
    public boolean sheetReady = true;      // в окне сундука есть «МОЖНО ОТКРЫТЬ!» и кнопка
    public long openAnimMs = 4000;
    public boolean animNeedsTap;           // анимация открытия кончается только после нажатия на сундук посреди экрана
    public int chestTaps;
    // турнир: полоса заказов над полем — кнопка «СДАТЬ»; у кубка счёт «N/30» (он виден только до вступления в турнир, бот его не читает)
    public int tourOrders;                 // сколько заказов ещё можно сдать
    public boolean tourWorks = true;       // нажатие «СДАТЬ» срабатывает
    public long tourGap = 2200;            // через сколько после сдачи приходит следующий покупатель (простой режим), мс
    public String tourBtnLabel = "button СДАТЬ";   // как игра отдаёт боту кнопку (с английской подписью перед текстом)
    private final List<Object[]> labels = new ArrayList<>();   // произвольные надписи на экране: {текст, доля x, доля y}
    public boolean tourSlide;              // кнопка сначала выезжает с правого края экрана
    public int tourPts, tourDelivered, tourBtnTaps, tourEdgeTaps;
    private boolean tourReady;
    private long tourReadyAt;
    // турнир по заказам: покупатели просят предметы по очереди; кнопка «СДАТЬ» появляется, когда нужный предмет есть на поле,
    // а сам предмет (первый по порядку ячеек) подсвечивается зелёной плиткой — как в игре
    public final List<Integer> tourNeeds = new ArrayList<>();
    public int tourNeedIdx;
    public long tourArrive = 1500;         // сколько идёт новый покупатель, мс
    public long tourNeedAt;                // когда придёт нынешний покупатель (время симуляции); 0 — уже здесь
    public final List<Integer> deliveredAtMerged = new ArrayList<>();   // сколько соединений было к каждой сдаче
    public final List<Long> deliveredAt = new ArrayList<>();            // когда сдали
    public final Set<Integer> mergedCells = new HashSet<>();            // ячейки, которые участвовали в соединениях
    private boolean sheet, openAnim;
    private int sheetIdx = -1;     // тип «готовый сундук»: нажатие на него убирает предмет с поля
    public int merged, drags, batchesDrag, wrongDrops, busyDrops, lostDrops, emptyDrags;
    public final List<Integer> mergedTypes = new ArrayList<>();
    public final Map<Integer, Integer> mergedByType = new HashMap<>();
    private final long[] animUntil;
    private final Random rng = new Random(777);
    private final int[] bg;
    private final int fw = w / 2, fh = h / 2;

    public MergeSim(int rows, int cols) {
        this.rows = rows;
        this.cols = cols;
        this.board = new int[rows * cols];
        this.animUntil = new long[rows * cols];
        this.fy2 = fy1 + (fx2 - fx1) * w * rows / (double) cols / h;   // квадратные ячейки
        this.bg = new int[fw * fh];
        for (int i = 0; i < bg.length; i++) bg[i] = 0x24303A;
    }

    // ---------- настройка ----------
    public MergeSim put(int r, int c, int type) { board[r * cols + c] = type; return this; }

    public MergeSim chain(int... types) {
        for (int i = 0; i + 1 < types.length; i++) next.put(types[i], types[i + 1]);
        return this;
    }

    /** Заполнить поле случайно: типы из списка, доля пустых. */
    public MergeSim fill(long seed, double emptyShare, int... types) {
        Random r = new Random(seed);
        for (int i = 0; i < board.length; i++) board[i] = r.nextDouble() < emptyShare ? 0 : types[r.nextInt(types.length)];
        return this;
    }

    public int count(int type) {
        int n = 0;
        for (int b : board) if (b == type) n++;
        return n;
    }

    /** Сколько пар ещё можно соединить. */
    public int pairsLeft() {
        Map<Integer, Integer> cnt = new HashMap<>();
        for (int b : board) if (b != 0 && next.containsKey(b)) cnt.put(b, (cnt.containsKey(b) ? cnt.get(b) : 0) + 1);
        int p = 0;
        for (int n : cnt.values()) p += n / 2;
        return p;
    }

    public double[] cellCenter(int r, int c) {
        double cw = (fx2 - fx1) * w / cols, ch = (fy2 - fy1) * h / rows;
        return new double[]{fx1 * w + (c + 0.5) * cw, fy1 * h + (r + 0.5) * ch};
    }

    private int cellAt(int x, int y) {
        double cw = (fx2 - fx1) * w / cols, ch = (fy2 - fy1) * h / rows;
        int c = (int) Math.floor((x - fx1 * w) / cw), r = (int) Math.floor((y - fy1 * h) / ch);
        if (c < 0 || c >= cols || r < 0 || r >= rows) return -1;
        return r * cols + c;
    }

    // ---------- жесты ----------
    @Override public synchronized void drag(int x1, int y1, int x2, int y2, int holdMs, int moveMs) {
        drags++;
        sleep(holdMs + moveMs);
        if (holdMs > 0) holdDrags++;
        if ((needHold && holdMs <= 0) || (noHold && holdMs > 0)) { ignoredDrags++; return; }
        if (dropProb > 0 && rng.nextDouble() < dropProb) { lostDrops++; return; }
        if (now() < busyUntil) { busyRejected++; return; }
        int a = cellAt(x1, y1), b = cellAt(x2, y2);
        if (a < 0 || b < 0 || a == b) return;
        if (now() < animUntil[a] || now() < animUntil[b]) { busyDrops++; return; }
        int ta = board[a], tb = board[b];
        if (ta == 0) { emptyDrags++; return; }
        if (tb == 0) { board[b] = ta; board[a] = 0; return; }
        if (ta == tb && next.containsKey(ta)) {
            board[b] = next.get(ta);
            board[a] = queue.isEmpty() ? 0 : queue.get(qi++ % queue.size());
            merged++;
            mergedTypes.add(ta);
            mergedByType.put(ta, (mergedByType.containsKey(ta) ? mergedByType.get(ta) : 0) + 1);
            animUntil[a] = animUntil[b] = now() + animMs;
            mergedCells.add(a);
            mergedCells.add(b);
            return;
        }
        board[a] = tb;
        board[b] = ta;
        wrongDrops++;
    }

    @Override public synchronized boolean dragBatch(int[][] segs, int holdMs, int moveMs, int gapMs) {
        batchesDrag++;
        if (rejectBatch) return false;
        for (int i = 0; i < segs.length; i++) {
            drag(segs[i][0], segs[i][1], segs[i][2], segs[i][3], holdMs, moveMs);
            if (i + 1 < segs.length && gapMs > 0) sleep(gapMs);
        }
        return true;
    }

    /** Первый покупатель пришёл. */
    public synchronized void tourStart() {
        tourReady = tourOrders > 0;
        tourReadyAt = t;
    }

    /** Ячейка с предметом, который просит нынешний покупатель (первая по порядку); −1 — покупателя нет или предмета на поле нет. */
    private int needCell() {
        if (tourNeedIdx >= tourNeeds.size() || now() < tourNeedAt) return -1;
        int want = tourNeeds.get(tourNeedIdx);
        for (int i = 0; i < board.length; i++) if (board[i] == want && now() >= animUntil[i]) return i;
        return -1;
    }

    private boolean btnShown() { return tourNeeds.isEmpty() ? tourReady : needCell() >= 0; }

    /** Ещё одна надпись на экране (как её отдаёт игра), в долях экрана. */
    public synchronized MergeSim label(String text, double fx, double fy) {
        labels.add(new Object[] {text, Double.valueOf(fx), Double.valueOf(fy)});
        return this;
    }

    private double tourBtnX() { return (tourSlide && t - tourReadyAt < 500 ? 0.995 : 0.35) * w; }

    @Override public synchronized void tap(int x, int y, int pressMs) {
        super.tap(x, y, pressMs);
        if (btnShown() && Math.abs(x - tourBtnX()) <= 0.08 * w && Math.abs(y - 0.27 * h) <= 0.03 * h) {
            tourBtnTaps++;
            if (x > 0.9 * w) tourEdgeTaps++;
            if (tourWorks && tourNeeds.isEmpty()) {
                tourReady = false;
                tourDelivered++;
                tourOrders--;
                at(1500, () -> tourPts += 5);
                at(tourGap, () -> { if (tourOrders > 0) { tourReady = true; tourReadyAt = t; } });
            } else if (tourWorks) {
                int idx = needCell();
                if (idx >= 0) {
                    board[idx] = queue.isEmpty() ? 0 : queue.get(qi++ % queue.size());
                    tourDelivered++;
                    deliveredAtMerged.add(merged);
                    deliveredAt.add(now());
                    tourNeedIdx++;
                    tourNeedAt = now() + tourArrive;
                    at(1500, () -> tourPts += 5);
                }
            }
        }
        boolean hit = (reward == 1 && x >= 0.22 * w && x <= 0.78 * w && y >= 0.79 * h && y <= 0.85 * h)
            || (reward == 2 && Math.abs(x - 0.88 * w) <= 0.04 * w && Math.abs(y - 0.20 * h) <= 0.04 * w);
        int ci = cellAt(x, y);
        if (ci >= 0 && board[ci] > 0 && !cardText.isEmpty() && reward == 0 && !overlay) selIdx = ci;
        if (openType > 0 && ci >= 0 && board[ci] == openType && reward == 0 && !sheet && !openAnim) { sheet = true; sheetIdx = ci; events.add("sheet"); }
        else if (sheet && sheetReady && Math.abs(x - 0.5 * w) <= 0.25 * w && Math.abs(y - 0.915 * h) <= 0.04 * h) {
            sheet = false;
            openAnim = true;
            events.add("open-anim");
            final int idx = sheetIdx;
            if (!animNeedsTap) at(openAnimMs, () -> { openAnim = false; board[idx] = afterOpenType; opened++; events.add("opened"); });
        } else if (openAnim && animNeedsTap) {
            if (Math.abs(x - 0.5 * w) <= 0.2 * w && Math.abs(y - 0.78 * h) <= 0.08 * h) {
                chestTaps++;
                if (chestTaps >= 2) { openAnim = false; board[sheetIdx] = afterOpenType; opened++; events.add("opened"); }
            }
        }
        if (hit) {
            rewardTaps++;
            events.add("reward-tap");
            if (!rewardSticky) reward = 0;
        }
    }

    @Override public synchronized List<Item> scan(Pattern re, int maxLen, Zone zone, boolean gameOnly) {
        List<Item> out = super.scan(re, maxLen, zone, gameOnly);
        if (tourOrders > 0 || tourDelivered > 0 || !tourNeeds.isEmpty()) {
            Item c = new Item(tourPts > 0 ? tourPts + "/30" : "СТАРТ", 0.07 * w, 0.255 * h);
            if (re.matcher(c.t).find() && c.t.length() <= maxLen && (zone == null || zone.contains(c.cx, c.cy))) out.add(c);
            if (btnShown()) {
                Item b = new Item(tourBtnLabel, tourBtnX(), 0.27 * h);
                if (re.matcher(b.t).find() && b.t.length() <= maxLen && (zone == null || zone.contains(b.cx, b.cy))) out.add(b);
            }
        }
        if (now() < busyUntil) {
            Item bn = new Item("ПОДОЖДИТЕ, ЗАВЕРШАЕМ ОБЪЕДИНЕНИЯ", 0.5 * w, 0.14 * h);
            if (re.matcher(bn.t).find() && bn.t.length() <= maxLen && (zone == null || zone.contains(bn.cx, bn.cy))) out.add(bn);
        }
        for (Object[] l : labels) {
            Item it = new Item((String) l[0], (Double) l[1] * w, (Double) l[2] * h);
            if (re.matcher(it.t).find() && it.t.length() <= maxLen && (zone == null || zone.contains(it.cx, it.cy))) out.add(it);
        }
        if (queueLeft >= 0) {
            Item q = new Item("СЛЕДУЮЩЕЕ ЯЙЦО И ЕЩЁ " + queueLeft, 0.6 * w, 0.79 * h);
            if (re.matcher(q.t).find() && q.t.length() <= maxLen && (zone == null || zone.contains(q.cx, q.cy))) out.add(q);
        }
        if (sheet) {
            Item r1 = new Item(sheetReady ? "МОЖНО ОТКРЫТЬ!" : "ЧЕРЕЗ 03:59:12", 0.5 * w, 0.78 * h);
            if (re.matcher(r1.t).find() && r1.t.length() <= maxLen && (zone == null || zone.contains(r1.cx, r1.cy))) out.add(r1);
            if (sheetReady) {
                Item r2 = new Item("ОТКРЫТЬ СУНДУК", 0.5 * w, 0.915 * h);
                if (re.matcher(r2.t).find() && r2.t.length() <= maxLen && (zone == null || zone.contains(r2.cx, r2.cy))) out.add(r2);
            }
        }
        if (selIdx >= 0 && cardText.containsKey(board[selIdx])) {
            String t = cardText.get(board[selIdx]);
            Item it = new Item(t, 0.3 * w, 0.8 * h);
            if (re.matcher(t).find() && t.length() <= maxLen && (zone == null || zone.contains(it.cx, it.cy))) out.add(it);
        }
        if (reward == 1 && rewardLabel != null && rewardLabel.length() <= maxLen && re.matcher(rewardLabel).find()) {
            Item it = new Item(rewardLabel, 0.5 * w, 0.82 * h);
            if (zone == null || zone.contains(it.cx, it.cy)) out.add(it);
        }
        return out;
    }

    // ---------- снимок ----------
    private static int mix(int a, int b, int c) {
        int h = a * 73856093 ^ b * 19349663 ^ c * 83492791;
        h ^= h >>> 13;
        h *= 0x5bd1e995;
        h ^= h >>> 15;
        return h;
    }

    /** Цвет «пикселя» предмета: у каждого типа свой узор 4×4 блока — так типы заметно различаются. */
    private int itemColor(int type, int u, int v) {
        int h = mix(type, u / 2, v / 2);
        int r = 40 + (h & 0xFF) % 200, g = 40 + ((h >> 8) & 0xFF) % 200, b = 40 + ((h >> 16) & 0xFF) % 200;
        return (r << 16) | (g << 8) | b;
    }

    @Override public synchronized Frame frame() {
        if (!frameOk) return null;
        sleep(8);   // съёмка стоит времени
        int[] px = bg.clone();
        double cw = (fx2 - fx1) * fw / cols, ch = (fy2 - fy1) * fh / rows;
        final int hlIdx = needCell();
        int busyWin = (win != null || popup || overlay || sheet || openAnim || (reward != 0 && rewardCover)) ? 1 : 0;
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                int idx = r * cols + c, type = board[idx];
                int x0 = (int) Math.round(fx1 * fw + c * cw), x1 = (int) Math.round(fx1 * fw + (c + 1) * cw);
                int y0 = (int) Math.round(fy1 * fh + r * ch), y1 = (int) Math.round(fy1 * fh + (r + 1) * ch);
                boolean flash = now() < animUntil[idx];
                int tile = idx == selIdx ? 0x7A7A33 : idx == hlIdx ? 0x1B5E2B : ((r + c) & 1) == 0 ? 0x33414D : 0x2E3B46;
                for (int y = y0 + 1; y < y1 - 1; y++) {
                    for (int x = x0 + 1; x < x1 - 1; x++) {
                        int col;
                        if (busyWin == 1) col = 0xA03030 + ((x * 7 + y * 3) & 0x1F);
                        else if (flash) col = (rng.nextInt(256) << 16) | (rng.nextInt(256) << 8) | rng.nextInt(256);
                        else if (type == 0) col = tile;
                        else {
                            double fu = (x - x0) / (double) (x1 - x0), fv = (y - y0) / (double) (y1 - y0);
                            // предмет занимает середину ячейки, по краям — плитка
                            col = (fu > 0.18 && fu < 0.82 && fv > 0.18 && fv < 0.82) ? itemColor(type, (int) (fu * 8), (int) (fv * 8)) : tile;
                        }
                        int n = rng.nextInt(7) - 3;   // шум снимка
                        int rr = Math.max(0, Math.min(255, ((col >> 16) & 0xFF) + n));
                        int gg = Math.max(0, Math.min(255, ((col >> 8) & 0xFF) + n));
                        int bb = Math.max(0, Math.min(255, (col & 0xFF) + n));
                        px[y * fw + x] = (rr << 16) | (gg << 8) | bb;
                    }
                }
            }
        }
        // окно награды: жёлтая кнопка или белый крестик
        if (reward == 1) {
            for (int y = (int) (0.79 * fh); y < (int) (0.85 * fh); y++)
                for (int x = (int) (0.22 * fw); x < (int) (0.78 * fw); x++) px[y * fw + x] = 0xF0CD3C;
        } else if (reward == 2) {
            int sz = (int) Math.round(0.04 * fw), x0 = (int) Math.round(0.88 * fw) - sz / 2, y0 = (int) Math.round(0.20 * fh) - sz / 2;
            for (int i = 0; i < sz; i++) for (int t = -1; t <= 1; t++) {
                int a = x0 + i + t, b = x0 + sz - 1 - i + t, yy = y0 + i;
                if (a >= x0 && a < x0 + sz) px[yy * fw + a] = 0xFFFFFF;
                if (b >= x0 && b < x0 + sz) px[yy * fw + b] = 0xFFFFFF;
            }
        }
        // панель управления поверх экрана
        if (panel != null) {
            for (int y = Math.max(0, panel[1] / 2); y < Math.min(fh, (panel[1] + panel[3]) / 2); y++)
                for (int x = Math.max(0, panel[0] / 2); x < Math.min(fw, (panel[0] + panel[2]) / 2); x++) px[y * fw + x] = 0x101010;
        }
        return new Frame(fw, fh, px, w, h, now() / 33);
    }
}
