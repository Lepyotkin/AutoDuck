package ru.duckauto.core;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;

import ru.duckauto.core.Types.Item;
import ru.duckauto.core.Types.Size;
import ru.duckauto.core.Types.Zone;

/** Чтение экрана игры: состояние утки, цена, предел цены, число кликов. Порт analyze/getState из скрипта. */
public final class Reader {
    /** Что видно на экране. */
    public static final class State {
        public boolean popup, busy, sale, breed, locked, feed, xl;
        public String win;          // id окна награды или null
        public String busyText;     // какая надпись сочтена признаком «занята» (для журнала)
        public Double price;        // цена кормления или null
        public Integer level;
        public String rarity;

        public boolean known() {
            return win != null || popup || locked || sale || breed || busy || level != null;
        }
        /** Всё, что нужно для решения, уже известно. */
        public boolean complete() {
            return win != null || popup || locked || sale || breed || busy || (level != null && rarity != null);
        }
    }

    private final Device dev;
    private final Cfg cfg;
    /** Окна, которые не удалось закрыть: до конца запуска их больше не трогаем. */
    public final java.util.Set<String> ignoredWin = java.util.Collections.synchronizedSet(new java.util.HashSet<String>());

    public int lastScanMs, lastScans;

    private String busyRaw;
    private java.util.regex.Pattern busyRe = Patterns.BUSY;

    /** Признак «утка занята»: из настройки busyWords; если она пуста или это не выражение — прежнее значение. */
    private java.util.regex.Pattern busyPattern() {
        String w = cfg.s("busyWords");
        if (w == null) w = "";
        if (!w.equals(busyRaw)) {
            busyRaw = w;
            busyRe = Patterns.BUSY;
            if (w.trim().length() > 0) {
                try { busyRe = java.util.regex.Pattern.compile(w.trim().toUpperCase(Locale.ROOT)); } catch (RuntimeException e) { /* остаётся прежнее */ }
            } else busyRe = null;   // пусто — «занята» не определяем вообще
        }
        return busyRe;
    }

    public Reader(Device dev, Cfg cfg) {
        this.dev = dev;
        this.cfg = cfg;
    }

    // ---------- сканирование ----------
    private Zone readZonePx() {
        Zone z = cfg.zone("readZone");
        if (z == null || z.x2 - z.x1 < 0.05 || z.y2 - z.y1 < 0.05) return null;
        Size s = dev.size();
        return new Zone(z.x1 * s.w, z.y1 * s.h, z.x2 * s.w, z.y2 * s.h);
    }

    /** Карточка утки и окна — в зоне чтения (если задана). */
    public List<Item> items() {
        return dev.scan(Patterns.KW_ALL, Patterns.MAX_TXT, readZonePx(), cfg.b("readGameOnly"));
    }

    /** Только окна и «готова к разведению» — для наблюдения во время кликов. */
    public List<Item> watchItems() {
        return dev.scan(Patterns.KW_WATCH, Patterns.MAX_TXT, readZonePx(), cfg.b("readGameOnly"));
    }

    public boolean popupVisible() {
        try { return dev.exists(Patterns.KW_POPUP, cfg.b("readGameOnly")); } catch (RuntimeException e) { return false; }
    }

    // ---------- разбор ----------
    private boolean inCenter(Item it) {
        Size s = dev.size();
        return it.cx > s.w * 0.12 && it.cx < s.w * 0.88 && it.cy > 0 && it.cy < s.h;
    }

    public static State empty() { return new State(); }

    /** Цена из «ЖМИ И КОРМИ dmd corn 90» → 90. Понимает «1 200», «1,200», «1.2K», «1.5M». */
    public static Double parsePrice(String t) {
        Matcher m = Patterns.PRICE.matcher(t);
        if (!m.find()) return null;
        String num = m.group(1).replaceAll("[\\s ]", "").replaceAll("[.,]+$", "");
        double mult = 1;
        String suf = m.group(2);
        if (suf != null) mult = suf.matches("[KkКк]") ? 1e3 : 1e6;
        if (num.matches(".*[.,]\\d{3}$") && suf == null) num = num.replaceAll("[.,]", "");
        else num = num.replace(',', '.');
        try { return Double.parseDouble(num) * mult; } catch (NumberFormatException e) { return null; }
    }

