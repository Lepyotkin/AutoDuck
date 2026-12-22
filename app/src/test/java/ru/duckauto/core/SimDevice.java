package ru.duckauto.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.IntToDoubleFunction;
import java.util.regex.Pattern;

import ru.duckauto.core.Types.Item;
import ru.duckauto.core.Types.Size;
import ru.duckauto.core.Types.Stopped;
import ru.duckauto.core.Types.Zone;

/**
 * Имитация игры для проверки ядра на обычной JVM: колода уток с ценами и окнами, вкладка «Задания» с рекламой,
 * виртуальные часы (sleep не ждёт по-настоящему), отпечаток карточки, блокировка экрана, смена приложения.
 * Тексты и координаты — как в настоящей игре (по записи экрана, присланной пользователем).
 */
public class SimDevice implements Device {
    public static class Duck {
        public String rarity = "COMMON";
        public int level = 1;
        public boolean xl;
        public String kind = "normal";          // normal | busy | sale | breed | locked
        public double price0 = 5;
        public IntToDoubleFunction priceFn;     // клики → цена (null — всегда price0)
        public boolean priceHidden;             // цена на карточке не показывается
        public int readyAt = -1;                // на каком клике появится «Duck ready»
        public boolean readyNoPopup;            // готова к разведению, но окна «Duck ready» нет
        public int hideAt = -1;                 // с какого клика цена перестаёт читаться
        public String winOnArrive;              // окно, которое выскакивает при показе утки (один раз)
        public int clicks;

        public Duck(String rarity, int level) { this.rarity = rarity; this.level = level; }
        public Duck kind(String k) { this.kind = k; return this; }
        public Duck price(double p) { this.price0 = p; return this; }
        public Duck price(IntToDoubleFunction f) { this.priceFn = f; return this; }
        public Duck ready(int at) { this.readyAt = at; return this; }
        public Duck win(String id) { this.winOnArrive = id; return this; }
        public Duck xl() { this.xl = true; return this; }
        public Duck hidePriceAt(int c) { this.hideAt = c; return this; }
        public Duck hidden() { this.priceHidden = true; return this; }
        public Duck quietReady(int at) { this.readyAt = at; this.readyNoPopup = true; return this; }
        double priceNow() { return priceFn != null ? priceFn.applyAsDouble(clicks) : price0; }
    }

    public enum Scene { DUCKS, TASKS, SEARCH, NOADS, REAL }

    public final int w = 1080, h = 2400;
    public long t = 1_000_000;
    public final List<Duck> ducks = new ArrayList<>();
    public int cur;
    public Scene scene = Scene.DUCKS;

    // окна поверх утки
    public boolean popup;
    public String win;
    public boolean claimTextHidden;    // кнопка «ЗАБРАТЬ» не видна в дереве — только по координатам
    public boolean stubbornWin;        // окно не закрывается
    public int eatSwipeAt = -1;        // свайп на этой утке съедает окно награды (один раз)
    private boolean eaten;
    public boolean swipeDead;          // свайпы не листают (игра их не принимает)
    public double[] nextTap;           // {x, y} в долях экрана: нажатие здесь листает к следующей утке (тап справа / шарик)
    public int[] lastSwipe;            // {x1, y1, x2, y2} последнего свайпа

    // реклама
    public boolean adsPage;
    public int adsAvail = 3;           // сколько наград ещё доступно
    public boolean adsReady;           // у активной карточки «ЗАБРАТЬ» (иначе «СМОТРЕТЬ»)
    public int adsClaimed, adsWatched;
    public List<String> adModes = new ArrayList<>();   // "noads" | "real" по очереди
    private int adIdx;
    public long searchMs = 3000, realMs = 8000, realMinMs = 6000;
    public boolean realAutoEnd = true;  // настоящая реклама заканчивается сама и награда ждёт в игре
    public int xTaps;                   // сколько раз нажали крестик настоящей рекламы
    private long sceneUntil, realStart;
    public boolean telegramClosed;     // нажали верхнюю левую «Закрыть» Telegram — это ошибка бота

    // телефон
    public boolean captureOk = true, awake = true, rejectBatch;
    public String foreground = "game.pkg";
    public int[] panel;
    public Zone lastZone;
    public int feedClicks, scans, swipes, batches, taps;
    public int realDelayMs;            // для проверки в настоящих потоках: sleep ждёт по-настоящему
    public long firstFeedClickT = -1, firstAdsT = -1;

