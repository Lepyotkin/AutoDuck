package ru.duckauto.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import ru.duckauto.core.Types.Size;
import ru.duckauto.core.Types.Zone;

/**
 * Автомердж: поле делится на сетку, предмет в каждой ячейке узнаётся по «образцу» (сетка 8×8 средних цветов),
 * одинаковые предметы перетаскиваются друг на друга.
 *
 * Отличия от скрипта для AutoX.js:
 *  • вместо поиска картинки по шаблону — сравнение образцов ячеек: на порядок быстрее и не зависит от масштаба;
 *  • результат не угадывается (цепочки, очередь), а читается с экрана: после соединения ячейки ждут, пока «успокоятся»,
 *    и на следующем кадре предметы видны такими, какие они есть;
 *  • бот не стоит и не ждёт анимацию: пока одни ячейки «играют», он уже тянет пары из остальных;
 *  • несколько соединений — одним жестом, без пауз между отдельными жестами;
 *  • предметы, которые не соединяются (максимальный уровень), бот замечает сам и перестаёт трогать;
 *  • цепочки уровней (что получается после слияния) бот выучивает сам.
 */
public final class Merge {
    public static final int G = 8, N = G * G * 3;
    public static final String MERGE = "merge", SKIP = "skip", EMPTY = "empty";

    // ---------- предметы ----------
    public static final class MItem {
        public String id, name, mode = MERGE, next;
        public int stopAt;
        public final List<int[]> sigs = new ArrayList<>();
        public boolean merges() { return MERGE.equals(mode); }
        public boolean empty() { return EMPTY.equals(mode); }
    }

    @SuppressWarnings("unchecked")
    public static List<MItem> load(Cfg cfg) {
        List<MItem> out = new ArrayList<>();
        for (Object o : cfg.list("mItems")) {
            if (!(o instanceof Map)) continue;
            Map<String, Object> m = (Map<String, Object>) o;
            MItem it = new MItem();
            it.id = str(m.get("id"));
            if (it.id == null) continue;
            it.name = str(m.get("name")) != null ? str(m.get("name")) : it.id;
            String mode = str(m.get("mode"));
            if (SKIP.equals(mode) || EMPTY.equals(mode)) it.mode = mode;
            it.next = str(m.get("next"));
            it.stopAt = m.get("stopAt") instanceof Number ? ((Number) m.get("stopAt")).intValue() : 0;
            if (m.get("sigs") instanceof List) {
                for (Object s : (List<Object>) m.get("sigs")) {
                    int[] a = unhex(str(s));
                    if (a != null) it.sigs.add(a);
                }
            }
            out.add(it);
        }
        return out;
    }