    /** Накапливает в s всё, что нашлось среди надписей. */
    public State analyze(List<Item> items, State s) {
        if (s == null) s = empty();
        for (Item it : items) {
            String T = it.t.toUpperCase(Locale.ROOT);
            if (Patterns.POPUP.matcher(T).find()) s.popup = true;
            // Окна наград — где угодно на экране
            if (s.win == null && cfg.b("winClose")) {
                for (Patterns.Win w : Patterns.WINS) {
                    if (!ignoredWin.contains(w.id) && w.re.matcher(T).find()) { s.win = w.id; break; }
                }
            }
            if (!inCenter(it)) continue;   // соседние карточки по краям не считаем
            if (Patterns.LOCKED.matcher(T).find()) s.locked = true;
            java.util.regex.Pattern bz = busyPattern();
            if (bz != null && bz.matcher(T).find()) {
                s.busy = true;
                if (s.busyText == null) s.busyText = it.t.length() > 60 ? it.t.substring(0, 60) : it.t;
            }
            if (Patterns.SALE.matcher(T).find()) s.sale = true;
            if (Patterns.BREED.matcher(T).find()) s.breed = true;
            if (Patterns.FEED.matcher(T).find()) s.feed = true;
            if (s.price == null && Patterns.CORN.matcher(T).find()) s.price = parsePrice(T);
            Matcher m = Patterns.LEVEL.matcher(T);
            if (m.find() && s.level == null) { s.level = Integer.valueOf(m.group(1)); s.xl = m.group(2) != null; }
            m = Patterns.RARITY.matcher(T);
            if (s.rarity == null && m.find()) s.rarity = m.group(1);
        }
        return s;
    }

    // ---------- правила ----------
    /** Предельная цена кормления для уровня и редкости утки; 0 — не проверять. */
    public double priceLimit(State s) {
        double v = cfg.tableValue("maxPrice", s.rarity, s.level, 0);
        return v > 0 ? v : 0;
    }

    /** Цена нужна только обычной утке с настроенным пределом. */
    public boolean priceReady(State s) {
        if (!cfg.b("priceCheck") || s.price != null) return true;
        if (s.win != null || s.popup || s.locked || s.sale || s.breed || s.busy) return true;
        return priceLimit(s) <= 0;
    }

    public int clicksFor(State s) {
        double n = cfg.tableValue("clicks", s.rarity, s.level, 0);
        if (s.xl) n = Math.round(n * cfg.d("xlMul"));
        return (int) Math.max(0, Math.round(n));
    }

    public String describe(State s) {
        if (s.win != null) return "окно «" + Patterns.win(s.win).name + "»";
        if (s.popup) return "окно «Duck ready»";
        if (s.locked) return "заблокированная ячейка";
        if (s.sale) return "на продаже";
        if (s.breed) return "готова к разведению";
        String d = (s.rarity == null ? "?" : s.rarity) + " LVL " + (s.level == null ? "?" : String.valueOf(s.level)) + (s.xl ? " XL" : "");
        return s.busy ? d + ", занята" + (s.busyText != null ? " по надписи «" + s.busyText + "»" : "") : d;
    }

    // ---------- получение состояния ----------
    /**
     * Частые быстрые поиски (каждые ~100 мс); результаты НАКАПЛИВАЮТСЯ: тикающий таймер заставляет WebView
     * перестраивать дерево, и отдельный поиск может вернуть его частично (LVL есть, редкости нет — и наоборот).
     * Прекращается, когда есть уровень и редкость (и цена, если она нужна), либо по истечении scanTimeout.
     */
    public State getState(Bot bot) {
        long t0 = dev.now();
        State s = empty();
        lastScans = 0;
        while (bot.isRunning()) {
            analyze(items(), s);
            lastScans++;
            if (s.complete() && (priceReady(s) || dev.now() - t0 >= cfg.i("priceWait"))) break;
            long left = cfg.i("scanTimeout") - (dev.now() - t0);
            if (left <= 0) break;   // время вышло — утка считается нераспознанной
            dev.sleep(Math.min(100, left));
        }
        lastScanMs = (int) (dev.now() - t0);
        return s;
    }
}
