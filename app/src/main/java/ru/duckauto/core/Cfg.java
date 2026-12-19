package ru.duckauto.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import ru.duckauto.core.Types.Pt;
import ru.duckauto.core.Types.Zone;

/**
 * Единый конфиг. Имена ключей те же, что в скрипте Duck Auto для AutoX.js, поэтому настройки
 * из резервной копии скрипта импортируются как есть (importJson берёт только известные ключи).
 */
public final class Cfg {
    public interface Store {
        String load();
        void save(String json);
    }

    /** Редкости в порядке отображения; "?" — редкость не распознана. */
    public static final String[] RARITIES = {"COMMON", "UNCOMMON", "RARE", "EPIC", "LEGENDARY", "MYTHIC", "?"};

    private final Map<String, Object> m = new LinkedHashMap<>();
    private final Store store;

    public Cfg(Store store) {
        this.store = store;
        m.putAll(defaults());
        String raw = null;
        try { raw = store == null ? null : store.load(); } catch (RuntimeException e) { /* пустой конфиг */ }
        if (raw != null && raw.length() > 1) {
            try { merge(Json.parseObject(raw), false); } catch (RuntimeException e) { /* битый файл — остаются значения по умолчанию */ }
        }
        // режим «Кормление + реклама по кругу» убран — в старых настройках он мог остаться выбранным
        Object mode = m.get("mode");
        if (!Bot.FEED.equals(mode) && !Bot.ADS.equals(mode) && !Bot.MERGE.equals(mode) && !Bot.SORT.equals(mode)
            && !Bot.OPEN.equals(mode) && !Bot.TOUR.equals(mode)) m.put("mode", Bot.FEED);
    }

    // ---------- чтение ----------
    public synchronized Object get(String k) { return m.get(k); }
    public synchronized boolean has(String k) { return m.containsKey(k); }

    public synchronized int i(String k) {
        Object v = m.get(k);
        return v instanceof Number ? (int) Math.round(((Number) v).doubleValue()) : 0;
    }
    public synchronized long l(String k) {
        Object v = m.get(k);
        return v instanceof Number ? Math.round(((Number) v).doubleValue()) : 0L;
    }
    public synchronized double d(String k) {
        Object v = m.get(k);
        return v instanceof Number ? ((Number) v).doubleValue() : 0.0;
    }
    public synchronized boolean b(String k) {
        Object v = m.get(k);
        return v instanceof Boolean && (Boolean) v;
    }
    public synchronized String s(String k) {
        Object v = m.get(k);
        return v instanceof String ? (String) v : null;
    }

    /** Точка {x, y} (доли экрана) или null. */
    @SuppressWarnings("unchecked")
    public synchronized Pt pt(String k) {
        Object v = m.get(k);
        if (!(v instanceof Map)) return null;
        Map<String, Object> o = (Map<String, Object>) v;
        if (!(o.get("x") instanceof Number) || !(o.get("y") instanceof Number)) return null;
        return new Pt(((Number) o.get("x")).doubleValue(), ((Number) o.get("y")).doubleValue());
    }

    /** Зона {x1, y1, x2, y2} (доли экрана) или null. */
    @SuppressWarnings("unchecked")
    public synchronized Zone zone(String k) {
        Object v = m.get(k);
        if (!(v instanceof Map)) return null;
        Map<String, Object> o = (Map<String, Object>) v;
        String[] ks = {"x1", "y1", "x2", "y2"};
        double[] a = new double[4];
        for (int i = 0; i < 4; i++) {
            if (!(o.get(ks[i]) instanceof Number)) return null;
            a[i] = ((Number) o.get(ks[i])).doubleValue();
        }
        if (a[2] - a[0] <= 0 || a[3] - a[1] <= 0) return null;
        return new Zone(a[0], a[1], a[2], a[3]);
    }

    /** Список строк (например, путь нажатий) — не используется в этой версии, оставлено для расширений. */
    @SuppressWarnings("unchecked")
    public synchronized List<Object> list(String k) {
        Object v = m.get(k);
        return v instanceof List ? new ArrayList<Object>((List<Object>) v) : new ArrayList<Object>();
    }