    public final List<String> statuses = new ArrayList<>(), logs = new ArrayList<>(), events = new ArrayList<>();
    public volatile String lastStatus = "";
    private final List<Object[]> timers = new ArrayList<>();

    // ---------- настройка ----------
    public SimDevice add(Duck d) { ducks.add(d); return this; }

    /** Выполнить через ms виртуального времени (из sleep). */
    public synchronized void at(long ms, Runnable r) { timers.add(new Object[]{Long.valueOf(t + ms), r}); }

    public Duck current() { return cur >= 0 && cur < ducks.size() ? ducks.get(cur) : null; }

    /** Показать первую утку (окна, которые выскакивают при показе). */
    public void start() { arrive(); }

    private void arrive() {
        Duck d = current();
        if (d != null && d.winOnArrive != null) { win = d.winOnArrive; d.winOnArrive = null; events.add("win:" + win); }
    }

    // ---------- Device ----------
    @Override public synchronized long now() { return t; }

    @Override public synchronized void sleep(long ms) {
        if (Thread.interrupted()) throw new Stopped();
        if (realDelayMs > 0) {
            try { Thread.sleep(realDelayMs); } catch (InterruptedException e) { throw new Stopped(); }
        }
        advance(ms);
        if (Thread.currentThread().getName().startsWith("duckauto")) Thread.yield();
    }

    private void advance(long ms) {
        long end = t + Math.max(0, ms);
        while (true) {
            Object[] next = null;
            for (Object[] o : timers) if ((Long) o[0] <= end && (next == null || (Long) o[0] < (Long) next[0])) next = o;
            if (next == null) break;
            timers.remove(next);
            t = Math.max(t, (Long) next[0]);
            ((Runnable) next[1]).run();
        }
        t = end;
        tick();
    }

    private void tick() {
        if (scene == Scene.SEARCH && t >= sceneUntil) {
            String m = adModes.isEmpty() ? "noads" : adModes.get(adIdx++ % adModes.size());
            if (m.equals("real")) { scene = Scene.REAL; realStart = t; events.add("scene:REAL"); }
            else { scene = Scene.NOADS; events.add("scene:NOADS"); }
        }
        if (scene == Scene.REAL && realAutoEnd && t - realStart >= realMs) {
            scene = Scene.TASKS; adsReady = true; events.add("scene:TASKS");
        }
    }

    @Override public Size size() { return new Size(w, h); }

    private void put(List<Item> l, String text, double fx, double fy) { l.add(new Item(text, fx * w, fy * h)); }