    public static void save(Cfg cfg, List<MItem> items) {
        List<Object> list = new ArrayList<>();
        for (MItem it : items) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", it.id);
            m.put("name", it.name);
            m.put("mode", it.mode);
            m.put("next", it.next);
            m.put("stopAt", Double.valueOf(it.stopAt));
            List<Object> sg = new ArrayList<>();
            for (int[] s : it.sigs) sg.add(hex(s));
            m.put("sigs", sg);
            list.add(m);
        }
        cfg.set("mItems", list);
    }

    /** Новый предмет с одним образцом. Возвращает его. */
    public static MItem addItem(Cfg cfg, String name, String mode, int[] sig) {
        List<MItem> items = load(cfg);
        int max = 0;
        for (MItem i : items) {
            try { max = Math.max(max, Integer.parseInt(i.id.substring(1))); } catch (RuntimeException e) { /* чужой id */ }
        }
        MItem it = new MItem();
        it.id = "i" + (max + 1);
        it.name = name;
        it.mode = mode;
        if (sig != null) it.sigs.add(sig);
        items.add(it);
        save(cfg, items);
        return it;
    }

    /** Ещё один образец существующего предмета (не больше 8 — старые вытесняются). */
    public static boolean addSample(Cfg cfg, String id, int[] sig) {
        List<MItem> items = load(cfg);
        for (MItem it : items) {
            if (it.id.equals(id)) {
                it.sigs.add(sig);
                while (it.sigs.size() > 8) it.sigs.remove(0);
                save(cfg, items);
                return true;
            }
        }
        return false;
    }

    public static void remove(Cfg cfg, String id) {
        List<MItem> items = load(cfg);
        for (Iterator<MItem> k = items.iterator(); k.hasNext(); ) {
            MItem it = k.next();
            if (it.id.equals(id)) k.remove();
            else if (id.equals(it.next)) it.next = null;
        }
        save(cfg, items);
    }

    /** Сдвиг предмета в списке (приоритет): dir −1 — выше, +1 — ниже. */
    public static void move(Cfg cfg, String id, int dir) {
        List<MItem> items = load(cfg);
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).id.equals(id)) {
                int j = i + dir;
                if (j < 0 || j >= items.size()) return;
                Collections.swap(items, i, j);
                save(cfg, items);
                return;
            }
        }
    }

    private static String str(Object o) { return o instanceof String && ((String) o).length() > 0 ? (String) o : null; }

    private static final char[] HEX = "0123456789abcdef".toCharArray();

    static String hex(int[] a) {
        char[] c = new char[a.length * 2];
        for (int i = 0; i < a.length; i++) {
            int v = Math.max(0, Math.min(255, a[i]));
            c[i * 2] = HEX[v >> 4];
            c[i * 2 + 1] = HEX[v & 15];
        }
        return new String(c);
    }

    static int[] unhex(String s) {
        if (s == null || s.length() != N * 2) return null;
        int[] a = new int[N];
        for (int i = 0; i < N; i++) {
            int hi = Character.digit(s.charAt(i * 2), 16), lo = Character.digit(s.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) return null;
            a[i] = hi * 16 + lo;
        }
        return a;
    }

    // ---------- образец ячейки ----------
    /** Образец прямоугольника (координаты экрана): сетка G×G, в каждой точке — средний цвет маленького блока. */
    public static int[] sig(Frame f, double x1, double y1, double x2, double y2) {
        int[] s = new int[N];
        double cw = (x2 - x1) / G, ch = (y2 - y1) / G, rx = cw * 0.3, ry = ch * 0.3;
        int k = 0;
        for (int j = 0; j < G; j++) {
            double cy = y1 + (j + 0.5) * ch;
            for (int i = 0; i < G; i++) {
                double cx = x1 + (i + 0.5) * cw;
                int r = 0, g = 0, b = 0;
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        int c = f.at(cx + dx * rx, cy + dy * ry);
                        r += (c >> 16) & 0xFF;
                        g += (c >> 8) & 0xFF;
                        b += c & 0xFF;
                    }
                }
                s[k++] = r / 9;
                s[k++] = g / 9;
                s[k++] = b / 9;
            }
        }
        return s;
    }

    /** Средняя разность цветов двух образцов, 0…255. */
    public static double diff(int[] a, int[] b) {
        int sum = 0;
        for (int i = 0; i < N; i++) sum += Math.abs(a[i] - b[i]);
        return sum / (double) N;
    }

    // ---------- поле ----------
    static final class Cell {
        int idx, r, c;
        double x1, y1, x2, y2, cx, cy, ix1, iy1, ix2, iy2;
        boolean masked;   // закрыта панелью управления
    }

    static final class Det {
        MItem it;
        Cell cell;
        double diff;
    }

    static final class Scan {
        final List<Det> dets = new ArrayList<>();
        int empty, unknown, masked, busy, total;
        double sumDiff, maxDiff, minUnknown = 1e9;
        int known() { return dets.size() + empty; }
    }

    final Bot bot;
    final Cfg cfg;
    final Device dev;

    public Merge(Bot bot) {
        this.bot = bot;
        this.cfg = bot.cfg;
        this.dev = bot.dev;
    }

    List<Cell> cells() {
        Zone z = cfg.zone("mRegion");
        if (z == null) return null;
        Size s = dev.size();
        int rows = Math.max(1, Math.min(30, cfg.i("mRows"))), cols = Math.max(1, Math.min(30, cfg.i("mCols")));
        double X = z.x1 * s.w, Y = z.y1 * s.h, cw = (z.x2 - z.x1) * s.w / cols, ch = (z.y2 - z.y1) * s.h / rows;
        double ins = Math.max(0, Math.min(0.4, cfg.d("mInset")));
        int[] pr = dev.panelRect();
        List<Cell> out = new ArrayList<>();
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                Cell k = new Cell();
                k.idx = r * cols + c;
                k.r = r;
                k.c = c;
                k.x1 = X + c * cw;
                k.y1 = Y + r * ch;
                k.x2 = k.x1 + cw;
                k.y2 = k.y1 + ch;
                k.cx = (k.x1 + k.x2) / 2;
                k.cy = (k.y1 + k.y2) / 2;
                k.ix1 = k.x1 + cw * ins;
                k.iy1 = k.y1 + ch * ins;
                k.ix2 = k.x2 - cw * ins;
                k.iy2 = k.y2 - ch * ins;
                if (pr != null) {
                    int m = 6;
                    k.masked = k.x2 > pr[0] - m && k.x1 < pr[0] + pr[2] + m && k.y2 > pr[1] - m && k.y1 < pr[1] + pr[3] + m;
                }
                out.add(k);
            }
        }
        return out;
    }

    int[] cellSig(Frame f, Cell c) { return sig(f, c.ix1, c.iy1, c.ix2, c.iy2); }

    /** Ближайший предмет к образцу: {индекс предмета, разность}; null — предметов нет. */
    static MItem nearest(List<MItem> items, int[] sg, double[] outDiff) {
        MItem best = null;
        double bd = 1e9;
        for (MItem it : items) {
            for (int[] s : it.sigs) {
                double d = diff(s, sg);
                if (d < bd) { bd = d; best = it; }
            }
        }
        outDiff[0] = bd;
        return best;
    }

    Scan scan(Frame f, List<Cell> cells, Set<Integer> skip, List<MItem> items) {
        Scan sc = new Scan();
        double tol = cfg.d("mTol");
        double[] d = new double[1];
        for (Cell c : cells) {
            sc.total++;
            if (c.masked) { sc.masked++; continue; }
            if (skip != null && skip.contains(c.idx)) { sc.busy++; continue; }
            MItem it = nearest(items, cellSig(f, c), d);
            if (it != null && d[0] <= tol) {
                sc.sumDiff += d[0];
                sc.maxDiff = Math.max(sc.maxDiff, d[0]);
                if (it.empty()) { sc.empty++; continue; }
                Det x = new Det();
                x.it = it;
                x.cell = c;
                x.diff = d[0];
                sc.dets.add(x);
            } else {
                sc.unknown++;
                sc.minUnknown = Math.min(sc.minUnknown, d[0]);
            }
        }
        return sc;
    }

    // ---------- сбор предметов с поля (для мастера настройки) ----------
    /** Группа одинаковых неопознанных ячеек. */
    public static final class Cand {
        public int[] sig;
        public int count;
        public double x1, y1, x2, y2;   // первая ячейка (экран, px) — для миниатюры
        public int row, col;
    }

    /** Неопознанные ячейки поля, сгруппированные по сходству; самые частые — первыми. */
    public List<Cand> collect(Frame f) {
        List<Cand> out = new ArrayList<>();
        List<Cell> cells = cells();
        if (cells == null || f == null) return out;
        List<MItem> items = load(cfg);
        double tol = cfg.d("mTol"), same = Math.max(4, tol * 0.8);
        double[] d = new double[1];
        for (Cell c : cells) {
            if (c.masked) continue;
            int[] sg = cellSig(f, c);
            nearest(items, sg, d);
            if (!items.isEmpty() && d[0] <= tol) continue;
            Cand hit = null;
            for (Cand k : out) {
                if (diff(k.sig, sg) <= same) { hit = k; break; }
            }
            if (hit != null) { hit.count++; continue; }
            Cand k = new Cand();
            k.sig = sg;
            k.count = 1;
            k.x1 = c.x1; k.y1 = c.y1; k.x2 = c.x2; k.y2 = c.y2;
            k.row = c.r; k.col = c.c;
            out.add(k);
        }
        Collections.sort(out, new Comparator<Cand>() {
            @Override public int compare(Cand a, Cand b) { return b.count - a.count; }
        });
        return out;
    }

    /** Образец ячейки (r, c) на кадре — для «добавить образец вручную» и тестов. */
    public int[] sampleAt(Frame f, int row, int col) {
        List<Cell> cells = cells();
        if (cells == null) return null;
        for (Cell c : cells) if (c.r == row && c.c == col) return cellSig(f, c);
        return null;
    }

    // ---------- отчёт «что видит бот» ----------
    public String describe(Frame f) {
        List<Cell> cells = cells();
        if (cells == null) return "Поле не задано.";
        if (f == null) return "Снимок экрана недоступен: включите захват экрана или используйте Android 11+.";
        List<MItem> items = load(cfg);
        Scan sc = scan(f, cells, null, items);
        int cols = Math.max(1, Math.min(30, cfg.i("mCols")));
        StringBuilder b = new StringBuilder();
        String syms = "123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ";
        double[] d = new double[1];
        for (Cell c : cells) {
            char ch;
            if (c.masked) ch = '#';
            else {
                MItem it = nearest(items, cellSig(f, c), d);
                if (it == null || d[0] > cfg.d("mTol")) ch = '?';
                else if (it.empty()) ch = '·';
                else ch = syms.charAt(Math.min(items.indexOf(it), syms.length() - 1));
            }
            b.append(ch).append(' ');
            if (c.c == cols - 1) b.append('\n');
        }
        b.append('\n');
        for (int i = 0; i < items.size(); i++) {
            MItem it = items.get(i);
            int n = 0;
            for (Det x : sc.dets) if (x.it == it) n++;
            if (it.empty()) b.append("· ").append(it.name).append(" (пустая клетка)\n");
            else b.append(syms.charAt(Math.min(i, syms.length() - 1))).append(" ").append(it.name)
                .append(it.merges() ? "" : " (не трогать)").append(": ").append(n).append(" шт.\n");
        }
        b.append("\nЯчеек: ").append(sc.total).append(", опознано: ").append(sc.known()).append(", не опознано: ").append(sc.unknown);
        if (sc.masked > 0) b.append(", закрыто панелью: ").append(sc.masked);
        b.append('\n');
        if (sc.known() > 0) b.append("Разница у опознанных: в среднем ").append(String.format("%.1f", sc.sumDiff / sc.known()))
            .append(", максимум ").append(String.format("%.1f", sc.maxDiff)).append(" (допуск ").append(Bot.trim(cfg.d("mTol"))).append(")\n");
        if (sc.unknown > 0) b.append("Ближайшая у неопознанных: ").append(String.format("%.1f", sc.minUnknown)).append("\n");
        Map<MItem, Integer> cnt = new HashMap<>();
        for (Det x : sc.dets) if (x.it.merges()) cnt.put(x.it, cnt.containsKey(x.it) ? cnt.get(x.it) + 1 : 1);
        int pairs = 0;
        for (Integer n : cnt.values()) pairs += n / 2;
        b.append("Пар для соединения: ").append(pairs);
        return b.toString();
    }

    // ---------- рабочий цикл ----------
    static final class Pair {
        MItem it;
        Det src, dst;
        String key;
        double dist;
    }

    static final class Pend {
        Pair p;
        int[] b0, b1, l0, l1;
        boolean changed;
        long end, lastChange;
    }

    private List<MItem> items = new ArrayList<>();
    private final List<Pend> pend = new ArrayList<>();
    private final Map<String, Long> blocked = new HashMap<>();
    private final Map<String, Integer> pairFails = new HashMap<>();
    private final Map<String, Integer> itemFail = new HashMap<>();
    private final Map<String, Long> itemBlocked = new HashMap<>();
    private final Map<String, Integer> votes = new HashMap<>();
    private final Set<String> okEver = new HashSet<>();   // предметы, которые хоть раз успешно соединились
    private int merges, streak, failRecent, rtHold, rtDrag, rtGap, rtDelay;
    private boolean noBatch;
    private long lastSay, lastSeq = -1;

    /** Рабочие значения скорости (для тестов и статуса). */
    public int rtDrag() { return rtDrag; }
    public int rtGap() { return rtGap; }

    void reset() {
        pend.clear();
        blocked.clear();
        pairFails.clear();
        itemFail.clear();
        itemBlocked.clear();
        votes.clear();
        okEver.clear();
        merges = 0;
        noBatch = false;
        lastSay = 0;
        lastSeq = -1;
        initRuntime();
    }

    private void initRuntime() {
        rtHold = cfg.i("mHold");
        rtDrag = cfg.i("mDrag");
        rtGap = cfg.i("mGap");
        rtDelay = cfg.i("mDelay");
        streak = 0;
        failRecent = 0;
    }

    /** Что мешает запуску мерджа; null — всё готово. */
    public String problem() {
        if (cfg.zone("mRegion") == null) return "Не задано поле мерджа. Откройте «Мердж» в приложении и обведите поле";
        int n = 0;
        for (MItem it : load(cfg)) if (it.merges() && it.sigs.size() > 0) n++;
        if (n == 0) return "Нет предметов для соединения. Откройте «Мердж» → «Снять поле» и добавьте предметы";
        return null;
    }

    private Frame grab() {
        for (int i = 0; i < 3; i++) {
            Frame f = dev.frame();
            if (f != null) return f;
            bot.sleep(300);
        }
        return null;
    }

    private void adapt(boolean ok) {
        if (!cfg.b("mAdapt")) return;
        int bh = cfg.i("mHold"), bd = cfg.i("mDrag"), bg = cfg.i("mGap"), bl = cfg.i("mDelay");
        if (ok) {
            streak++;
            if (failRecent > 0) failRecent--;
            if (streak >= 8) {
                streak = 0;
                rtHold = Math.max(Math.min(bh, 60), Math.max((int) Math.round(bh * 0.6), (int) Math.round(rtHold * 0.92)));
                rtDrag = Math.max(Math.min(bd, 80), Math.max((int) Math.round(bd * 0.6), (int) Math.round(rtDrag * 0.92)));
                rtGap = Math.max((int) Math.round(bg * 0.5), (int) Math.round(rtGap * 0.9));
                rtDelay = Math.max((int) Math.round(bl * 0.5), (int) Math.round(rtDelay * 0.9));
            }
        } else {
            streak = 0;
            failRecent = 4;
            rtHold = Math.min(bh * 2 + 40, (int) Math.round(rtHold * 1.25) + 10);
            rtDrag = Math.min(bd * 2 + 40, (int) Math.round(rtDrag * 1.25) + 10);
            rtGap = Math.min(bg * 3 + 100, (int) Math.round(rtGap * 1.3) + 10);
            rtDelay = Math.min(bl * 2 + 100, (int) Math.round(rtDelay * 1.25) + 10);
        }
    }

    // ----- порядок и выбор пар -----
    private List<MItem> order() {
        final List<MItem> l = new ArrayList<>();
        for (MItem it : items) if (it.merges()) l.add(it);
        String st = cfg.s("mStrategy");
        if (!"high".equals(st) && !"low".equals(st)) return l;
        // цепочки: предметы, связанные «следующим», образуют группу; группы — в порядке списка, внутри — по уровню
        final Map<String, Integer> pos = new HashMap<>(), lvl = new HashMap<>(), grp = new HashMap<>();
        final Map<String, String> prev = new HashMap<>();
        for (int i = 0; i < items.size(); i++) {
            pos.put(items.get(i).id, i);
            if (items.get(i).next != null) prev.put(items.get(i).next, items.get(i).id);
        }
        for (MItem it : items) {
            int n = 0;
            String cur = it.id;
            Set<String> seen = new HashSet<>();
            while (prev.containsKey(cur) && seen.add(cur)) { cur = prev.get(cur); n++; }
            lvl.put(it.id, n);
            grp.put(it.id, pos.containsKey(cur) ? pos.get(cur) : pos.get(it.id));
        }
        final boolean high = "high".equals(st);
        Collections.sort(l, new Comparator<MItem>() {
            @Override public int compare(MItem a, MItem b) {
                int ga = grp.get(a.id), gb = grp.get(b.id);
                if (ga != gb) return ga - gb;
                int d = high ? lvl.get(b.id) - lvl.get(a.id) : lvl.get(a.id) - lvl.get(b.id);
                return d != 0 ? d : pos.get(a.id) - pos.get(b.id);
            }
        });
        return l;
    }

    private static String pairKey(MItem it, Det a, Det b) {
        return it.id + ":" + Math.min(a.cell.idx, b.cell.idx) + "-" + Math.max(a.cell.idx, b.cell.idx);
    }

    private Pair pick(List<MItem> order, List<Det> pool, Set<Integer> used, long now) {
        for (MItem it : order) {
            Long ib = itemBlocked.get(it.id);
            if (ib != null && ib > now) continue;
            List<Det> g = new ArrayList<>();
            for (Det d : pool) if (d.it == it && !used.contains(d.cell.idx)) g.add(d);
            if (g.size() < 2) continue;
            Pair best = null;
            for (int a = 0; a < g.size(); a++) {
                for (int b = a + 1; b < g.size(); b++) {
                    String key = pairKey(it, g.get(a), g.get(b));
                    Long bl = blocked.get(key);
                    if (bl != null && bl > now) continue;
                    double dist = Math.hypot(g.get(a).cell.cx - g.get(b).cell.cx, g.get(a).cell.cy - g.get(b).cell.cy);
                    if (best == null || dist < best.dist) {
                        best = new Pair();
                        best.it = it;
                        best.src = g.get(a);
                        best.dst = g.get(b);
                        best.key = key;
                        best.dist = dist;
                    }
                }
            }
            if (best != null) return best;
        }
        return null;
    }

    private List<Pair> plan(List<Det> pool, int limit, long now) {
        List<Pair> out = new ArrayList<>();
        List<MItem> order = order();
        Set<Integer> used = new HashSet<>();
        while (out.size() < limit) {
            Pair p = pick(order, pool, used, now);
            if (p == null) break;
            out.add(p);
            used.add(p.src.cell.idx);
            used.add(p.dst.cell.idx);
        }
        return out;
    }

    // ----- запуск жестов -----
    private void launch(List<Pair> ps, Frame f) {
        int n = ps.size();
        int[][] segs = new int[n][];
        List<Pend> add = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Pair p = ps.get(i);
            segs[i] = new int[]{(int) Math.round(p.src.cell.cx), (int) Math.round(p.src.cell.cy),
                                (int) Math.round(p.dst.cell.cx), (int) Math.round(p.dst.cell.cy)};
            Pend e = new Pend();
            e.p = p;
            e.b0 = cellSig(f, p.src.cell);
            e.b1 = cellSig(f, p.dst.cell);
            add.add(e);
        }
        boolean ok = false;
        if (n > 1 && !noBatch) {
            ok = dev.dragBatch(segs, rtHold, rtDrag, rtGap);
            if (!ok) {
                noBatch = true;
                dev.log("merge", "пачка жестов отклонена системой — перехожу на одиночные перетаскивания");
            }
        }
        if (!ok) {
            for (int i = 0; i < n; i++) {
                dev.drag(segs[i][0], segs[i][1], segs[i][2], segs[i][3], rtHold, rtDrag);
                if (i + 1 < n) bot.sleep(rtGap);
            }
        }
        long end = dev.now();
        for (Pend e : add) {
            e.end = end;
            e.lastChange = end;
            pend.add(e);
        }
    }

    // ----- результат соединений -----
    private void resolve(Frame f, List<Cell> cells) {
        if (pend.isEmpty()) return;
        boolean fresh = f.seq != lastSeq;
        lastSeq = f.seq;
        long now = dev.now();
        double cellTol = cfg.d("mCellTol"), steadyTol = Math.max(4, cellTol * 0.5);
        long settle = Math.max(50, cfg.l("mSettle")), wait = Math.max(300, cfg.l("mWait"));
        for (Iterator<Pend> it = pend.iterator(); it.hasNext(); ) {
            Pend e = it.next();
            int[] c0 = null, c1 = null;
            if (fresh) {
                c0 = cellSig(f, e.p.src.cell);
                c1 = cellSig(f, e.p.dst.cell);
                if (diff(e.b0, c0) > cellTol || diff(e.b1, c1) > cellTol) e.changed = true;
                if (e.l0 == null || diff(e.l0, c0) > steadyTol || diff(e.l1, c1) > steadyTol) e.lastChange = now;
                e.l0 = c0;
                e.l1 = c1;
            }
            long age = now - e.end;
            boolean ok = e.changed && now - e.lastChange >= settle;
            if (!ok && e.changed && age > wait * 2) ok = true;          // постоянная анимация — считаем прошедшим
            boolean fail = !e.changed && age > wait;
            if (!ok && !fail) continue;
            it.remove();
            Pair p = e.p;
            if (ok) {
                merges++;
                bot.stats.merges++;
                adapt(true);
                pairFails.remove(p.key);
                itemFail.remove(p.it.id);
                okEver.add(p.it.id);
                if (e.l1 != null) learnNext(p.it, e.l1);
            } else {
                bot.stats.mergeFails++;
                // предмет, который ещё ни разу не соединялся, скорее всего просто не соединяется (макс. уровень) —
                // из-за него общую скорость не снижаем
                if (okEver.contains(p.it.id)) adapt(false);
                int n = (pairFails.containsKey(p.key) ? pairFails.get(p.key) : 0) + 1;
                pairFails.put(p.key, n);
                int fi = (itemFail.containsKey(p.it.id) ? itemFail.get(p.it.id) : 0) + 1;
                itemFail.put(p.it.id, fi);
                if (n >= 3) {
                    blocked.put(p.key, now + 60000);
                    pairFails.remove(p.key);
                }
                if (fi >= 4) {
                    itemBlocked.put(p.it.id, now + 5 * 60000L);
                    itemFail.remove(p.it.id);
                    bot.toast("«" + p.it.name + "» не соединяются — возможно, это максимальный уровень. Не трогаю 5 минут");
                    dev.log("merge", "предмет «" + p.it.name + "»: соединения не проходят, пропускаю на 5 минут");
                }
            }
        }
    }

    /** Что получилось на месте слияния — запоминаем как следующий предмет цепочки (после двух одинаковых наблюдений). */
    private void learnNext(MItem from, int[] after) {
        if (from.next != null) return;
        double[] d = new double[1];
        MItem to = nearest(items, after, d);
        if (to == null || d[0] > cfg.d("mTol") || to == from || to.empty()) return;
        String key = from.id + ">" + to.id;
        int n = (votes.containsKey(key) ? votes.get(key) : 0) + 1;
        votes.put(key, n);
        if (n >= 2) {
            from.next = to.id;
            // сохраняем поверх свежей копии из настроек: пока бот работал, предметы могли переименовать
            List<MItem> cur = load(cfg);
            for (MItem it : cur) if (it.id.equals(from.id) && it.next == null) it.next = to.id;
            save(cfg, cur);
            dev.log("merge", "цепочка: «" + from.name + "» → «" + to.name + "»");
        }
    }

    // ----- условия остановки -----
    private String stopWhy(Scan sc) {
        int lim = cfg.i("mStopMerges");
        if (lim > 0 && merges >= lim) return "выполнено " + merges + " соединений";
        String t = bot.stopReason();
        if (t != null) return t;
        if (sc != null) {
            for (MItem it : items) {
                if (it.stopAt <= 0) continue;
                int n = 0;
                for (Det d : sc.dets) if (d.it == it) n++;
                if (n >= it.stopAt) return "на поле " + n + " × «" + it.name + "» (нужно ≥ " + it.stopAt + ")";
            }
        }
        return null;
    }

    private void say(String s, boolean force) {
        long t = dev.now();
        if (!force && t - lastSay < 400) return;
        lastSay = t;
        bot.say(s);
    }

    private boolean windowsClosed() {
        try {
            Reader.State st = bot.reader.analyze(bot.reader.watchItems(), null);
            if (st.win != null || st.popup) {
                bot.say("🪟 Закрываю окно…");
                bot.feed.dismissWindows();
                bot.sleep(500);
                return true;
            }
        } catch (Types.Stopped e) {
            throw e;
        } catch (RuntimeException e) {
            dev.log("merge", "проверка окон: " + e);
        }
        return false;
    }

    /** Основной цикл режима «Мердж». */
    public void body() {
        reset();
        items = load(cfg);
        String p = problem();
        if (p != null) { bot.stop(p); bot.toast(p); return; }
        Set<Integer> busy = new HashSet<>();
        int grabFail = 0, badField = 0, idleN = 0;
        boolean healthy = false;
        long idleSince = 0, nextWin = dev.now() + 10000;
        bot.say("🧩 Мердж: запуск…" + bot.stopSummary());
        bot.sleep(300);
        while (bot.isRunning()) {
            if (!bot.waitIfPaused()) break;
            if (bot.guardCheck(1500)) continue;
            String why = stopWhy(null);
            if (why != null) { bot.autoStop(why); break; }

            Frame f = grab();
            if (f == null) {
                if (++grabFail >= 3) { grabFail = 0; bot.autoPause("app", "нет снимков экрана — нужен захват экрана"); }
                bot.sleep(600);
                continue;
            }
            grabFail = 0;
            List<Cell> cells = cells();
            resolve(f, cells);
            busy.clear();
            for (Pend e : pend) { busy.add(e.p.src.cell.idx); busy.add(e.p.dst.cell.idx); }
            Scan sc = scan(f, cells, busy, items);

            // поле перестало распознаваться: окно, акция, чужой экран
            if (cfg.b("mGuardField")) {
                int free = sc.total - sc.busy - sc.masked;
                if (free <= 0 || sc.known() >= free * 0.3) { healthy = true; badField = 0; }
                else if (healthy && ++badField >= 3) {
                    if (windowsClosed()) { badField = 0; continue; }
                    healthy = false;
                    badField = 0;
                    bot.autoPause("field", "поле не распознаётся — возможно, всплыло окно или поле сдвинулось");
                    continue;
                }
            }
            if (cfg.b("mWinCheck") && dev.now() >= nextWin) {
                nextWin = dev.now() + 10000;
                if (pend.isEmpty() && windowsClosed()) continue;
            }
            why = stopWhy(sc);
            if (why != null) { bot.autoStop(why); break; }

            int limit = Math.max(1, Math.min(8, cfg.i("mMulti")));
            List<Pair> ps = plan(sc.dets, limit, dev.now());
            int lim = cfg.i("mStopMerges");
            if (lim > 0) {   // не начинать больше, чем нужно до остановки
                int left = lim - merges - pend.size();
                if (left <= 0 && !pend.isEmpty()) { bot.sleep(40); continue; }
                while (ps.size() > Math.max(0, left)) ps.remove(ps.size() - 1);
            }
            if (ps.isEmpty()) {
                if (!pend.isEmpty()) {
                    say("🧩 Жду результат: " + pend.size() + " соед. · всего: " + merges, false);
                    bot.sleep(40);
                    continue;
                }
                if (idleSince == 0) idleSince = dev.now();
                double stopMin = cfg.d("mIdleStop");
                if (stopMin > 0 && dev.now() - idleSince >= stopMin * 60000) {
                    bot.autoStop("нечего соединять уже " + Bot.trim(stopMin) + " мин.");
                    break;
                }
                say("🧩 Нечего соединять, жду… (соединений: " + merges + ")" + (sc.unknown > 0 ? "\nне опознано ячеек: " + sc.unknown : "") + bot.stopSummary(), false);
                long idle = cfg.l("mIdle");
                bot.sleepChecked(Math.min(idle * (1 + Math.min(idleN++, 4)), 6000));
                continue;
            }
            idleN = 0;
            idleSince = 0;
            StringBuilder nm = new StringBuilder();
            for (Pair q : ps) { if (nm.length() > 0) nm.append(", "); nm.append("«").append(q.it.name).append("»"); }
            say("🧩 Соединяю " + nm + "…\nвсего: " + merges + (pend.size() > 0 ? " (в процессе " + pend.size() + ")" : "") + bot.stopSummary(), true);
            launch(ps, f);
            bot.sleep(Math.max(0, rtDelay));
        }
    }
}