    // ---------- таблицы «редкость → уровень → число» (клики, предельные цены) ----------
    /**
     * Значение таблицы для редкости и уровня. Порядок как в скрипте: строка редкости (или "?"),
     * в ней — уровень, иначе "default", иначе fallback.
     */
    @SuppressWarnings("unchecked")
    public synchronized double tableValue(String table, String rarity, Integer level, double fallback) {
        Object t = m.get(table);
        if (!(t instanceof Map)) return fallback;
        Map<String, Object> rows = (Map<String, Object>) t;
        Object row = rows.get(rarity == null ? "?" : rarity);
        if (!(row instanceof Map)) row = rows.get("?");
        if (!(row instanceof Map)) return fallback;
        Map<String, Object> r = (Map<String, Object>) row;
        Object v = level == null ? null : r.get(String.valueOf(level));
        if (!(v instanceof Number)) v = r.get("default");
        return v instanceof Number ? ((Number) v).doubleValue() : fallback;
    }

    /** Ключи строки таблицы в порядке: уровни по возрастанию, затем "default". */
    @SuppressWarnings("unchecked")
    public synchronized List<String> tableLevels(String table, String rarity) {
        List<String> out = new ArrayList<>();
        Object t = m.get(table);
        if (!(t instanceof Map)) return out;
        Object row = ((Map<String, Object>) t).get(rarity);
        if (!(row instanceof Map)) return out;
        List<Integer> nums = new ArrayList<>();
        for (String k : ((Map<String, Object>) row).keySet()) {
            try { nums.add(Integer.valueOf(k)); } catch (NumberFormatException e) { /* "default" */ }
        }
        java.util.Collections.sort(nums);
        for (Integer n : nums) out.add(String.valueOf(n));
        out.add("default");
        return out;
    }

    @SuppressWarnings("unchecked")
    public synchronized void setTable(String table, String rarity, String levelKey, double v) {
        Object t = m.get(table);
        if (!(t instanceof Map)) { t = new LinkedHashMap<String, Object>(); m.put(table, t); }
        Map<String, Object> rows = (Map<String, Object>) t;
        Object row = rows.get(rarity);
        if (!(row instanceof Map)) { row = new LinkedHashMap<String, Object>(); rows.put(rarity, row); }
        ((Map<String, Object>) row).put(levelKey, Double.valueOf(v));
        save();
    }

    @SuppressWarnings("unchecked")
    public synchronized void removeTableLevel(String table, String rarity, String levelKey) {
        Object t = m.get(table);
        if (!(t instanceof Map)) return;
        Object row = ((Map<String, Object>) t).get(rarity);
        if (row instanceof Map && !"default".equals(levelKey)) ((Map<String, Object>) row).remove(levelKey);
        save();
    }

    // ---------- запись ----------
    public synchronized void set(String k, Object v) {
        m.put(k, v);
        save();
    }

    public synchronized void setPt(String k, double x, double y) {
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("x", Double.valueOf(round3(x)));
        o.put("y", Double.valueOf(round3(y)));
        set(k, o);
    }

    public synchronized void setZone(String k, double x1, double y1, double x2, double y2) {
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("x1", Double.valueOf(round3(Math.min(x1, x2))));
        o.put("y1", Double.valueOf(round3(Math.min(y1, y2))));
        o.put("x2", Double.valueOf(round3(Math.max(x1, x2))));
        o.put("y2", Double.valueOf(round3(Math.max(y1, y2))));
        set(k, o);
    }

    private static double round3(double v) { return Math.round(v * 1000.0) / 1000.0; }

    public synchronized void add(String k, double delta) { set(k, Double.valueOf(d(k) + delta)); }

    public synchronized void save() {
        if (store == null) return;
        try { store.save(Json.stringify(m)); } catch (RuntimeException e) { /* не критично */ }
    }

    /** Вернуть значения по умолчанию для перечисленных ключей. */
    public synchronized void reset(String... keys) {
        Map<String, Object> d = defaults();
        for (String k : keys) if (d.containsKey(k)) m.put(k, d.get(k));
        save();
    }

    public synchronized void resetAllSettings() {
        Map<String, Object> keep = new LinkedHashMap<>();
        for (String k : new String[]{"gamePkg", "gameName", "totalClicks", "totalAds", "onboarded"}) keep.put(k, m.get(k));
        m.clear();
        m.putAll(defaults());
        m.putAll(keep);
        save();
    }

    // ---------- импорт / экспорт ----------
    public synchronized String exportJson() { return Json.pretty(m); }