    private List<Item> visible() {
        List<Item> l = new ArrayList<>();
        put(l, "Закрыть", 0.10, 0.05);   // кнопка Telegram — нажимать нельзя
        switch (scene) {
            case DUCKS: {
                Duck d = current();
                put(l, "УТКИ", 0.38, 0.95);
                put(l, "ЗАДАНИЯ", 0.62, 0.95);
                // соседние карточки по краям — бот не должен принимать их за текущую утку
                put(l, "LVL 9", 0.04, 0.36);
                put(l, "Epic", 0.04, 0.40);
                if (d != null) {
                    if (d.kind.equals("locked")) put(l, "НОВАЯ УТКА — КУПИ СЛОТ", 0.5, 0.40);
                    else {
                        put(l, "LVL " + d.level + (d.xl ? " XL" : ""), 0.5, 0.36);
                        put(l, d.rarity.charAt(0) + d.rarity.substring(1).toLowerCase(), 0.5, 0.40);   // «Rare», как в игре
                        if (d.kind.equals("sale")) put(l, "НА ПРОДАЖЕ", 0.5, 0.48);
                        if (d.kind.equals("busy")) put(l, "ЗАНЯТА С ДРУГОЙ УТКОЙ", 0.5, 0.48);
                        if (d.kind.equals("breed")) put(l, "ГОТОВА К РАЗВЕДЕНИЮ", 0.5, 0.48);
                        if (d.kind.equals("normal") && !d.priceHidden && !(d.hideAt >= 0 && d.clicks >= d.hideAt))
                            put(l, "ЖМИ И КОРМИ dmd corn " + (long) d.priceNow(), 0.5, 0.62);
                        else if (d.kind.equals("normal")) put(l, "ЖМИ И КОРМИ", 0.5, 0.62);
                    }
                }
                if (popup) { put(l, "DUCK READY", 0.5, 0.30); put(l, "Анонимные связи", 0.5, 0.36); }
                if (win != null) {
                    Patterns.Win W = Patterns.win(win);
                    put(l, W.kw[0].toUpperCase(), 0.5, 0.30);
                    if (W.act.equals("claim") && !claimTextHidden) put(l, "ЗАБРАТЬ", W.fx, W.fy);
                    put(l, "БАРАБАН УДАЧИ", 0.5, 0.80);   // эту надпись «ЗАБРАТЬ» не считает
                }
                break;
            }
            case TASKS: {
                put(l, "Задания", 0.5, 0.10);
                put(l, "УТКИ", 0.38, 0.95);
                put(l, "ЗАДАНИЯ", 0.62, 0.95);
                put(l, "Реклама", 0.30, 0.30);
                if (adsPage) {
                    put(l, "Каждый просмотр рекламы приносит награду", 0.5, 0.22);
                    if (adsAvail > 0) put(l, adsReady ? "ЗАБРАТЬ" : "СМОТРЕТЬ", 0.80, 0.45);
                    else put(l, "СКОРО", 0.80, 0.45);
                    put(l, "СКОРО", 0.80, 0.58);
                }
                break;
            }
            case SEARCH:
                put(l, "Ищем рекламу… " + Math.max(0, (sceneUntil - t) / 1000 + 1), 0.5, 0.5);
                break;
            case NOADS:
                put(l, "Сейчас рекламы нет — награда всё равно засчитана!", 0.5, 0.55);
                put(l, "ЗАКРЫТЬ", 0.5, 0.68);
                break;
            case REAL:
                put(l, "Close", 0.91, 0.137);
                break;
            default:
        }
        return l;
    }

    public boolean buttonsHidden;   // кнопки «Смотреть/Забрать» помечены системой как невидимые (только scanLoose их видит)

    @Override public synchronized List<Item> scanLoose(Pattern re, int maxLen, Zone zone, boolean gameOnly) {
        boolean h = buttonsHidden; buttonsHidden = false;
        try { return scan(re, maxLen, zone, gameOnly); } finally { buttonsHidden = h; }
    }

    @Override public synchronized List<Item> scan(Pattern re, int maxLen, Zone zone, boolean gameOnly) {
        scans++;
        lastZone = zone;
        t += 30;   // чтение дерева стоит времени
        tick();
        List<Item> out = new ArrayList<>();
        for (Item it : visible()) {
            if (it.t.length() > maxLen) continue;
            if (zone != null && !zone.contains(it.cx, it.cy)) continue;
            if (buttonsHidden && (it.t.equals("СМОТРЕТЬ") || it.t.equals("ЗАБРАТЬ"))) continue;
            if (re.matcher(it.t).find()) out.add(it);
        }
        return out;
    }

    @Override public boolean exists(Pattern re, boolean gameOnly) { return !scan(re, 400, null, gameOnly).isEmpty(); }

    private boolean near(int x, int y, double fx, double fy) {
        return Math.abs(x - fx * w) <= 0.07 * w && Math.abs(y - fy * h) <= 0.07 * w;
    }

    @Override public synchronized void tap(int x, int y, int pressMs) {
        taps++;
        t += Math.max(1, pressMs);
        tick();
        if (near(x, y, 0.10, 0.05)) { telegramClosed = true; events.add("TELEGRAM-CLOSE"); return; }
        switch (scene) {
            case DUCKS: tapDucks(x, y); break;
            case TASKS: tapTasks(x, y); break;
            case NOADS:
                if (near(x, y, 0.5, 0.68)) { scene = Scene.TASKS; adsReady = true; events.add("scene:TASKS"); }
                break;
            case REAL:
                if (near(x, y, 0.91, 0.137)) {
                    xTaps++;
                    if (realAutoEnd) { scene = Scene.TASKS; adsReady = false; events.add("ad-aborted"); }   // закрыли раньше конца — награды нет
                    else if (t - realStart >= realMinMs) { scene = Scene.TASKS; adsReady = true; events.add("scene:TASKS"); }
                }
                break;
            default:
        }
    }

