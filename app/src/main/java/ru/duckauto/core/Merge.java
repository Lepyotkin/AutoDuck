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
import java.util.regex.Pattern;

import ru.duckauto.core.Types.Item;
import ru.duckauto.core.Types.Pt;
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
    public static final String MERGE = "merge", SKIP = "skip", EMPTY = "empty", OPEN = "open";

    // ---------- предметы ----------
    public static final class MItem {
        public String id, name, mode = MERGE, next, cat;   // cat — id категории или null
        public String card;   // ключ карточки «НАЗВАНИЕ|уровень», по которой предмет добавлен: переживает перенос в другую категорию и переименование
        public int stopAt;
        public int tol;     // свой допуск узнавания (разница цвета 0…255); 0 — общий «mTol»
        public int level;   // уровень из названия карточки «ЯЙЦО [6]»; 0 — неизвестен
        public final List<int[]> sigs = new ArrayList<>();
        public boolean merges() { return MERGE.equals(mode); }
        public boolean empty() { return EMPTY.equals(mode); }
        /** Предмет, который не соединяют, а открывают нажатием (сундук, у которого закончился таймер). */
        public boolean opens() { return OPEN.equals(mode); }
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
            if (SKIP.equals(mode) || EMPTY.equals(mode) || OPEN.equals(mode)) it.mode = mode;
            it.next = str(m.get("next"));
            it.cat = str(m.get("cat"));
            it.stopAt = m.get("stopAt") instanceof Number ? ((Number) m.get("stopAt")).intValue() : 0;
            it.level = m.get("level") instanceof Number ? ((Number) m.get("level")).intValue() : 0;
            it.tol = m.get("tol") instanceof Number ? Math.max(0, ((Number) m.get("tol")).intValue()) : 0;
            it.card = str(m.get("card"));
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
            m.put("cat", it.cat);
            m.put("stopAt", Double.valueOf(it.stopAt));
            if (it.level > 0) m.put("level", Double.valueOf(it.level));
            if (it.tol > 0) m.put("tol", Double.valueOf(it.tol));
            if (it.card != null) m.put("card", it.card);
            List<Object> sg = new ArrayList<>();
            for (int[] s : it.sigs) sg.add(hex(s));
            m.put("sigs", sg);
            list.add(m);
        }
        cfg.set("mItems", list);
    }

    // ---------- категории ----------
    /** Категория: порядок в списке — приоритет; merge=false — все её предметы не соединяются. */
    public static final class Cat {
        public String id, name;
        public boolean merge = true;
    }

    @SuppressWarnings("unchecked")
    public static List<Cat> loadCats(Cfg cfg) {
        List<Cat> out = new ArrayList<>();
        for (Object o : cfg.list("mCats")) {
            if (!(o instanceof Map)) continue;
            Map<String, Object> m = (Map<String, Object>) o;
            Cat c = new Cat();
            c.id = str(m.get("id"));
            if (c.id == null) continue;
            c.name = str(m.get("name")) != null ? str(m.get("name")) : c.id;
            c.merge = !(m.get("merge") instanceof Boolean) || ((Boolean) m.get("merge")).booleanValue();
            out.add(c);
        }
        return out;
    }

    public static void saveCats(Cfg cfg, List<Cat> cats) {
        List<Object> list = new ArrayList<>();
        for (Cat c : cats) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", c.id);
            m.put("name", c.name);
            m.put("merge", Boolean.valueOf(c.merge));
            list.add(m);
        }
        cfg.set("mCats", list);
    }

    public static Cat addCat(Cfg cfg, String name) {
        List<Cat> cats = loadCats(cfg);
        int max = 0;
        for (Cat c : cats) {
            try { max = Math.max(max, Integer.parseInt(c.id.substring(1))); } catch (RuntimeException e) { /* чужой id */ }
        }
        Cat c = new Cat();
        c.id = "c" + (max + 1);
        c.name = name;
        cats.add(c);
        saveCats(cfg, cats);
        return c;
    }

    /** Удаляет категорию; её предметы остаются без категории. */
    public static void removeCat(Cfg cfg, String id) {
        List<Cat> cats = loadCats(cfg);
        for (Iterator<Cat> k = cats.iterator(); k.hasNext(); ) if (k.next().id.equals(id)) k.remove();
        saveCats(cfg, cats);
        List<MItem> items = load(cfg);
        for (MItem it : items) if (id.equals(it.cat)) it.cat = null;
        save(cfg, items);
    }

    public static void moveCat(Cfg cfg, String id, int dir) {
        List<Cat> cats = loadCats(cfg);
        for (int i = 0; i < cats.size(); i++) {
            if (cats.get(i).id.equals(id)) {
                int j = i + dir;
                if (j < 0 || j >= cats.size()) return;
                Collections.swap(cats, i, j);
                saveCats(cfg, cats);
                return;
            }
        }
    }

    /** Предметы в порядке приоритета: категории по порядку, внутри — по списку; без категории — в конце. */
    public static List<MItem> sorted(List<MItem> items, List<Cat> cats) {
        List<MItem> out = new ArrayList<>();
        Set<String> known = new HashSet<>();
        for (Cat c : cats) {
            known.add(c.id);
            for (MItem it : items) if (c.id.equals(it.cat)) out.add(it);
        }
        for (MItem it : items) if (it.cat == null || !known.contains(it.cat)) out.add(it);
        return out;
    }

    /** Соединяется ли предмет с учётом категории. */
    public static boolean canMerge(MItem it, List<Cat> cats) {
        if (!it.merges()) return false;
        if (it.cat == null) return true;
        for (Cat c : cats) if (c.id.equals(it.cat)) return c.merge;
        return true;
    }

    /** Уровень предмета в цепочке: сколько шагов от её начала (по связям «следующий»). */
    public static Map<String, Integer> chainLevels(List<MItem> items) {
        Map<String, String> prev = new HashMap<>();
        for (MItem it : items) if (it.next != null) prev.put(it.next, it.id);
        Map<String, Integer> lvl = new HashMap<>();
        for (MItem it : items) {
            int n = 0;
            String cur = it.id;
            Set<String> seen = new HashSet<>();
            while (prev.containsKey(cur) && seen.add(cur)) { cur = prev.get(cur); n++; }
            lvl.put(it.id, n);
        }
        return lvl;
    }

    /** Цепочки: каждая начинается с предмета, на который никто не указывает, и идёт по связям «следующий». Одиночные — тоже цепочки. */
    public static List<List<MItem>> chains(List<MItem> items) {
        Map<String, MItem> byId = new LinkedHashMap<>();
        Set<String> pointed = new HashSet<>();
        for (MItem it : items) byId.put(it.id, it);
        for (MItem it : items) if (it.next != null && byId.containsKey(it.next)) pointed.add(it.next);
        List<List<MItem>> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (MItem it : items) {
            if (pointed.contains(it.id)) continue;
            List<MItem> ch = new ArrayList<>();
            for (MItem cur = it; cur != null && seen.add(cur.id); cur = cur.next == null ? null : byId.get(cur.next)) ch.add(cur);
            out.add(ch);
        }
        for (MItem it : items) {   // замкнутые кольца (ошибка в связях) — показываем как есть
            if (seen.contains(it.id)) continue;
            List<MItem> ch = new ArrayList<>();
            for (MItem cur = it; cur != null && seen.add(cur.id); cur = cur.next == null ? null : byId.get(cur.next)) ch.add(cur);
            out.add(ch);
        }
        return out;
    }

    /** Меняет у предмета категорию (null — без категории). */
    public static void setCat(Cfg cfg, String id, String cat) {
        List<MItem> items = load(cfg);
        for (MItem it : items) if (it.id.equals(id)) it.cat = cat;
        save(cfg, items);
    }

    /** Задаёт, что получается после соединения (null — не задано). Связь «сам на себя» и кольца не допускаются. */
    public static boolean setNext(Cfg cfg, String id, String next) {
        List<MItem> items = load(cfg);
        Map<String, MItem> byId = new HashMap<>();
        for (MItem it : items) byId.put(it.id, it);
        MItem from = byId.get(id);
        if (from == null) return false;
        if (next != null) {
            if (!byId.containsKey(next) || next.equals(id)) return false;
            Set<String> seen = new HashSet<>();
            for (MItem cur = byId.get(next); cur != null && seen.add(cur.id); cur = cur.next == null ? null : byId.get(cur.next)) {
                if (cur.id.equals(id)) return false;   // замкнулось бы кольцом
            }
        }
        from.next = next;
        save(cfg, items);
        return true;
    }

    /** Новый предмет с одним образцом. Возвращает его. */
    public static MItem addItem(Cfg cfg, String name, String mode, int[] sig) {
        return addItem(cfg, name, mode, sig, null);
    }

    public static MItem addItem(Cfg cfg, String name, String mode, int[] sig, String cat) {
        List<MItem> items = load(cfg);
        int max = 0;
        for (MItem i : items) {
            try { max = Math.max(max, Integer.parseInt(i.id.substring(1))); } catch (RuntimeException e) { /* чужой id */ }
        }
        MItem it = new MItem();
        it.id = "i" + (max + 1);
        it.name = name;
        it.mode = mode;
        it.cat = cat;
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

    /** Сдвиг предмета в приоритете внутри его категории: dir −1 — выше, +1 — ниже. */
    public static void move(Cfg cfg, String id, int dir) {
        List<MItem> items = load(cfg);
        List<MItem> view = sorted(items, loadCats(cfg));
        for (int i = 0; i < view.size(); i++) {
            if (!view.get(i).id.equals(id)) continue;
            String cat = view.get(i).cat;
            int j = i + dir;
            if (j < 0 || j >= view.size()) return;
            MItem other = view.get(j);
            boolean same = cat == null ? (other.cat == null || !hasCat(cfg, other.cat)) : cat.equals(other.cat);
            if (!same) return;
            Collections.swap(items, items.indexOf(view.get(i)), items.indexOf(other));
            save(cfg, items);
            return;
        }
    }

    private static boolean hasCat(Cfg cfg, String id) {
        for (Cat c : loadCats(cfg)) if (c.id.equals(id)) return true;
        return false;
    }

    /** Убрать один вариант (образец) предмета; последний убрать нельзя. */
    public static boolean removeSample(Cfg cfg, String id, int index) {
        List<MItem> items = load(cfg);
        for (MItem it : items) {
            if (it.id.equals(id)) {
                if (index < 0 || index >= it.sigs.size() || it.sigs.size() < 2) return false;
                it.sigs.remove(index);
                save(cfg, items);
                return true;
            }
        }
        return false;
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

    /** Допуск предмета: свой, если задан, иначе общий. */
    static double tolOf(MItem it, double global) { return it.tol > 0 ? it.tol : global; }

    /**
     * Предмет, на который образец похож в пределах его допуска (из подходящих — ближайший). Если подходящих нет — просто ближайший
     * (его разность больше допуска, вызывающий это увидит); null — предметов нет. outDiff[0] — разность с найденным.
     */
    static MItem nearest(List<MItem> items, int[] sg, double[] outDiff, double globalTol) {
        MItem best = null, any = null;
        double bd = 1e9, ad = 1e9;
        for (MItem it : items) {
            double lim = tolOf(it, globalTol);
            for (int[] s : it.sigs) {
                double d = diff(s, sg);
                if (d < ad) { ad = d; any = it; }
                if (d <= lim && d < bd) { bd = d; best = it; }
            }
        }
        if (best != null) { outDiff[0] = bd; return best; }
        outDiff[0] = ad;
        return any;
    }

    Scan scan(Frame f, List<Cell> cells, Set<Integer> skip, List<MItem> items) {
        Scan sc = new Scan();
        double tol = cfg.d("mTol");
        double[] d = new double[1];
        for (Cell c : cells) {
            sc.total++;
            if (c.masked) { sc.masked++; continue; }
            if (skip != null && skip.contains(c.idx)) { sc.busy++; continue; }
            MItem it = nearest(items, cellSig(f, c), d, tol);
            if (it != null && d[0] <= tolOf(it, tol)) {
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
            MItem known = nearest(items, sg, d, tol);
            if (known != null && d[0] <= tolOf(known, tol)) continue;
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
        List<Cat> cats = loadCats(cfg);
        Scan sc = scan(f, cells, null, items);
        int cols = Math.max(1, Math.min(30, cfg.i("mCols")));
        StringBuilder b = new StringBuilder();
        String syms = "123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ";
        double[] d = new double[1];
        for (Cell c : cells) {
            char ch;
            if (c.masked) ch = '#';
            else {
                MItem it = nearest(items, cellSig(f, c), d, cfg.d("mTol"));
                if (it == null || d[0] > tolOf(it, cfg.d("mTol"))) ch = '?';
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
                .append(it.tol > 0 ? " [допуск " + it.tol + "]" : "")
                .append(it.opens() ? " (открывать нажатием)" : it.merges() ? (canMerge(it, cats) ? "" : " (категория не соединяется)") : " (не трогать)")
                .append(": ").append(n).append(" шт.\n");
        }
        b.append("\nЯчеек: ").append(sc.total).append(", опознано: ").append(sc.known()).append(", не опознано: ").append(sc.unknown);
        if (sc.masked > 0) b.append(", закрыто панелью: ").append(sc.masked);
        b.append('\n');
        if (sc.known() > 0) b.append("Разница у опознанных: в среднем ").append(String.format("%.1f", sc.sumDiff / sc.known()))
            .append(", максимум ").append(String.format("%.1f", sc.maxDiff)).append(" (допуск ").append(Bot.trim(cfg.d("mTol"))).append(")\n");
        if (sc.unknown > 0) b.append("Ближайшая у неопознанных: ").append(String.format("%.1f", sc.minUnknown)).append("\n");
        Map<MItem, Integer> cnt = new HashMap<>();
        for (Det x : sc.dets) if (canMerge(x.it, cats)) cnt.put(x.it, cnt.containsKey(x.it) ? cnt.get(x.it) + 1 : 1);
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
        int gen;            // каким по счёту способом жеста послано (после смены способа старые неудачи не считаются)
        boolean changed;
        long end, lastChange;
    }

    private List<MItem> items = new ArrayList<>();
    private List<Cat> cats = new ArrayList<>();
    private final List<Pend> pend = new ArrayList<>();
    private final Map<String, Long> blocked = new HashMap<>();
    private final Map<String, Integer> pairFails = new HashMap<>();
    private final Map<String, Integer> itemFail = new HashMap<>();
    private final Map<String, Long> itemBlocked = new HashMap<>();
    private final Map<String, Integer> votes = new HashMap<>();
    private final Set<String> okEver = new HashSet<>();   // предметы, которые хоть раз успешно соединились
    private int merges, streak, failRecent, rtHold, rtDrag, rtGap, rtDelay;
    private boolean noBatch, healthy;
    private int busyWaits;   // подряд пауз «игра завершает объединения» без единого соединения
    private int autoHold, fails0, switches, gestureLogs, gen;   // способ жеста в режиме «auto» (0 — линия, >0 — с удержанием)
    private int badField, rwSame;
    private int huntLvl, huntCap = 9;                                   // подбор под заказ: уровень (0 — нет) и самые «дальние» соединения, которые ещё разрешены
    private final Set<Integer> protect = new HashSet<>();               // ячейки, которые нельзя соединять (игра подсветила их зелёной рамкой: предмет нужен заказу)
    private double rwX, rwY;
    private long lastSay, lastSeq = -1, nextWin, rwFirst;

    /** Рабочие значения скорости (для тестов и статуса). */
    public int rtDrag() { return rtDrag; }
    public int rtHold() { return rtHold; }
    public int rtGap() { return rtGap; }

    void reset() {
        pend.clear();
        blocked.clear();
        pairFails.clear();
        itemFail.clear();
        itemBlocked.clear();
        votes.clear();
        okEver.clear();
        openSeen.clear();
        openTaps.clear();
        queueAt = 0;
        queueLeft = -1;
        merges = 0;
        noBatch = false;
        lastSay = 0;
        lastSeq = -1;
        healthy = false;
        badField = 0;
        rwSame = 0;
        rwFirst = 0;
        // в режиме «auto» помним способ, который сработал в прошлый раз
        autoHold = "hold".equals(cfg.s("mDragAuto")) ? holdMs() : 0;
        fails0 = 0;
        switches = 0;
        gestureLogs = 0;
        gen = 0;
        busyWaits = 0;
        nextWin = dev.now() + 10000;
        initRuntime();
    }

    private int holdMs() { return cfg.i("mHold") > 0 ? cfg.i("mHold") : 150; }

    private boolean autoDrag() {
        String m = cfg.s("mDragMode");
        return !"hold".equals(m) && !"line".equals(m);
    }

    /** Удержание перед переносом: «line» — нет (простая линия, как в скрипте); «hold» — есть; «auto» — как сработало. */
    private int baseHold() {
        String m = cfg.s("mDragMode");
        if ("hold".equals(m)) return holdMs();
        if ("line".equals(m)) return 0;
        return autoHold;
    }

    private void initRuntime() {
        rtHold = baseHold();
        rtDrag = cfg.i("mDrag");
        rtGap = cfg.i("mGap");
        rtDelay = cfg.i("mDelay");
        streak = 0;
        failRecent = 0;
    }

    /** Что мешает запуску мерджа; null — всё готово. */
    public String problem() { return problem(false); }

    /** sort — для упорядочивания достаточно любых известных предметов, соединяемые не обязательны. */
    /** Для режима «только открывать»: нужен хотя бы один предмет с режимом «открывать нажатием». */
    public String problemOpen() {
        if (cfg.zone("mRegion") == null) return "Не задано поле мерджа. Откройте «Мердж» в приложении и обведите поле";
        for (MItem it : load(cfg)) if (it.opens() && it.sigs.size() > 0) return null;
        return "Нет предметов для открывания. Откройте «Мердж» → «Снять поле», добавьте сундук и выберите ему режим «открывать нажатием»";
    }

    public String problem(boolean sort) {
        if (cfg.zone("mRegion") == null) return "Не задано поле мерджа. Откройте «Мердж» в приложении и обведите поле";
        int n = 0;
        List<Cat> cs = loadCats(cfg);
        for (MItem it : load(cfg)) if ((sort ? !it.empty() : canMerge(it, cs)) && it.sigs.size() > 0) n++;
        if (n == 0) return sort ? "Нет известных предметов. Откройте «Мердж» → «Снять поле» и добавьте предметы"
            : "Нет предметов для соединения. Откройте «Мердж» → «Снять поле» и добавьте предметы (и проверьте категории)";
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
        int bh = baseHold(), bd = cfg.i("mDrag"), bg = cfg.i("mGap"), bl = cfg.i("mDelay");
        if (ok) {
            streak++;
            if (failRecent > 0) failRecent--;
            if (streak >= 8) {
                streak = 0;
                rtHold = bh <= 0 ? 0 : Math.max(Math.min(bh, 60), Math.max((int) Math.round(bh * 0.6), (int) Math.round(rtHold * 0.92)));
                rtDrag = Math.max(Math.min(bd, 80), Math.max((int) Math.round(bd * 0.6), (int) Math.round(rtDrag * 0.92)));
                rtGap = Math.max((int) Math.round(bg * 0.5), (int) Math.round(rtGap * 0.9));
                rtDelay = Math.max((int) Math.round(bl * 0.5), (int) Math.round(rtDelay * 0.9));
            }
        } else {
            streak = 0;
            failRecent = 4;
            rtHold = bh <= 0 ? 0 : Math.min(bh * 2 + 40, (int) Math.round(rtHold * 1.25) + 10);
            rtDrag = Math.min(bd * 2 + 40, (int) Math.round(rtDrag * 1.25) + 10);
            rtGap = Math.min(bg * 3 + 100, (int) Math.round(rtGap * 1.3) + 10);
            rtDelay = Math.min(bl * 2 + 100, (int) Math.round(rtDelay * 1.25) + 10);
        }
    }

    // ----- порядок и выбор пар -----
    private int catIndex(MItem it) {
        if (it.cat != null) for (int i = 0; i < cats.size(); i++) if (cats.get(i).id.equals(it.cat)) return i;
        return cats.size();
    }

    /** Приоритет соединения: категории по порядку, внутри — по списку или (стратегия «high/low») по уровню в цепочке. */
    private List<MItem> order() {
        final List<MItem> view = sorted(items, cats);
        final List<MItem> l = new ArrayList<>();
        for (MItem it : view) if (canMerge(it, cats)) l.add(it);
        String st = cfg.s("mStrategy");
        if (!"high".equals(st) && !"low".equals(st)) return l;
        // цепочки: предметы, связанные «следующим», образуют группу; группы — в порядке списка, внутри — по уровню
        final Map<String, Integer> pos = new HashMap<>(), lvl = chainLevels(items), grp = new HashMap<>();
        final Map<String, String> prev = new HashMap<>();
        for (int i = 0; i < view.size(); i++) pos.put(view.get(i).id, i);
        for (MItem it : items) if (it.next != null) prev.put(it.next, it.id);
        for (MItem it : items) {
            String cur = it.id;
            Set<String> seen = new HashSet<>();
            while (prev.containsKey(cur) && seen.add(cur)) cur = prev.get(cur);
            grp.put(it.id, pos.containsKey(cur) ? pos.get(cur) : pos.get(it.id));
        }
        final boolean high = "high".equals(st);
        Collections.sort(l, new Comparator<MItem>() {
            @Override public int compare(MItem a, MItem b) {
                int ca = catIndex(a), cb = catIndex(b);
                if (ca != cb) return ca - cb;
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

    // ----- подбор предметов под заказ -----
    private static final double[][] HL_PTS = {{0.10, 0.10}, {0.90, 0.10}, {0.10, 0.90}, {0.90, 0.90}, {0.5, 0.08}, {0.5, 0.92}, {0.08, 0.5}, {0.92, 0.5}};

    /**
     * Ячейка подсвечена игрой: нужный заказу предмет стоит на тёмно-зелёном фоне (с галочкой). Смотрим 8 точек у краёв ячейки —
     * там фон, а не сам предмет (зелёные предметы вроде миски с травой не мешают). На обычном поле таких точек нет совсем.
     */
    boolean highlighted(Frame f, Cell c) {
        double w = c.x2 - c.x1, h = c.y2 - c.y1;
        int k = 0;
        for (double[] p : HL_PTS) {
            int px = f.at(c.x1 + w * p[0], c.y1 + h * p[1]);
            int r = (px >> 16) & 0xFF, g = (px >> 8) & 0xFF, b = px & 0xFF;
            if (g > r + 25 && g > b + 15 && g >= 45 && g <= 140) k++;
        }
        return k >= 3;
    }

    /** Для проверки «что видит бот» в турнире: какие ячейки поля игра подсветила (предмет нужен заказу). */
    public String highlightReport(Frame f) {
        List<Cell> cells = cells();
        if (cells == null) return "Поле мерджа не задано — подсветку нужных заказу предметов бот не ищет.";
        if (f == null) return "Нет снимка экрана — подсветку нужных заказу предметов бот не ищет.";
        StringBuilder b = new StringBuilder();
        int n = 0;
        for (Cell c : cells) {
            if (c.masked || !highlighted(f, c)) continue;
            n++;
            if (n > 1) b.append("; ");
            b.append("ряд ").append(c.r + 1).append(", столбец ").append(c.c + 1);
        }
        if (n == 0) return "Зелёной подсветки на поле нет: нет заказа, который можно сдать, либо подсветка бота не видна.";
        return "Подсвечено зелёной рамкой (нужно заказу, бот это не соединяет): " + n + " — " + b + ".";
    }

    /** Что получится из предмета: заданный «следующий», а если не задан — предмет той же категории на уровень выше. */
    private static MItem resultOf(MItem p, Map<String, MItem> byId) {
        if (p.next != null && byId.containsKey(p.next)) return byId.get(p.next);
        if (p.cat != null && p.level > 0) {
            for (MItem o : byId.values()) if (o != p && p.cat.equals(o.cat) && o.level == p.level + 1) return o;
        }
        return null;
    }

    /**
     * Чем полезно соединение этого предмета, когда заказ ждёт: 0 — получится предмет, которого на поле нет (вдруг он и нужен);
     * 1 — получится второй экземпляр, из которого следующим соединением выйдет недостающий предмет; 2 — что получится, неизвестно;
     * 3 — ничего нового.
     */
    private Map<String, Integer> huntScores(List<MItem> order, List<Det> pool) {
        Map<String, Integer> cnt = new HashMap<>();
        for (Det d : pool) cnt.put(d.it.id, (cnt.containsKey(d.it.id) ? cnt.get(d.it.id) : 0) + 1);
        Map<String, MItem> byId = new HashMap<>();
        for (MItem it : items) byId.put(it.id, it);
        Map<String, Integer> out = new HashMap<>();
        for (MItem p : order) {
            MItem r = resultOf(p, byId);
            int s;
            if (r == null) s = 2;
            else {
                int c = cnt.containsKey(r.id) ? cnt.get(r.id) : 0;
                MItem r2 = resultOf(r, byId);
                if (c == 0) s = 0;
                else if (c == 1 && r2 != null && !cnt.containsKey(r2.id)) s = 1;
                else s = 3;
            }
            out.put(p.id, s);
        }
        return out;
    }

    private List<Pair> plan(List<Det> pool, int limit, long now) {
        List<Pair> out = new ArrayList<>();
        List<MItem> order = order();
        if (huntLvl > 0) {   // заказ ждёт: сначала соединения, после которых на поле появится недостающий предмет
            final Map<String, Integer> sc = huntScores(order, pool);
            List<MItem> l = new ArrayList<>();
            for (MItem it : order) if (sc.get(it.id) <= huntCap) l.add(it);
            Collections.sort(l, new Comparator<MItem>() {
                @Override public int compare(MItem a, MItem b) { return sc.get(a.id) - sc.get(b.id); }
            });
            order = l;
        }
        Set<Integer> used = new HashSet<>(protect);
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
    /** Все перетаскивания одной пачкой; если система пачку не принимает — по одному. */
    private void sendDrags(int[][] segs) {
        int n = segs.length;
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
    }

    private void launch(List<Pair> ps, Frame f) {
        int n = ps.size();
        int[][] segs = new int[n][];
        List<Pend> add = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Pair p = ps.get(i);
            segs[i] = new int[]{(int) Math.round(p.src.cell.cx), (int) Math.round(p.src.cell.cy),
                                (int) Math.round(p.dst.cell.cx), (int) Math.round(p.dst.cell.cy)};
            Pend e = new Pend();
            e.gen = gen;
            e.p = p;
            e.b0 = cellSig(f, p.src.cell);
            e.b1 = cellSig(f, p.dst.cell);
            add.add(e);
        }
        if (gestureLogs++ < 4) {
            StringBuilder sb = new StringBuilder();
            for (Pair q : ps) sb.append(" (").append(q.src.cell.r).append(",").append(q.src.cell.c).append(")→(").append(q.dst.cell.r).append(",").append(q.dst.cell.c).append(")");
            dev.log("merge", "жест: " + (rtHold > 0 ? "с удержанием " + rtHold + " мс" : "простая линия") + ", перенос " + rtDrag + " мс," + sb);
        }
        sendDrags(segs);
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
        final long pauseMs = Math.round(Math.max(0, cfg.d("mBusyPause")) * 1000);
        Boolean banner = null;           // «Подождите, завершаем объединения» — смотрим не больше раза за вызов
        boolean gameBusy = false, slowPause = false;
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
                fails0 = 0;
                busyWaits = 0;
                if (switches > 0 && autoDrag()) {   // после смены способа соединения пошли — запоминаем, что сработало
                    switches = 0;
                    cfg.set("mDragAuto", autoHold > 0 ? "hold" : "line");
                    dev.log("merge", "способ жеста выбран: " + (autoHold > 0 ? "с удержанием" : "простая линия"));
                }
                if (e.l1 != null) learnNext(p.it, e.l1);
            } else {
                if (e.gen != gen) continue;   // жест послан прежним способом, пока шла смена — это не про нынешний способ
                if (pauseMs > 0) {
                    if (banner == null) banner = gameBusyBanner();
                    if (banner) { gameBusy = true; continue; }   // игра дорабатывает прежние соединения и новые не берёт: не наша вина
                }
                bot.stats.mergeFails++;
                gestureFailed();
                // предмет, который ещё ни разу не соединялся, скорее всего просто не соединяется (макс. уровень) —
                // из-за него общую скорость не снижаем. Прошедший раньше: вместо замедления жестов — короткая пауза
                if (okEver.contains(p.it.id)) {
                    if (pauseMs > 0) slowPause = true; else adapt(false);
                }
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
        if (gameBusy || slowPause) breather(gameBusy, pauseMs);
    }

    private static final Pattern GAME_BUSY = Pattern.compile("ЗАВЕРШАЕМ\\s+ОБЪЕДИНЕНИ|ПОДОЖДИТЕ,?\\s+ЗАВЕРШАЕМ", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    /** Плашка игры «ПОДОЖДИТЕ, ЗАВЕРШАЕМ ОБЪЕДИНЕНИЯ» сверху экрана: пока она висит, новые соединения не принимаются. */
    private boolean gameBusyBanner() {
        try {
            Size sz = dev.size();
            List<Item> its = dev.scan(GAME_BUSY, 60, new Zone(0, sz.h * 0.03, sz.w, sz.h * 0.35), cfg.b("readGameOnly"));
            return its != null && !its.isEmpty();
        } catch (Types.Stopped e) {
            throw e;
        } catch (RuntimeException e) {
            dev.log("merge", "поиск плашки «завершаем объединения»: " + e);
            return false;
        }
    }

    /**
     * Пауза вместо замедления жестов, когда соединения не проходят. Жесты, отправленные до паузы и не давшие результата,
     * устарели — их забываем, чтобы не считать неудачами. Если плашка висит слишком долго подряд — пауза бота с подсказкой.
     */
    private void breather(boolean banner, long ms) {
        if (banner && ++busyWaits > 12) {
            busyWaits = 0;
            bot.autoPause("busy", "игра долго пишет «завершаем объединения» — проверьте, не зависла ли она");
            return;
        }
        String why = banner ? "игра завершает объединения" : "соединения не проходят";
        bot.say("⏳ " + (banner ? "Игра завершает объединения" : "Соединения не проходят") + " — жду " + Math.round(ms / 100.0) / 10.0 + " с…");
        dev.log("merge", why + ": пауза " + ms + " мс вместо замедления жестов");
        bot.sleepChecked(ms);
        for (Iterator<Pend> it = pend.iterator(); it.hasNext(); ) if (!it.next().changed) it.remove();
    }

    /**
     * Пока не получилось ни одного соединения, а жесты не проходят, в режиме «auto» меняем способ: простая линия ↔ с удержанием.
     * Если не помогло ни то, ни другое — пауза с понятным сообщением.
     */
    private void gestureFailed() {
        if (!okEver.isEmpty() || !autoDrag()) return;
        if (++fails0 < 5) return;
        fails0 = 0;
        if (++switches > 3) {
            switches = 0;
            bot.autoPause("drag", "жесты не срабатывают ни с удержанием, ни без. Проверьте, что точки нажатия лежат на предметах («Показать сетку»), и что в игре есть что соединять");
            return;
        }
        autoHold = autoHold > 0 ? 0 : holdMs();
        gen++;
        // прежние неудачи — из-за способа, а не из-за предметов: начинаем с чистого листа
        blocked.clear();
        pairFails.clear();
        itemFail.clear();
        itemBlocked.clear();
        initRuntime();
        String m = autoHold > 0 ? "жесты не проходят — пробую с удержанием перед переносом" : "жесты не проходят — пробую простую линию без удержания";
        dev.log("merge", m);
        bot.toast(m);
    }

    /** Что получилось на месте слияния — запоминаем как следующий предмет цепочки (после двух одинаковых наблюдений). */
    private void learnNext(MItem from, int[] after) {
        if (from.next != null) return;
        double[] d = new double[1];
        MItem to = nearest(items, after, d, cfg.d("mTol"));
        if (to == null || d[0] > tolOf(to, cfg.d("mTol")) || to == from || to.empty()) return;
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
    private static final Pattern QUEUE = Pattern.compile("СЛЕДУЮЩЕЕ\\s+ЯЙЦО(?:\\s+И\\s+ЕЩ[ЕЁ]\\s+([\\d\\s\\u00A0.,]*\\d))?", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private long queueAt;
    private int queueLeft = -1, queueMerges;

    /** Сколько яиц осталось в очереди: «СЛЕДУЮЩЕЕ ЯЙЦО И ЕЩЁ 3270» → 3270; «СЛЕДУЮЩЕЕ ЯЙЦО» без числа → 0; −1 — надписи не видно. 
     * Читается при запуске; дальше остаток считается сам (одно соединение — минус одно яйцо) и сверяется с экраном раз в «mQueueEvery»
     * соединений; если надписи не было видно — повтор через 15 с; пока соединений нет (режим «только открывать») — раз в минуту. */
    int queueLeft() {
        long now = dev.now();
        boolean due = queueAt == 0 || merges - queueMerges >= Math.max(1, cfg.i("mQueueEvery"))
            || (queueLeft < 0 && now - queueAt >= 15000) || now - queueAt >= 60000;
        // одно соединение — одно яйцо из очереди: между чтениями считаем сами
        if (!due) return queueLeft < 0 ? -1 : Math.max(0, queueLeft - (merges - queueMerges));
        queueAt = now;
        queueMerges = merges;
        try {
            Size sz = dev.size();
            List<Item> its = dev.scan(QUEUE, 60, new Zone(0, sz.h * 0.66, sz.w, sz.h * 0.93), cfg.b("readGameOnly"));
            if (its != null) {
                for (Item it : its) {
                    java.util.regex.Matcher m = QUEUE.matcher(it.t);
                    if (!m.find()) continue;
                    if (m.group(1) == null) { queueLeft = 0; return queueLeft; }
                    String d = m.group(1).replaceAll("\\D", "");
                    if (d.length() > 0 && d.length() < 10) { queueLeft = Integer.parseInt(d); return queueLeft; }
                }
            }
        } catch (Types.Stopped e) {
            throw e;
        } catch (RuntimeException e) {
            dev.log("merge", "очередь яиц: " + e);
        }
        queueLeft = -1;
        return queueLeft;
    }

    private String stopWhy(Scan sc) {
        int lim = cfg.i("mStopMerges");
        if (lim > 0 && merges >= lim) return "выполнено " + merges + " соединений";
        int ql = cfg.i("mStopQueue");
        if (sc != null && ql > 0) {
            int left = queueLeft();
            if (left >= 0 && left <= ql) return "в очереди осталось яиц: " + left + " (предел " + ql + ")";
        }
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

    // ----- окна с наградами -----
    private static final Pattern BUY = Pattern.compile("КУПИТЬ|ПОКУП|ОПЛАТ|ЗВ[ЕЁ]ЗД|BUY|PAY|STARS|\\bTON\\b", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    /**
     * Закрывает окно награды «по виду»: жёлтая кнопка «Забрать» или белый крестик. band — только нижняя полоса (быстро).
     * Кнопки с надписью про покупку не нажимаются; если одно и то же место нажато больше 4 раз за 30 с — пауза (что-то не так).
     */
    boolean rewardClick(Frame f, boolean band) {
        if (f == null || !cfg.b("mRewardAuto")) return false;
        Rewards.Hit h;
        try {
            h = Rewards.find(f, band);
        } catch (RuntimeException e) {
            dev.log("merge", "поиск награды: " + e);
            return false;
        }
        if (h == null) return false;
        if (h.button) {
            try {
                List<Item> buy = dev.scan(BUY, 40, new Zone(h.x - h.w / 2 - 12, h.y - h.h / 2 - 12, h.x + h.w / 2 + 12, h.y + h.h / 2 + 12), false);
                if (buy != null && !buy.isEmpty()) {
                    dev.log("merge", "жёлтая кнопка «" + buy.get(0).t + "» — это покупка, не нажимаю");
                    return false;
                }
            } catch (Types.Stopped e) {
                throw e;
            } catch (RuntimeException e) {
                dev.log("merge", "проверка надписи кнопки: " + e);
            }
        }
        long now = dev.now();
        if (now - rwFirst > 30000 || Math.hypot(h.x - rwX, h.y - rwY) > Math.max(16, Math.min(h.w, 80))) {
            rwFirst = now;
            rwSame = 0;
        }
        rwX = h.x;
        rwY = h.y;
        if (++rwSame > 4) {
            rwSame = 0;
            rwFirst = 0;
            bot.autoPause("reward", "окно награды не закрывается — нажмите «Забрать» сами и продолжите");
            return true;
        }
        bot.say(h.button ? "🎁 Забираю награду…" : "✖ Закрываю окно…");
        dev.log("merge", (h.button ? "кнопка награды" : "крестик") + " в " + Math.round(h.x) + "," + Math.round(h.y));
        dev.tap((int) Math.round(h.x), (int) Math.round(h.y), 60);
        bot.stats.wins++;
        bot.sleep(600);
        return true;
    }

    /**
     * Следит за полем: если оно перестало узнаваться — закрывает окна (награды, потом текстовые), иначе пауза;
     * время от времени проверяет окна и просто так. true — было действие/пауза, кадр устарел.
     */
    private boolean watchField(Frame f, Scan sc, boolean pendEmpty) {
        if (cfg.b("mGuardField")) {
            int free = sc.total - sc.busy - sc.masked;
            if (free <= 0 || sc.known() >= free * 0.3) { healthy = true; badField = 0; }
            else if (healthy && ++badField >= 3) {
                badField = 0;
                if (rewardClick(f, false) || windowsClosed()) return true;
                healthy = false;
                bot.autoPause("field", "поле не распознаётся — возможно, всплыло окно или поле сдвинулось");
                return true;
            }
        }
        if (cfg.d("mWinEvery") > 0 && pendEmpty && dev.now() >= nextWin) {
            nextWin = dev.now() + (long) (Math.max(2, cfg.d("mWinEvery")) * 1000);
            if (rewardClick(f, true) || windowsClosed()) return true;
        }
        return false;
    }

    // ---------- названия с карточки предмета ----------
    /** Карточка выбранной ячейки внизу экрана: «ЯЙЦО ЛЮБВИ [6] …» → категория «Яйцо любви», уровень 6. */
    public static final class Card {
        public String category;                 // как показывать
        public String key;                      // категория в верхнем регистре — для сравнения
        public int level;                       // 0 — не разобрано
        public final List<String> texts = new ArrayList<>();
        public boolean ok() { return category != null && level > 0; }
        public String sameKey() { return key + "|" + level; }
    }

    private static final Pattern LEVEL = Pattern.compile("\\[\\s*(\\d+)\\s*\\]");

    private static String tidy(String s) {
        s = s.replace('\u00A0', ' ').replaceAll("\\s+", " ").trim();
        s = s.replaceAll("^[^\\p{L}\\p{N}]+", "").replaceAll("[^\\p{L}\\p{N}]+$", "");
        return s;
    }

    static String sentence(String s) {
        if (s.isEmpty()) return s;
        String low = s.toLowerCase(new java.util.Locale("ru"));
        return low.substring(0, 1).toUpperCase(new java.util.Locale("ru")) + low.substring(1);
    }

    /** Разбор надписей карточки. rowTol — на сколько пикселей по вертикали надписи считаются одной строкой. */
    public static final String CARD_IGNORE = "БОНУС|СЛЕДУЮЩ|СОЕДИНИ|ОТКРЫТЬ|СДАТЬ|ШАНС|ДЖЕКПОТ|^[a-z ]+$";

    private static Pattern ignorePattern(String re) {
        try { return Pattern.compile(re == null || re.isEmpty() ? "(?!)" : re, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE); }
        catch (RuntimeException e) { return Pattern.compile(CARD_IGNORE, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE); }
    }

    private static boolean hasLetters(String t) {
        int n = 0;
        for (int i = 0; i < t.length(); i++) if (Character.isLetter(t.charAt(i))) n++;
        return n >= 2;
    }

    public static Card parseCard(List<Item> its, double rowTol) { return parseCard(its, rowTol, CARD_IGNORE); }

    /**
     * ignore — шаблон надписей, которые лежат «под» карточкой (в дереве экрана они остаются, хотя не видны): «БОНУС СТАИ»,
     * «СЛЕДУЮЩЕЕ ЯЙЦО…», «СОЕДИНИ УР. 1-2» и т. п. Название — ближайшая слева от «[N]» надпись той же строки, не из этого списка.
     */
    public static Card parseCard(List<Item> its, double rowTol, String ignore) {
        Pattern skip = ignorePattern(ignore);
        Card c = new Card();
        List<Item> l = new ArrayList<>(its);
        Collections.sort(l, new Comparator<Item>() {
            @Override public int compare(Item a, Item b) { return a.cy != b.cy ? Double.compare(a.cy, b.cy) : Double.compare(a.cx, b.cx); }
        });
        for (Item it : l) c.texts.add(it.t + "  @" + Math.round(it.cx) + "," + Math.round(it.cy));
        for (Item it : l) {
            java.util.regex.Matcher m = LEVEL.matcher(it.t);
            if (!m.find()) continue;
            String before = tidy(it.t.substring(0, m.start()));
            if (!hasLetters(before) || skip.matcher(before).find()) {   // «[6]» отдельной надписью — название слева в той же строке
                Item best = null;
                for (Item o : l) {
                    if (o == it || LEVEL.matcher(o.t).find() || Math.abs(o.cy - it.cy) > rowTol || o.cx >= it.cx) continue;
                    String t = tidy(o.t);
                    if (!hasLetters(t) || skip.matcher(t).find()) continue;
                    if (best == null || o.cx > best.cx) best = o;
                }
                before = best == null ? "" : tidy(best.t);
            }
            int lv;
            try { lv = Integer.parseInt(m.group(1)); } catch (NumberFormatException e) { continue; }
            if (before.isEmpty() || lv <= 0) continue;
            c.key = before.toUpperCase(new java.util.Locale("ru"));
            c.category = sentence(before);
            c.level = lv;
            break;
        }
        return c;
    }

    Zone cardZonePx() {
        Zone z = cfg.zone("mCardZone");
        if (z == null) z = new Zone(0.05, 0.73, 0.95, 0.88);
        Size s = dev.size();
        return new Zone(z.x1 * s.w, z.y1 * s.h, z.x2 * s.w, z.y2 * s.h);
    }

    /** Читает карточку, которая сейчас показана внизу (после нажатия на предмет). */
    public Card readCard() {
        List<Item> its = dev.scan(Pattern.compile(".+", Pattern.DOTALL), 90, cardZonePx(), cfg.b("readGameOnly"));
        String ig = cfg.s("mCardIgnore");
        return parseCard(its == null ? new ArrayList<Item>() : its, dev.size().h * 0.012, ig == null ? CARD_IGNORE : ig);
    }

    /** Результат опроса одной группы ячеек. */
    public static final class Named {
        public Cand cand;
        public Card card;       // null — карточка не появилась
        public boolean stale;   // карточка осталась от прежней ячейки — не годится
    }

    /**
     * Нажимает по разу на первую ячейку каждой группы, читает карточку. Кнопок карточки не трогает. Если 4 раза подряд
     * ничего не прочиталось — прекращает (скорее всего, текст карточки не виден боту). Остальные группы приходят без карточки.
     */
    public List<Named> readNames(Frame f0, List<Cand> found) {
        List<Named> out = new ArrayList<>();
        Card prev = readCard();
        int bad = 0;
        long wait = Math.max(200, cfg.l("mCardWait"));
        double tol = Math.max(3, cfg.d("mCellTol"));
        for (Cand k : found) {
            Named n = new Named();
            n.cand = k;
            out.add(n);
            if (bad >= 4) continue;
            Frame before = dev.frame();
            int[] b0 = before == null ? null : sig(before, k.x1, k.y1, k.x2, k.y2);
            dev.tap((int) Math.round((k.x1 + k.x2) / 2), (int) Math.round((k.y1 + k.y2) / 2), 60);
            Card c = null;
            for (int t = 0; t < 3; t++) {
                dev.sleep(t == 0 ? wait : 300);
                c = readCard();
                if (c.ok()) break;
            }
            if (!c.ok()) { n.card = c; bad++; continue; }
            // та же карточка, что и у прошлой ячейки, а сама ячейка не изменилась (не выбралась) — это прежняя карточка
            Frame after = dev.frame();
            boolean changed = b0 == null || after == null || diff(b0, sig(after, k.x1, k.y1, k.x2, k.y2)) >= tol;
            if (prev != null && prev.ok() && prev.sameKey().equals(c.sameKey()) && !changed) { n.stale = true; bad++; continue; }
            n.card = c;
            prev = c;
            bad = 0;
        }
        return out;
    }

    private static final Pattern NAME_LEVEL = Pattern.compile("^(.*?)\\s*\\[\\s*(\\d+)\\s*\\]$");

    private static String squash(String s) {
        return s == null ? "" : s.replace('\u00A0', ' ').replaceAll("\\s+", " ").trim();
    }

    /** Ключ карточки: «НАЗВАНИЕ|уровень» (верхний регистр, пробелы по одному). */
    static String cardKey(String category, int level) {
        return squash(category).toUpperCase(new java.util.Locale("ru")) + "|" + level;
    }

    /** Ключ карточки предмета: запомненный при добавлении по названию, а у остальных — из имени вида «Яйцо любви [6]». */
    static String cardKeyOf(MItem it) {
        if (it.card != null) return it.card;
        java.util.regex.Matcher m = NAME_LEVEL.matcher(squash(it.name));
        if (!m.find() || squash(m.group(1)).isEmpty()) return null;
        try { return cardKey(m.group(1), Integer.parseInt(m.group(2))); } catch (NumberFormatException e) { return null; }
    }

    /** Предмет с таким названием (без учёта регистра и лишних пробелов) в любой категории; null — нет. */
    public static MItem findByName(List<MItem> items, String name) {
        String n = squash(name).toLowerCase(new java.util.Locale("ru"));
        if (n.isEmpty()) return null;
        for (MItem it : items) if (!it.empty() && squash(it.name).toLowerCase(new java.util.Locale("ru")).equals(n)) return it;
        return null;
    }

    /**
     * Добавляет предмет по карточке: категория = название, уровень из скобок. Если такой предмет уже есть — это ещё один его вид:
     * ищем по названию карточки среди ВСЕХ категорий (предмет могли перенести в другую или переименовать), а не только в одноимённой.
     * Новая категория и новый предмет появляются, только если такого предмета нет нигде. Возвращает предмет (новый или прежний).
     */
    public static MItem addNamed(Cfg cfg, String category, int level, int[] sig) {
        String key = cardKey(category, level);
        List<Cat> cats = loadCats(cfg);
        Cat own = null;   // категория с названием карточки, если она есть
        for (Cat c : cats) if (c.name.equalsIgnoreCase(squash(category))) { own = c; break; }
        List<MItem> items = load(cfg);
        MItem same = null;
        for (MItem it : items) {
            if (it.empty() || !key.equals(cardKeyOf(it))) continue;
            // из нескольких одноимённых (старые дубли) берём лежащий в категории с этим названием, иначе первый
            if (same == null || (own != null && own.id.equals(it.cat) && !own.id.equals(same.cat))) same = it;
        }
        if (same != null) {
            if (sig != null) addSample(cfg, same.id, sig);
            return remember(cfg, same.id, key, level);
        }
        if (own == null) own = addCat(cfg, squash(category));
        items = load(cfg);
        for (MItem it : items) {
            if (own.id.equals(it.cat) && it.level == level) {   // предмет этой категории с тем же уровнем, названный вручную по-другому
                if (sig != null) addSample(cfg, it.id, sig);
                return remember(cfg, it.id, key, level);
            }
        }
        MItem it = addItem(cfg, squash(category) + " [" + level + "]", MERGE, sig, own.id);
        return remember(cfg, it.id, key, level);
    }

    /** Запоминает у предмета ключ карточки (если не было) и уровень (если не задан). Возвращает свежую копию. */
    private static MItem remember(Cfg cfg, String id, String key, int level) {
        List<MItem> items = load(cfg);
        MItem res = null;
        for (MItem x : items) {
            if (!x.id.equals(id)) continue;
            if (x.card == null) x.card = key;
            if (x.level <= 0) x.level = level;
            res = x;
        }
        save(cfg, items);
        return res;
    }

    /** Цепочки по уровням: в каждой категории предмет уровня N → предмет уровня N+1 (если «следующий» ещё не задан вручную). Возвращает число связей. */
    public static int linkByLevel(Cfg cfg) {
        int n = 0;
        List<MItem> items = load(cfg);
        for (MItem a : items) {
            if (a.level <= 0 || a.cat == null || a.next != null) continue;
            for (MItem b : items) {
                if (b != a && a.cat.equals(b.cat) && b.level == a.level + 1) {
                    if (setNext(cfg, a.id, b.id)) n++;
                    break;
                }
            }
        }
        return n;
    }

    // ----- предметы «открывать нажатием» -----
    private final Map<Integer, Long> openSeen = new HashMap<>();   // ячейка → когда впервые увидели готовый предмет
    private final Map<Integer, long[]> openTaps = new HashMap<>(); // ячейка → {время последнего нажатия, нажатий подряд, пауза до}

    /**
     * Нажимает на предметы с режимом «открывать нажатием». Предмет должен простоять готовым не меньше 0,6 с (не мелькнуть),
     * повторно нажимаем не чаще раза в «mOpenGap»; если после трёх нажатий он всё ещё на месте — оставляем его на 2 минуты.
     * Окно награды после открытия закрывается обычным способом. true — было нажатие (кадр устарел).
     */
    private boolean openReady(Scan sc) {
        long now = dev.now();
        Set<Integer> present = new HashSet<>();
        Det target = null;
        for (Det x : sc.dets) {
            if (!x.it.opens()) continue;
            present.add(x.cell.idx);
            Long first = openSeen.get(x.cell.idx);
            if (first == null) { openSeen.put(x.cell.idx, now); continue; }
            if (target != null || now - first < 600) continue;
            long[] r = openTaps.get(x.cell.idx);
            if (r != null && now < r[2]) continue;
            if (r != null && now - r[0] < Math.max(1000, cfg.l("mOpenGap"))) continue;
            target = x;
        }
        openSeen.keySet().retainAll(present);
        if (target == null) return false;
        long[] r = openTaps.get(target.cell.idx);
        if (r == null || now - r[0] > 30000) { r = new long[]{0, 0, 0}; openTaps.put(target.cell.idx, r); }
        if (r[1] >= 3) {
            r[1] = 0;
            r[2] = now + 120000;
            bot.toast("«" + target.it.name + "» не открывается после трёх нажатий — оставляю на 2 минуты");
            dev.log("merge", "предмет «" + target.it.name + "» не открылся, пауза 2 минуты");
            return false;
        }
        r[0] = now;
        r[1]++;
        bot.say("📦 Открываю «" + target.it.name + "»…");
        dev.log("merge", "открываю «" + target.it.name + "» в ячейке " + target.cell.r + "," + target.cell.c);
        dev.tap((int) Math.round(target.cell.cx), (int) Math.round(target.cell.cy), 60);
        bot.stats.opened++;
        // Нажатие на готовый сундук открывает снизу окно «МОЖНО ОТКРЫТЬ!» с жёлтой кнопкой «ОТКРЫТЬ СУНДУК»; после её нажатия идёт
        // анимация (несколько секунд), награда падает на поле, таймер запускается заново
        Pattern ready = openPattern("mOpenReady", "МОЖНО ОТКРЫТЬ");
        Pattern btn = openPattern("mOpenBtn", "^ОТКРЫТЬ( СУНДУК| ЯЙЦО)?[!.]?$");
        List<Item> bt = null;
        for (int i = 0; i < 6 && bot.isRunning(); i++) {
            bot.sleep(i == 0 ? 600 : 300);
            List<Item> rd = dev.scan(ready, 60, null, cfg.b("readGameOnly"));
            if (rd != null && !rd.isEmpty()) {
                bt = dev.scan(btn, 40, null, cfg.b("readGameOnly"));
                if (bt != null && !bt.isEmpty()) break;
            }
        }
        if (bt == null || bt.isEmpty()) {
            // окно не появилось или сундук ещё не готов — ничего не нажимаем, чтобы не потратить ресурсы
            bot.autoPause("open", "после нажатия на «" + target.it.name + "» нет окна «МОЖНО ОТКРЫТЬ!». Если открылось другое окно — закройте его сами и продолжите");
            return true;
        }
        Item b0 = bt.get(0);
        for (Item x : bt) if (x.cy > b0.cy) b0 = x;   // кнопка внизу окна
        dev.tap((int) Math.round(b0.cx), (int) Math.round(b0.cy), 60);
        bot.say("📦 Сундук открывается…");
        waitFieldBack(Math.max(4000, cfg.l("mOpenWait")), cfg.b("mChestTap"));
        return true;
    }

    private Pattern openPattern(String key, String def) {
        String re = cfg.s(key);
        try { return Pattern.compile(re == null || re.isEmpty() ? def : re, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE); }
        catch (RuntimeException e) { return Pattern.compile(def, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE); }
    }

    /**
     * Ждёт, пока после анимации поле снова распознаётся (три кадра подряд), но не дольше maxMs.
     * tapChest: во время анимации открытия нажимает на сундук посреди экрана — тогда предметы падают в очередь.
     * Первые «mChestTaps» нажатий делаются в любом случае (под затемнением поле может «узнаваться»), дальше — пока поле не вернулось.
     */
    private void waitFieldBack(long maxMs, boolean tapChest) {
        long t0 = dev.now(), lastTap = 0;
        int good = 0, taps = 0;
        bot.sleep(Math.max(0, cfg.l("mChestWait")));   // анимация только началась, сундук появляется
        Pt chest = tapChest ? cfg.pt("mChestPt") : null;
        Size sz = chest == null ? null : dev.size();
        while (bot.isRunning() && dev.now() - t0 < maxMs) {
            if (chest != null && (taps < Math.max(0, cfg.i("mChestTaps")) || good == 0) && dev.now() - lastTap >= 1100) {
                lastTap = dev.now();
                taps++;
                dev.tap((int) Math.round(chest.x * sz.w), (int) Math.round(chest.y * sz.h), 60);
                good = 0;
                bot.sleep(400);
                continue;
            }
            Frame g = grab();
            List<Cell> cs = g == null ? null : cells();
            if (g != null && cs != null) {
                Scan sc = scan(g, cs, null, items);
                int free = sc.total - sc.masked;
                if (free > 0 && sc.known() >= free * 0.5) { if (++good >= 2) { if (taps > 0) dev.log("merge", "сундук: нажатий " + taps); return; } } else good = 0;
            }
            bot.sleep(500);
        }
        dev.log("merge", "после открытия поле не вернулось за " + maxMs + " мс");
    }

    /** Режим «только открывать»: ничего не соединяет, нажимает на готовые предметы с режимом «открывать нажатием» (сундук после таймера). */
    public void openBody() {
        reset();
        items = load(cfg);
        cats = loadCats(cfg);
        String p = problemOpen();
        if (p != null) { bot.stop(p); bot.toast(p); return; }
        int grabFail = 0, idleN = 0;
        long idleSince = 0;
        bot.say("🎁 Открываю готовые предметы…" + bot.stopSummary());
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
            Scan sc = scan(f, cells, null, items);
            if (watchField(f, sc, true)) continue;
            why = stopWhy(sc);
            if (why != null) { bot.autoStop(why); break; }
            if (openReady(sc)) { idleN = 0; idleSince = 0; continue; }
            if (idleSince == 0) idleSince = dev.now();
            double stopMin = cfg.d("mIdleStop");
            if (stopMin > 0 && dev.now() - idleSince >= stopMin * 60000) {
                bot.autoStop("нечего открывать уже " + Bot.trim(stopMin) + " мин.");
                break;
            }
            say("🎁 Жду готовые предметы… (открыто: " + bot.stats.opened + ")" + bot.stopSummary(), false);
            bot.sleepChecked(Math.min(cfg.l("mIdle") * (1 + Math.min(idleN++, 4)), 5000));
        }
    }

    /** Основной цикл режима «Мердж». */
    public void body() { body(false); }

    /** tournament — режим «Турнир» вместе с мерджем: заказы сдаются при каждой возможности. */
    public void body(boolean tournament) {
        final boolean tourOn = tournament || cfg.b("mTourAlso");
        // «Турнир» без «соединять всё»: соединяем только то, что подбирает недостающие предметы, пока заказ ждёт
        final boolean onlyHunt = tournament && !cfg.b("mTourMerge");
        reset();
        items = load(cfg);
        cats = loadCats(cfg);
        String p = problem();
        if (p != null) { bot.stop(p); bot.toast(p); return; }
        Set<Integer> busy = new HashSet<>();
        int grabFail = 0, idleN = 0;
        long idleSince = 0;
        bot.say((tournament ? "🏆 Турнир: запуск…" : "🧩 Мердж: запуск…") + bot.stopSummary());
        bot.sleep(300);
        while (bot.isRunning()) {
            if (!bot.waitIfPaused()) break;
            if (bot.guardCheck(1500)) continue;
            String why = stopWhy(null);
            if (why != null) { bot.autoStop(why); break; }
            boolean deliver = false;
            if (tourOn) {   // сдача заказов важнее соединений: пока кнопка «СДАТЬ» видна, новых соединений не начинаем
                why = bot.tour.stopWhy();
                if (why == null && tournament) why = bot.tour.idleWhy();
                if (why != null) { bot.autoStop(why); break; }
                deliver = bot.tour.offer();
                if (deliver && pend.isEmpty() && bot.tour.step(false)) { idleSince = 0; idleN = 0; continue; }
            }

            Frame f = grab();
            if (f == null) {
                if (++grabFail >= 3) { grabFail = 0; bot.autoPause("app", "нет снимков экрана — нужен захват экрана"); }
                bot.sleep(600);
                continue;
            }
            grabFail = 0;
            List<Cell> cells = cells();
            resolve(f, cells);
            if (deliver) { bot.sleep(pend.isEmpty() ? 0 : 40); continue; }   // кнопка «СДАТЬ» видна: ждём конца начатых соединений и сдаём
            busy.clear();
            for (Pend e : pend) { busy.add(e.p.src.cell.idx); busy.add(e.p.dst.cell.idx); }
            Scan sc = scan(f, cells, busy, items);

            // поле перестало распознаваться (окно, акция, чужой экран) и периодическая проверка окон
            if (watchField(f, sc, pend.isEmpty())) continue;
            why = stopWhy(sc);
            if (why != null) { bot.autoStop(why); break; }

            // готовые к открытию предметы (сундук, у которого вышел таймер) — нажать
            if (openReady(sc)) continue;

            int limit = Math.max(1, Math.min(8, cfg.i("mMulti")));
            // заказ ждёт без кнопки: предметы, нужные заказу (зелёная рамка), не трогаем; соединяем то, что даст недостающие
            huntLvl = tourOn ? bot.tour.huntLevel() : 0;
            huntCap = onlyHunt && huntLvl == 1 ? 1 : 9;
            protect.clear();
            if (tourOn) for (Cell c : cells) if (!c.masked && highlighted(f, c)) protect.add(c.idx);
            if (onlyHunt) limit = Math.min(limit, 2);
            List<Pair> ps = onlyHunt && huntLvl == 0 ? new ArrayList<Pair>() : plan(sc.dets, limit, dev.now());
            int lim = cfg.i("mStopMerges");
            if (lim > 0) {   // не начинать больше, чем нужно до остановки
                int left = lim - merges - pend.size();
                if (left <= 0 && !pend.isEmpty()) { bot.sleep(40); continue; }
                while (ps.size() > Math.max(0, left)) ps.remove(ps.size() - 1);
            }
            int qlim = cfg.i("mStopQueue");
            if (qlim > 0) {   // не начинать больше соединений, чем осталось до предела очереди
                int est = queueLeft();
                if (est >= 0) {
                    int left = est - qlim - pend.size();
                    if (left <= 0 && !pend.isEmpty()) { bot.sleep(40); continue; }
                    while (ps.size() > Math.max(0, left)) ps.remove(ps.size() - 1);
                }
            }
            if (ps.isEmpty()) {
                if (!pend.isEmpty()) {
                    say("🧩 Жду результат: " + pend.size() + " соед. · всего: " + merges, false);
                    bot.sleep(40);
                    continue;
                }
                if (!tournament) {   // в турнире тишину отслеживает «mTourIdle» (заказов нет)
                    if (idleSince == 0) idleSince = dev.now();
                    double stopMin = cfg.d("mIdleStop");
                    if (stopMin > 0 && dev.now() - idleSince >= stopMin * 60000) {
                        bot.autoStop("нечего соединять уже " + Bot.trim(stopMin) + " мин.");
                        break;
                    }
                }
                if (onlyHunt) {
                    say("🏆 Жду заказ… сдано: " + bot.stats.delivered + (huntLvl > 0 ? "\nподбираю: подходящих соединений нет" : "") + bot.stopSummary(), false);
                } else {
                    say("🧩 Нечего соединять, жду… (соединений: " + merges + ")" + (sc.unknown > 0 ? "\nне опознано ячеек: " + sc.unknown : "") + bot.stopSummary(), false);
                }
                long nap = Math.min(cfg.l("mIdle") * (1 + Math.min(idleN++, 4)), 6000);
                if (tourOn) nap = Math.min(nap, Math.max(150, cfg.l("mTourPoll")));   // кнопка «СДАТЬ» может появиться в любой момент
                bot.sleepChecked(nap);
                continue;
            }
            idleN = 0;
            idleSince = 0;
            StringBuilder nm = new StringBuilder();
            for (Pair q : ps) { if (nm.length() > 0) nm.append(", "); nm.append("«").append(q.it.name).append("»"); }
            say((huntLvl > 0 ? "🔎 Подбираю под заказ: " : "🧩 Соединяю ") + nm + "…\nвсего: " + merges + (pend.size() > 0 ? " (в процессе " + pend.size() + ")" : "") + bot.stopSummary(), true);
            launch(ps, f);
            bot.sleep(Math.max(0, rtDelay));
        }
    }

    // ---------- упорядочивание поля ----------
    /** Место предмета в упорядоченном поле: сначала «не трогать», потом соединяемые по категориям, внутри — по уровню цепочки. */
    private Map<String, Integer> sortRanks() {
        final List<MItem> view = sorted(items, cats);
        final Map<String, Integer> pos = new HashMap<>(), lvl = chainLevels(items);
        for (int i = 0; i < view.size(); i++) pos.put(view.get(i).id, i);
        final boolean low = "low".equals(cfg.s("mStrategy"));
        List<MItem> l = new ArrayList<>(view);
        Collections.sort(l, new Comparator<MItem>() {
            @Override public int compare(MItem a, MItem b) {
                boolean ma = canMerge(a, cats), mb = canMerge(b, cats);
                if (ma != mb) return ma ? 1 : -1;
                if (ma) {
                    int ca = catIndex(a), cb = catIndex(b);
                    if (ca != cb) return ca - cb;
                    int d = low ? lvl.get(a.id) - lvl.get(b.id) : lvl.get(b.id) - lvl.get(a.id);
                    if (d != 0) return d;
                }
                return pos.get(a.id) - pos.get(b.id);
            }
        });
        Map<String, Integer> rank = new HashMap<>();
        for (int i = 0; i < l.size(); i++) rank.put(l.get(i).id, i);
        return rank;
    }

    /** Ждёт, пока ячейки после перестановки успокоятся (анимация), но не дольше двух «mWait». */
    private void waitSteady(List<Cell> involved, int[][] before) {
        long start = dev.now(), settle = Math.max(50, cfg.l("mSettle")), wait = Math.max(300, cfg.l("mWait"));
        double cellTol = cfg.d("mCellTol"), steadyTol = Math.max(4, cellTol * 0.5);
        int[][] last = null;
        long lastChange = start;
        boolean changed = false;
        while (bot.isRunning()) {
            bot.sleep(50);
            Frame g = dev.frame();
            long now = dev.now();
            if (g != null) {
                int[][] cur = new int[involved.size()][];
                for (int i = 0; i < cur.length; i++) cur[i] = cellSig(g, involved.get(i));
                for (int i = 0; i < cur.length; i++) if (diff(before[i], cur[i]) > cellTol) changed = true;
                if (last == null) lastChange = now;
                else for (int i = 0; i < cur.length; i++) if (diff(last[i], cur[i]) > steadyTol) { lastChange = now; break; }
                last = cur;
            }
            if (changed && now - lastChange >= settle) return;
            if (!changed && now - start > wait) return;
            if (now - start > wait * 2) return;
        }
    }

    /**
     * Режим «Упорядочить поле»: занятые ячейки переставляются так, чтобы одинаковые предметы стояли рядом, а порядок
     * шёл по категориям и уровням. Игра при перетаскивании на другой предмет меняет их местами — этим и пользуемся.
     */
    public void sortBody() {
        reset();
        items = load(cfg);
        cats = loadCats(cfg);
        String p = problem(true);
        if (p != null) { bot.stop(p); bot.toast(p); return; }
        final Map<String, Integer> rank = sortRanks();
        final int MAX = 300;
        int grabFail = 0, failRounds = 0, lastBad = Integer.MAX_VALUE, moves = 0;
        bot.say("🧹 Упорядочиваю поле…" + bot.stopSummary());
        bot.sleep(300);
        while (bot.isRunning()) {
            if (!bot.waitIfPaused()) break;
            if (bot.guardCheck(1500)) continue;
            String why = bot.stopReason();
            if (why != null) { bot.autoStop(why); break; }
            Frame f = grab();
            if (f == null) {
                if (++grabFail >= 3) { grabFail = 0; bot.autoPause("app", "нет снимков экрана — нужен захват экрана"); }
                bot.sleep(600);
                continue;
            }
            grabFail = 0;
            List<Cell> cells = cells();
            Scan sc = scan(f, cells, null, items);
            if (watchField(f, sc, true)) continue;

            final List<Det> dets = sc.dets;   // в порядке ячеек
            int n = dets.size();
            final MItem[] cur = new MItem[n];
            MItem[] want = new MItem[n];
            for (int i = 0; i < n; i++) { cur[i] = dets.get(i).it; want[i] = cur[i]; }
            java.util.Arrays.sort(want, new Comparator<MItem>() {   // сортировка устойчива: одинаковые не путаются
                @Override public int compare(MItem a, MItem b) { return rank.get(a.id) - rank.get(b.id); }
            });
            int bad = 0;
            for (int i = 0; i < n; i++) if (cur[i] != want[i]) bad++;
            if (bad == 0) {
                bot.autoStop("поле упорядочено (перестановок: " + moves + (sc.unknown > 0 ? ", не опознано ячеек: " + sc.unknown : "") + ")");
                break;
            }
            if (bad >= lastBad) {
                if (++failRounds >= 3) {
                    bot.autoStop("перестановки не проходят — проверьте поле и сетку (осталось не на месте: " + bad + ")");
                    break;
                }
            } else {
                failRounds = 0;
            }
            lastBad = bad;
            if (moves >= MAX) { bot.autoStop("сделано " + MAX + " перестановок — на сегодня хватит (не на месте: " + bad + ")"); break; }

            // план: на каждое неверное место ставим нужный предмет из другой неверной ячейки; ячейка — в пачке один раз
            int limit = Math.max(1, Math.min(6, cfg.i("mMulti")));
            Set<Integer> used = new HashSet<>();
            List<int[]> segs = new ArrayList<>();
            List<Cell> involved = new ArrayList<>();
            for (int k = 0; k < n && segs.size() < limit && moves + segs.size() < MAX; k++) {
                if (cur[k] == want[k] || used.contains(k)) continue;
                int j = -1;
                for (int q = k + 1; q < n && j < 0; q++) if (!used.contains(q) && cur[q] == want[k] && cur[q] != want[q]) j = q;
                for (int q = 0; q < k && j < 0; q++) if (!used.contains(q) && cur[q] == want[k] && cur[q] != want[q]) j = q;
                if (j < 0) continue;
                Cell a = dets.get(j).cell, b = dets.get(k).cell;
                segs.add(new int[]{(int) Math.round(a.cx), (int) Math.round(a.cy), (int) Math.round(b.cx), (int) Math.round(b.cy)});
                involved.add(a);
                involved.add(b);
                used.add(k);
                used.add(j);
                MItem t = cur[k]; cur[k] = cur[j]; cur[j] = t;
            }
            if (segs.isEmpty()) {
                if (++failRounds >= 3) { bot.autoStop("не удаётся упорядочить поле (не на месте: " + bad + ")"); break; }
                bot.sleepChecked(600);
                continue;
            }
            int[][] before = new int[involved.size()][];
            for (int i = 0; i < before.length; i++) before[i] = cellSig(f, involved.get(i));
            say("🧹 Меняю местами: " + segs.size() + " · не на месте: " + bad + " · всего: " + moves + bot.stopSummary(), true);
            sendDrags(segs.toArray(new int[0][]));
            moves += segs.size();
            bot.stats.swaps += segs.size();
            waitSteady(involved, before);
            bot.sleep(Math.max(0, rtDelay));
        }
    }
}