    /**
     * Импорт настроек: принимает конфиг этого приложения, а также резервную копию скрипта
     * (объект с полем "cfg"). Берутся только известные ключи подходящего типа.
     * @return сколько ключей применено
     */
    @SuppressWarnings("unchecked")
    public synchronized int importJson(String json) { return importJson(json, false); }

    /**
     * keepPersonal — не трогать выбранную игру, счётчики и накопленные предметы/категории мерджа
     * (нужно для загрузки эталонных настроек поверх рабочих).
     */
    @SuppressWarnings("unchecked")
    public synchronized int importJson(String json, boolean keepPersonal) {
        Map<String, Object> src = Json.parseObject(json);
        if (src.get("cfg") instanceof Map) src = (Map<String, Object>) src.get("cfg");
        if (keepPersonal) {
            src = new LinkedHashMap<>(src);
            for (String k : new String[]{"gamePkg", "gameName", "totalClicks", "totalAds", "onboarded", "mItems", "mCats"}) src.remove(k);
        }
        int n = merge(src, true);
        save();
        return n;
    }

    private int merge(Map<String, Object> src, boolean strict) {
        Map<String, Object> def = defaults();
        int n = 0;
        // старый переключатель «проверять окна» слит с интервалом: выключено = интервал 0
        if (Boolean.FALSE.equals(src.get("mWinCheck"))) {
            src = new LinkedHashMap<>(src);
            src.put("mWinEvery", Double.valueOf(0));
        }
        // старые настройки: высота свайпа одним числом → зона свайпа той же высоты
        if (src.get("swipeY") instanceof Number && !(src.get("swipeZone") instanceof Map)) {
            double y = ((Number) src.get("swipeY")).doubleValue();
            if (y > 0.05 && y < 0.95) {
                Map<String, Object> z = new LinkedHashMap<>();
                z.put("x1", 0.20); z.put("x2", 0.80);
                z.put("y1", Double.valueOf(Math.max(0, Math.round((y - 0.08) * 1000) / 1000.0)));
                z.put("y2", Double.valueOf(Math.min(1, Math.round((y + 0.08) * 1000) / 1000.0)));
                m.put("swipeZone", z);
                n++;
            }
        }
        for (Map.Entry<String, Object> e : src.entrySet()) {
            Object dv = def.get(e.getKey());
            if (!def.containsKey(e.getKey())) continue;
            Object v = e.getValue();
            if (!compatible(dv, v)) continue;
            if (dv instanceof Map && v instanceof Map && isTable(e.getKey())) {
                m.put(e.getKey(), v);
            } else m.put(e.getKey(), v);
            n++;
        }
        return n;
    }

    private static boolean isTable(String k) { return "clicks".equals(k) || "maxPrice".equals(k); }

    /** Подходит ли значение по типу к значению по умолчанию (null по умолчанию — подходит всё). */
    private static boolean compatible(Object def, Object v) {
        if (def == null) return v == null || v instanceof Map || v instanceof String || v instanceof Number || v instanceof Boolean;
        if (v == null) return false;
        if (def instanceof Number) return v instanceof Number;
        if (def instanceof Boolean) return v instanceof Boolean;
        if (def instanceof String) return v instanceof String;
        if (def instanceof Map) return v instanceof Map;
        if (def instanceof List) return v instanceof List;
        return false;
    }