    private void tapDucks(int x, int y) {
        if (popup) {
            if (near(x, y, 0.923, 0.19) && !stubbornWin) { popup = false; events.add("popup-closed"); }
            return;
        }
        if (win != null) {
            Patterns.Win W = Patterns.win(win);
            boolean hit = W.act.equals("claim") ? near(x, y, W.fx, W.fy) : near(x, y, 0.923, 0.19);
            if (hit && !stubbornWin) { events.add("win-closed:" + win); win = null; }
            return;
        }
        if (nextTap != null && near(x, y, nextTap[0], nextTap[1])) { step(1); return; }
        if (y > 0.9 * h) {
            if (near(x, y, 0.62, 0.95)) { scene = Scene.TASKS; adsPage = false; events.add("scene:TASKS"); if (firstAdsT < 0) firstAdsT = t; }
            return;
        }
        Duck d = current();
        if (d == null || d.kind.equals("locked") || d.kind.equals("sale")) return;
        if (x >= 0.30 * w - 1 && x <= 0.70 * w + 1 && y >= 0.34 * h - 1 && y <= 0.55 * h + 1) {
            d.clicks++;
            feedClicks++;
            if (firstFeedClickT < 0) firstFeedClickT = t;
            if (d.readyAt > 0 && d.clicks >= d.readyAt && !d.kind.equals("breed")) { d.kind = "breed"; popup = !d.readyNoPopup; events.add("ready@" + d.clicks); }
        }
    }

    private void tapTasks(int x, int y) {
        if (near(x, y, 0.38, 0.95)) { scene = Scene.DUCKS; events.add("scene:DUCKS"); return; }
        if (near(x, y, 0.30, 0.30)) { adsPage = true; return; }
        if (adsPage && near(x, y, 0.80, 0.45) && adsAvail > 0) {
            if (adsReady) { adsReady = false; adsAvail--; adsClaimed++; events.add("claimed:" + adsClaimed); }
            else { adsWatched++; scene = Scene.SEARCH; sceneUntil = t + searchMs; events.add("scene:SEARCH"); }
        }
    }

    @Override public synchronized boolean tapBatch(int[][] pts, int pressMs, int gapMs) {
        batches++;
        if (rejectBatch) return false;
        for (int[] p : pts) {
            if (p != null) tap(p[0], p[1], pressMs);
            t += Math.max(0, gapMs);
        }
        return true;
    }

    @Override public synchronized void swipe(int x1, int y1, int x2, int y2, int durMs) {
        swipes++;
        lastSwipe = new int[]{x1, y1, x2, y2};
        t += durMs;
        tick();
        if (swipeDead) return;
        if (scene != Scene.DUCKS || popup || win != null) return;   // окно перекрывает свайп
        if (Math.abs(x2 - x1) < 0.4 * w) return;
        if (cur == eatSwipeAt && !eaten) { eaten = true; win = "daily"; events.add("swipe-eaten"); return; }
        step(x2 < x1 ? 1 : -1);
    }

    private void step(int dir) {
        int n = cur + dir;
        if (n < 0 || n >= ducks.size()) return;   // край списка
        cur = n;
        arrive();
    }

    @Override public synchronized int[] cardPrint(double x1, double y1, double x2, double y2) {
        if (!captureOk) return null;
        long key = (scene == Scene.DUCKS ? cur : 1000 + scene.ordinal()) + (popup || win != null ? 50000 : 0);
        Random r = new Random(key * 7919L + 13);
        int noise = (int) ((t / 40) % 3) - 1;
        int[] out = new int[300];
        for (int i = 0; i < 300; i++) out[i] = Math.max(0, Math.min(255, r.nextInt(256) + noise));
        t += 15;
        return out;
    }

    @Override public boolean screenAwake() { return awake; }
    @Override public String foregroundPackage() { return foreground; }
    @Override public int[] panelRect() { return panel; }
    @Override public void status(String text) { lastStatus = text; synchronized (statuses) { statuses.add(text); } }
    @Override public void toast(String text) { events.add("toast:" + text); }
    @Override public void vibrate(int ms) { events.add("vibrate"); }
    @Override public void log(String tag, String message) { logs.add(tag + ": " + message); }

    public boolean sawStatus(String part) {
        synchronized (statuses) {
            for (String s : statuses) if (s.contains(part)) return true;
        }
        return false;
    }
}