    // ---------- значения по умолчанию ----------
    private static Map<String, Object> row(Object... kv) {
        Map<String, Object> r = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) r.put((String) kv[i], Double.valueOf(((Number) kv[i + 1]).doubleValue()));
        return r;
    }

    private static Map<String, Object> pt(double x, double y) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("x", Double.valueOf(x));
        r.put("y", Double.valueOf(y));
        return r;
    }

    public static Map<String, Object> defaults() {
        Map<String, Object> d = new LinkedHashMap<>();
        // ----- общие -----
        d.put("mode", "feed");            // режим по умолчанию: feed | ads | merge | sort
        d.put("panelX", -1.0); d.put("panelY", -1.0);
        d.put("panelArrow", false);       // панель свёрнута в стрелку у края
        d.put("panelSide", "l");          // у какого края стрелка: l | r
        d.put("panelAlways", false);      // панель видна не только в игре
        d.put("panelScale", 1.0);
        d.put("panelName", true);         // кнопка «снять и назвать автоматически» на панели мерджа
        d.put("panelSnap", true);         // кнопка 📷 «Снять поле» на панели в режиме мерджа
        d.put("panelAlpha", 1.0);
        d.put("vibrate", true);           // вибрация при остановке и автопаузе
        d.put("winClose", true);          // закрывать окна наград
        d.put("gamePkg", null);           // игра, с которой работаем
        d.put("gameName", null);
        d.put("askApp", true);
        d.put("guard", false);            // пауза, если игра не на переднем плане
        d.put("guardResume", true);       // сама продолжать, когда игра вернулась
        d.put("recover", true);           // восстановление после сбоев, пауза при блокировке экрана
        d.put("stopMinutes", 0.0);        // стоп через M минут (0 — выкл.)
        d.put("totalClicks", 0.0);
        d.put("totalAds", 0.0);
        d.put("onboarded", false);
        // ----- чтение текста -----
        d.put("readFront", true);         // читать только видимые на экране надписи (без скрытых за окнами)
        d.put("readZone", null);          // доли экрана {x1,y1,x2,y2}; null — весь экран
        d.put("readGameOnly", true);      // искать надписи только в окне игры
        // ----- реклама -----
        d.put("adsMax", 0.0);             // сколько наград за проход (0 — пока доступны)
        d.put("adsRepeat", 0.0);          // режим «Реклама»: повтор каждые N минут (0 — один раз)
        d.put("adsGap", 600.0);           // пауза после награды, мс
        d.put("adsMaxWait", 60.0);        // сколько секунд ждать «Ищем рекламу…»
        d.put("adsEndWait", 120.0);       // настоящая реклама: сколько секунд ждать её конца (закрывать не нужно)
        d.put("adsCloseReal", false);     // закрывать настоящую рекламу крестиком (обычно не нужно)
        d.put("adsPlayWait", 35.0);       // если закрытие включено: через сколько секунд нажимать крестик
        d.put("adsX", pt(0.91, 0.137));        // запасные координаты крестика рекламы
        d.put("adsCloseAt", pt(0.5, 0.68));    // запасные координаты кнопки «ЗАКРЫТЬ»
        // ----- кормление -----
        Map<String, Object> clicks = new LinkedHashMap<>();
        clicks.put("COMMON", row("1", 100, "2", 200, "3", 150, "4", 134, "5", 125, "default", 125));
        clicks.put("UNCOMMON", row("1", 150, "2", 100, "3", 90, "4", 100, "5", 94, "default", 94));
        clicks.put("RARE", row("1", 100, "2", 100, "3", 86, "4", 89, "5", 91, "default", 91));
        clicks.put("EPIC", row("default", 100));
        clicks.put("LEGENDARY", row("default", 100));
        clicks.put("MYTHIC", row("default", 100));
        clicks.put("?", row("default", 0));
        d.put("clicks", clicks);
        Map<String, Object> price = new LinkedHashMap<>();
        price.put("COMMON", row("1", 10, "2", 200, "3", 240, "4", 220, "5", 210, "default", 0));
        price.put("UNCOMMON", row("1", 300, "2", 100, "3", 105, "4", 200, "5", 240, "default", 0));
        price.put("RARE", row("1", 150, "2", 200, "3", 180, "4", 300, "5", 525, "default", 0));
        price.put("EPIC", row("default", 0));
        price.put("LEGENDARY", row("default", 0));
        price.put("MYTHIC", row("default", 0));
        price.put("?", row("default", 0));
        d.put("maxPrice", price);
        d.put("priceCheck", true);        // проверять цену кормления перед кликами
        d.put("priceWait", 500.0);        // сколько ждать цену после распознавания уровня, мс
        d.put("priceUnknownSkip", false); // цена не прочиталась: false — кормить, true — пропускать утку
        d.put("recheck", true);           // после первых кликов один раз перечитать цену
        d.put("recheckAfter", 5.0);       // после скольких кликов проверить цену
        d.put("recheckPause", 400.0);     // пауза перед повторной проверкой, мс
        d.put("xlMul", 1.0);              // множитель кликов для XL
        d.put("pause", 20.0);             // пауза между кликами, мс
        d.put("pressMs", 1.0);            // длительность одного нажатия, мс
        d.put("jitter", 0.0);             // случайная добавка к паузе 0…N мс
        d.put("cardTol", 12.0);           // насколько карточка должна измениться
        d.put("cardRetry", 1.0);          // сколько раз повторить свайп, если карточка не сменилась
        d.put("busyClicks", 1.0);         // кликов, если утка «занята с другой уткой»
        d.put("popupWatch", true);        // следить за окнами в фоне во время кликов
        d.put("breedWatch", true);        // прекращать клики, если утка стала «готова к разведению»
        d.put("batch", 10.0);             // кликов в одном жесте
        d.put("postClickWait", 250.0);    // сколько ждать окно «Duck ready» после кликов, мс
        d.put("scanTimeout", 1500.0);     // предел времени распознавания утки, мс
        d.put("settleMin", 200.0);        // минимальная пауза после свайпа, мс
        d.put("showTiming", true);        // показывать время распознавания в статусе
        Map<String, Object> zone = new LinkedHashMap<>();
        zone.put("x1", 0.30); zone.put("x2", 0.70); zone.put("y1", 0.34); zone.put("y2", 0.55);
        d.put("zone", zone);              // зона кликов (доли экрана)
        d.put("popupClose", pt(0.923, 0.19));   // крестик окна «Duck ready»
        d.put("swipeDir", "rl");          // rl — палец справа налево, lr — наоборот
        d.put("nextMode", "swipe");       // как листать: swipe — свайп по зоне, tapRight — нажатие справа, tapDot — нажатие по шарику внизу
        Map<String, Object> sz = new LinkedHashMap<>();
        sz.put("x1", 0.20); sz.put("x2", 0.80); sz.put("y1", 0.37); sz.put("y2", 0.53);
        d.put("swipeZone", sz);           // зона свайпа (доли экрана): палец идёт по её середине от края до края
        d.put("tapPt", null);             // нажатие справа (режим tapRight) — задаётся в настройках
        d.put("dotPt", null);             // шарик внизу, следующий за текущим (режим tapDot) — задаётся в настройках
        d.put("swipeDur", 300.0);
        d.put("afterSwipe", 1300.0);      // максимум ожидания после свайпа, мс
        d.put("maxDucks", 100.0);         // защита от бесконечного цикла
        d.put("unknownStop", 3.0);        // стоп, если столько уток подряд не распознано
        d.put("busyWords", "ЗАНЯТА С ДРУГОЙ|НЕ БЕСПОКОИТЬ");   // по каким словам утка считается занятой (регулярное выражение, ВЕРХНИЙ регистр)
        // ----- мердж -----
        d.put("mRegion", null);           // поле мерджа (доли экрана {x1,y1,x2,y2})
        d.put("mRows", 7.0);              // строк в сетке поля
        d.put("mCols", 7.0);              // столбцов
        d.put("mInset", 0.14);            // отступ внутри ячейки при снятии образца (доля размера)
        d.put("mItems", new ArrayList<Object>());   // предметы: {id, name, cat, mode, next, stopAt, sigs[]}
        d.put("mCats", new ArrayList<Object>());    // категории: {id, name, merge}; порядок в списке — приоритет
        d.put("mTol", 16.0);              // допуск распознавания предмета (средняя разница цвета 0…255)
        d.put("mCellTol", 10.0);          // насколько должна измениться ячейка, чтобы считать соединение прошедшим
        d.put("mSettle", 150.0);          // ячейка «успокоилась», если не менялась столько мс
        d.put("mMulti", 4.0);             // сколько соединений делать одним жестом (1…8)
        d.put("mDragMode", "auto");       // способ перетаскивания: auto (сам подбирает) | line (простая линия) | hold (с удержанием)
        d.put("mDragAuto", "");           // что сработало в режиме auto в прошлый раз: line | hold
        d.put("mHold", 150.0);            // удержание пальца на предмете перед переносом (в режимах с удержанием), мс
        d.put("mDrag", 300.0);            // длительность переноса, мс
        d.put("mGap", 100.0);             // пауза между перетаскиваниями в пачке, мс
        d.put("mDelay", 60.0);            // пауза между пачками, мс
        d.put("mWait", 1000.0);           // сколько ждать результата соединения, мс
        d.put("mAdapt", true);            // сама подбирать скорость: быстрее при успехах, медленнее при сбоях
        d.put("mStrategy", "list");       // list — по порядку списка; high — старшие уровни; low — младшие
        d.put("mIdle", 1200.0);           // пауза, если соединять нечего, мс
        d.put("mIdleStop", 0.0);          // остановиться, если соединять нечего столько минут (0 — ждать)
        d.put("mQueueEvery", 100.0);      // сверять посчитанный остаток очереди с экраном: раз в столько соединений
        d.put("mStopQueue", 0.0);         // остановиться, когда в очереди («Следующее яйцо и ещё N») осталось не больше N яиц; 0 — не останавливать
        d.put("mStopMerges", 0.0);        // стоп после N соединений (0 — выкл.)
        d.put("mGuardField", true);       // пауза, если поле перестало распознаваться
        d.put("mBusyPause", 5.0);         // соединения не проходят (игра пишет «завершаем объединения») — пауза столько секунд вместо замедления жестов (0 — замедлять)
        d.put("mWinEvery", 8.0);          // как часто проверять окна наград и закрывать их, секунд (0 — не проверять)
        Map<String, Object> cz = new LinkedHashMap<>();
        cz.put("x1", 0.05); cz.put("x2", 0.95); cz.put("y1", 0.73); cz.put("y2", 0.88);
        d.put("mCardZone", cz);           // где внизу показана карточка выбранного предмета («ЯЙЦО ЛЮБВИ [6]»)
        d.put("mCardIgnore", Merge.CARD_IGNORE);   // надписи, лежащие «под» карточкой и не относящиеся к названию (регулярное выражение)
        d.put("mCardWait", 700.0);        // сколько ждать карточку после нажатия на ячейку, мс
        d.put("mOpenReady", "МОЖНО ОТКРЫТЬ");          // надпись окна готового сундука (регулярное выражение)
        d.put("mOpenBtn", "^ОТКРЫТЬ( СУНДУК| ЯЙЦО)?[!.]?$");   // кнопка этого окна
        d.put("mOpenWait", 15000.0);      // сколько ждать конец анимации открытия, мс
        d.put("mTourBtn", Tour.BTN);      // надпись кнопки сдачи заказа в турнире (регулярное выражение)
        Map<String, Object> tz = new LinkedHashMap<>();
        tz.put("x1", 0.0); tz.put("x2", 1.0); tz.put("y1", 0.10); tz.put("y2", 0.31);
        d.put("mTourZone", tz);           // где над полем полоса заказов: кнопка «СДАТЬ»
        d.put("mTourMerge", false);       // в режиме «Турнир» соединять всё подряд между сдачами (выключено — только подбор недостающих предметов)
        d.put("mTourHunt", true);         // подбирать предметы под заказы: пока заказ ждёт, соединять так, чтобы появились недостающие предметы
        d.put("mTourHuntAfter", 2.5);     // через сколько секунд без кнопки «СДАТЬ» начинать подбор
        d.put("mTourHuntAll", 30.0);      // через сколько секунд без кнопки соединять уже что угодно (0 — только подбор)
        d.put("mTourAlso", false);        // в режиме «Мердж» тоже сдавать заказы турнира
        d.put("mTourMax", 0.0);           // остановиться после стольких сдач (0 — не останавливать)
        d.put("mTourIdle", 0.0);          // остановиться, если заказов нет столько минут (0 — ждать)
        d.put("mTourWait", 2500.0);       // сколько ждать подтверждение сдачи (уход кнопки), мс
        d.put("mTourPoll", 500.0);        // как часто смотреть полосу заказов, мс
        d.put("mTourRetry", 5000.0);      // пауза после двух неудачных нажатий «СДАТЬ», мс
        d.put("mChestTap", true);         // после «ОТКРЫТЬ СУНДУК» нажимать на сундук, пока предметы не упадут в очередь
        d.put("mChestTaps", 3.0);         // сколько раз нажать на сундук в любом случае (дальше — пока поле не вернулось)
        d.put("mChestWait", 1500.0);      // сколько ждать после «ОТКРЫТЬ СУНДУК», пока сундук появится, мс
        d.put("mChestPt", pt(0.5, 0.78)); // где на экране сундук во время открытия
        d.put("mOpenGap", 4000.0);        // пауза перед повторным нажатием по готовому предмету («открывать нажатием»), мс
        d.put("mRewardAuto", true);       // забирать награды и закрывать окна по виду: жёлтая кнопка «Забрать», белый крестик
        return d;
    }
}
