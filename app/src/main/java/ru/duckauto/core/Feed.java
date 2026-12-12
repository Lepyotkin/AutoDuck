package ru.duckauto.core;

import java.util.List;
import java.util.Random;

import ru.duckauto.core.Types.Item;
import ru.duckauto.core.Types.Pt;
import ru.duckauto.core.Types.Size;
import ru.duckauto.core.Types.Stopped;
import ru.duckauto.core.Types.Zone;

/** Кормление: разбор утки, клики, проверка цены, окна наград, свайпы. Порт feedBody и соседних функций скрипта. */
public final class Feed {
    /** Итог прохода. ok=false — нужна помощь человека. */
    public static final class End {
        public final boolean ok;
        public final String text;
        End(boolean ok, String text) { this.ok = ok; this.text = text; }
    }

    static final int MAX_STROKES = 10;
    /** Область карточки утки для отпечатка (доли экрана). Нижняя граница выше таймера «СБРОС ЧЕРЕЗ …». */
    static final double CARD_X1 = 0.25, CARD_X2 = 0.75, CARD_Y1 = 0.29, CARD_Y2 = 0.57;
    /** Нажатие на кнопку интерфейса (в отличие от быстрых кликов по утке) — чуть дольше, чтобы его точно приняли. */
    static final int BUTTON_PRESS_MS = 50;

    private final Bot bot;
    private final Device dev;
    private final Cfg cfg;
    private final Reader reader;
    private final Random rnd;

    private volatile End feedEnd;
    private boolean gesturesOk = true;
    /** Отпечаток карточки, которую только что покинули свайпом, и признак «только что листали». */
    private int[] leftPrint;
    private boolean justSwiped;
    int lastSwipeMs;
    double lastCardDiff;

    Feed(Bot bot) {
        this.bot = bot;
        this.dev = bot.dev;
        this.cfg = bot.cfg;
        this.reader = bot.reader;
        this.rnd = bot.rng;
    }

    void reset() {
        feedEnd = null;
        gesturesOk = true;
        leftPrint = null;
        justSwiped = false;
        lastSwipeMs = 0;
        lastCardDiff = 0;
    }

    // ---------- вспомогательное ----------
    private int rnd(double a, double b) { return (int) Math.floor(a + rnd.nextDouble() * (b - a)); }

    private int gapMs() {
        int j = cfg.i("jitter");
        return cfg.i("pause") + (j > 0 ? rnd(0, j + 1) : 0);
    }

    private int[] randPoint(Size s, Zone z, int[] pr) {
        for (int t = 0; t < 20; t++) {
            int x = rnd(z.x1 * s.w, z.x2 * s.w), y = rnd(z.y1 * s.h, z.y2 * s.h);
            boolean hit = pr != null && x >= pr[0] - 10 && x <= pr[0] + pr[2] + 10 && y >= pr[1] - 10 && y <= pr[1] + pr[3] + 10;
            if (!hit) return new int[]{x, y};
        }
        return null;   // зона целиком под панелью — пропускаем клик
    }

    private void click(double x, double y) { dev.tap((int) Math.round(x), (int) Math.round(y), BUTTON_PRESS_MS); }

    private Zone clickZone() {
        Zone z = cfg.zone("zone");
        return z != null ? z : new Zone(0.30, 0.34, 0.70, 0.55);
    }

    private Pt popupClosePt() {
        Pt p = cfg.pt("popupClose");
        return p != null ? p : new Pt(0.923, 0.19);
    }

    /** Серия нажатий: пачкой — одним жестом (система получает один запрос вместо десяти). */
    private void sendTaps(int[][] pts) {
        int dur = Math.max(1, cfg.i("pressMs"));
        if (pts.length > 1 && gesturesOk) {
            boolean ok = false;
            try {
                ok = dev.tapBatch(pts, dur, gapMs());
            } catch (Stopped e) {
                throw e;
            } catch (RuntimeException e) {
                dev.log("gestures", "пакетные клики: " + e);
            }
            if (ok) {
                int c = 0;
                for (int[] p : pts) if (p != null) c++;
                bot.stats.clicks += c;
                bot.sleep(gapMs());
                return;
            }
            gesturesOk = false;
            dev.log("gestures", "пакетные клики не работают, перехожу на одиночные");
        }
        for (int[] p : pts) {
            if (p != null) { dev.tap(p[0], p[1], dur); bot.stats.clicks++; }
            bot.sleep(gapMs());
        }
    }

    // ---------- клики по утке ----------
    static final String R_WINDOW = "window", R_BREED = "breed", R_DONE = "done", R_STOP = "stop", R_PRICE = "price";

    /** Проверка окон и «готова к разведению» во время кликов. null — всё спокойно. */
    private String watchOnce() {
        Reader.State st = reader.analyze(reader.watchItems(), null);
        if (cfg.b("popupWatch") && (st.popup || st.win != null)) return R_WINDOW;
        if (cfg.b("breedWatch") && st.breed) return R_BREED;
        return null;
    }

    /**
     * Нажимает n раз. Итог: "window" — появилось окно («Duck ready» или награда), "breed" — утка стала
     * «готова к разведению», "done" — все клики сделаны, "stop" — остановлено.
     * Окна и статус проверяются в отдельном потоке, поэтому клики не прерываются на проверки.
     */
    String tapDuck(int n, String label) {
        Size s = dev.size();
        Zone z = clickZone();
        int[] pr = dev.panelRect();
        final boolean watching = (cfg.b("popupWatch") || cfg.b("breedWatch")) && n > 1;
        final String[] stop = {null};
        final boolean[] done = {false};
        Thread watcher = null;
        long lastWatch = dev.now();
        if (watching && !bot.inlineWatch) {
            watcher = new Thread(new Runnable() {
                @Override public void run() {
                    try {
                        while (!done[0] && stop[0] == null) {
                            dev.sleep(250);
                            if (done[0]) break;
                            String r = watchOnce();
                            if (r != null) stop[0] = r;
                        }
                    } catch (RuntimeException e) { /* поток наблюдения не должен ничего ломать */ }
                }
            }, "duckauto-watch");
            watcher.setDaemon(true);
            watcher.start();
        }
        try {
            int i = 0, shown = 0, per = Math.max(1, Math.min(cfg.i("batch"), MAX_STROKES));
            while (i < n) {
                if (!bot.isRunning()) return R_STOP;
                if (bot.isPaused()) { if (!bot.waitIfPaused()) return R_STOP; pr = dev.panelRect(); }
                if (stop[0] != null) return stop[0];
                int k = Math.min(gesturesOk ? per : 1, n - i);
                int[][] pts = new int[k][];
                for (int j = 0; j < k; j++) pts[j] = randPoint(s, z, pr);
                sendTaps(pts);
                i += k;
                if (watching && bot.inlineWatch && dev.now() - lastWatch >= 250) {
                    lastWatch = dev.now();
                    String r = watchOnce();
                    if (r != null) stop[0] = r;
                }
                if (i - shown >= 10 || i == n) { shown = i; bot.say(label + ": " + i + "/" + n); }
            }
            return stop[0] != null ? stop[0] : R_DONE;
        } finally {
            done[0] = true;
            if (watcher != null) watcher.interrupt();
        }
    }

    /**
     * Цена проверяется ОДИН раз — после первых recheckAfter кликов: пауза, повторное чтение цены кормления.
     * Цена равна пределу или выше — дальше не кормим (возвращает "price"), бот листает к следующей утке.
     * Иначе остальные клики делаются подряд, без новых проверок.
     */
    String tapChecked(Reader.State s, int n, String label) {
        double lim = (!s.busy && cfg.b("priceCheck") && cfg.b("recheck")) ? reader.priceLimit(s) : 0;
        int first = Math.max(1, cfg.i("recheckAfter"));
        if (lim <= 0 || n <= first) return tapDuck(n, label);
        String r = tapDuck(first, label + " (" + first + "/" + n + ")");
        if (!R_DONE.equals(r)) return r;
        if (!bot.waitIfPaused()) return R_STOP;
        bot.say(label + ": " + first + "/" + n + " — проверяю цену…");
        bot.sleep(cfg.i("recheckPause"));
        Reader.State s2 = reader.getState(bot);
        if (!bot.isRunning()) return R_STOP;
        if (s2.win != null || s2.popup) return R_WINDOW;
        if (s2.breed) return R_BREED;
        if (s2.price != null) {
            if (s2.price >= lim) {
                bot.say(label + ": цена " + num(s2.price) + " ≥ " + num(lim) + " после " + first + " кормлений — не кормлю, листаю");
                return R_PRICE;
            }
        } else if (cfg.b("priceUnknownSkip")) {
            bot.say(label + ": после " + first + " кормлений цена не прочиталась — не кормлю, листаю");
            return R_PRICE;
        }
        return tapDuck(n - first, label + " (после проверки)");
    }

    static String num(double v) { return Bot.trim(v); }

    // ---------- окна ----------
    boolean popupGone() { return !reader.popupVisible(); }

    /** После нажатия на крестик каждые 100 мс проверяем, закрылось ли окно. */
    boolean closePopup() {
        Size s = dev.size();
        Pt p = popupClosePt();
        for (int k = 0; k < 3 && bot.isRunning(); k++) {
            click(p.x * s.w, p.y * s.h);
            long end = dev.now() + 1200;
            do {
                bot.sleep(100);
                if (popupGone()) return true;
            } while (dev.now() < end && bot.isRunning());
        }
        dev.log("closePopup", "не удалось закрыть окно «Duck ready»");
        return false;
    }

    /** Кнопка «ЗАБРАТЬ»: самая нижняя на экране короткая надпись с этим словом. null — не найдена. */
    Pt findClaimBtn() {
        try {
            Size s = dev.size();
            Pt best = null;
            List<Item> items = dev.scan(Patterns.KW_CLAIM, 30, null, cfg.b("readGameOnly"));
            for (Item it : items) {
                if (it.t.length() > 30 || it.t.toUpperCase(java.util.Locale.ROOT).contains("БАРАБАН")) continue;
                if (it.cy < s.h * 0.4 || it.cy > s.h || it.cx < 0 || it.cx > s.w) continue;
                if (best == null || it.cy > best.y) best = new Pt(it.cx, it.cy);
            }
            return best;
        } catch (Stopped e) {
            throw e;
        } catch (RuntimeException e) {
            return null;
        }
    }

    boolean winShown(String id) {
        Patterns.Win w = Patterns.win(id);
        for (Item it : reader.watchItems()) {
            if (w.re.matcher(it.t.toUpperCase(java.util.Locale.ROOT)).find()) return true;
        }
        return false;
    }

    /**
     * Закрывает окно награды: «ЗАБРАТЬ» (по надписи, а если не вышло — по запасным координатам) или крестик.
     * До 4 попыток; если окно не закрылось — больше его не трогаем до следующего запуска.
     */
    boolean closeWin(String id) {
        Patterns.Win w = Patterns.win(id);
        Size s = dev.size();
        bot.stats.wins++;
        for (int k = 0; k < 4 && bot.isRunning(); k++) {
            Pt pt = null;
            String how = "";
            if ("claim".equals(w.act)) {
                if (k % 2 == 0) { pt = findClaimBtn(); how = "по надписи"; }
                if (pt == null) { pt = new Pt(w.fx * s.w, w.fy * s.h); how = "по координатам"; }
            } else {
                Pt p = popupClosePt();
                pt = new Pt(p.x * s.w, p.y * s.h);
                how = "крестик";
            }
            bot.say("Окно «" + w.name + "»: " + ("claim".equals(w.act) ? "забираю" : "закрываю") + " (" + how + ")");
            click(pt.x, pt.y);
            long end = dev.now() + 1200;
            do {
                bot.sleep(100);
                if (!winShown(id)) { bot.sleep(300); return true; }   // 300 мс — пока окно доезжает вниз
            } while (dev.now() < end && bot.isRunning());
        }
        if (bot.isRunning()) {
            reader.ignoredWin.add(id);
            dev.log("closeWin", "не удалось закрыть окно «" + w.name + "» — до конца запуска его не трогаю");
        }
        return false;
    }

    /** Закрывает всё, что перекрывает экран: окна наград и «Duck ready». true — экран свободен. */
    boolean dismissWindows() {
        for (int round = 0; round < 6 && bot.isRunning(); round++) {
            Reader.State st = reader.analyze(reader.watchItems(), null);
            if (st.win != null) { closeWin(st.win); continue; }
            if (st.popup) { bot.stats.popups++; if (!closePopup()) return false; continue; }
            return true;
        }
        return false;
    }

    boolean waitPopup(long ms) {
        long end = dev.now() + ms;
        do {
            if (reader.popupVisible()) return true;
            bot.sleep(80);
        } while (dev.now() < end && bot.isRunning());
        return false;
    }

    // ---------- свайпы ----------
    int[] cardPrint() {
        try {
            return dev.cardPrint(CARD_X1, CARD_Y1, CARD_X2, CARD_Y2);
        } catch (Stopped e) {
            throw e;
        } catch (RuntimeException e) {
            dev.log("cardPrint", String.valueOf(e));
            return null;
        }
    }

    static double printDiff(int[] a, int[] b) {
        double sum = 0;
        for (int i = 0; i < a.length; i++) sum += Math.abs(a[i] - b[i]);
        return sum / a.length;
    }

    /** Зона свайпа (доли экрана): палец идёт вдоль её середины от одного края до другого. */
    Zone swipeZone() {
        Zone z = cfg.zone("swipeZone");
        return z != null ? z : new Zone(0.20, 0.37, 0.80, 0.53);
    }

    /** Режим листания нажатием: tapRight / tapDot, иначе null (свайп). */
    private String tapMode() {
        String m = cfg.s("nextMode");
        return "tapRight".equals(m) || "tapDot".equals(m) ? m : null;
    }

    /** Точка нажатия для режимов «тап справа» и «тап по шарику»; null — не задана. */
    Pt nextTapPt(String mode) { return cfg.pt("tapDot".equals(mode) ? "dotPt" : "tapPt"); }

    /** Один шаг к следующей утке (или назад): свайп по зоне либо нажатие справа / по шарику внизу — как выбрано в настройках. */
    void doSwipe(boolean back) {
        Size s = dev.size();
        String mode = cfg.s("nextMode");
        if (!back && tapMode() != null) {
            Pt p = nextTapPt(mode);
            if (p == null) return;
            dev.tap((int) Math.round(p.x * s.w), (int) Math.round(p.y * s.h), BUTTON_PRESS_MS);
            return;
        }
        Zone z = swipeZone();
        double a = z.x2 * s.w, b = z.x1 * s.w;
        int y = (int) Math.round((z.y1 + z.y2) / 2 * s.h);
        if ("lr".equals(cfg.s("swipeDir")) != back) { double t = a; a = b; b = t; }
        dev.swipe((int) Math.round(a), y, (int) Math.round(b), y, cfg.i("swipeDur"));
    }

    /**
     * Ждём ровно до момента, когда новая карточка встала на место: она отличается от старой и два снимка
     * подряд почти одинаковы. afterSwipe — только предел.
     */
    boolean waitCardChange(int[] before) {
        long t0 = dev.now();
        int[] prev = null;
        boolean changed = false;
        double tol = cfg.d("cardTol");
        if (!bot.sleepChecked(Math.min(cfg.i("settleMin"), cfg.i("afterSwipe")))) return false;
        while (true) {
            int[] cur = cardPrint();
            if (cur == null) return false;   // снимок пропал посреди ожидания — смену утки подтвердить нечем
            lastCardDiff = printDiff(before, cur);
            changed = lastCardDiff > tol;
            // «Встала» = соседние снимки отличаются мало по сравнению со сменой утки (порог относительный:
            // у занятой утки летают сердечки, и абсолютный порог не срабатывал бы никогда)
            if (changed && prev != null && printDiff(prev, cur) <= Math.max(tol / 2, lastCardDiff * 0.25)) return true;
            prev = cur;
            if (dev.now() - t0 >= cfg.i("afterSwipe")) return changed;
            if (!bot.sleepChecked(90)) return false;
        }
    }

    boolean nextDuck() { return nextDuck(false); }

    /**
     * Листает к следующей утке и проверяет, что карточка сменилась. Если не сменилась и после повторов —
     * утки кончились (или свайп не работает): стоп. test — только вернуть результат, бота не останавливать.
     */
    boolean nextDuck(boolean test) {
        long t0 = dev.now();
        String tm = tapMode();
        if (tm != null && nextTapPt(tm) == null) {
            if (!test && bot.isRunning()) finish(false, "не задана точка нажатия для смены утки — укажите её в настройках («Листание») или верните свайп");
            return false;
        }
        int[] before = cardPrint();
        leftPrint = before;
        justSwiped = false;
        if (before == null) {
            // Смену утки подтвердить нечем (нет снимка экрана) — листать вслепую и кормить дальше нельзя: можно накормить ту же утку
            lastSwipeMs = (int) (dev.now() - t0);
            if (!test && bot.isRunning()) finish(false, "не могу проверить, что утка сменилась (нет снимка экрана), — не кормлю вслепую. Включите захват экрана на главном экране приложения");
            return false;
        }
        for (int k = 0; k <= cfg.i("cardRetry"); k++) {
            if (k > 0) bot.say("Карточка не сменилась, свайп ещё раз…");
            doSwipe(false);
            if (waitCardChange(before)) { lastSwipeMs = (int) (dev.now() - t0); justSwiped = true; return true; }
            if (!bot.isRunning()) return false;
        }
        // прежде чем решать «утки кончились» — вдруг свайп съело окно награды, появившееся в этот момент
        if (!test && cfg.b("winClose") && bot.isRunning()) {
            Reader.State w = reader.analyze(reader.watchItems(), null);
            if (w.win != null || w.popup) {
                bot.say("Свайп перекрыт окном — закрываю и листаю ещё раз");
                dismissWindows();
                int[] again = cardPrint();
                if (again != null) before = again;
                doSwipe(false);
                if (waitCardChange(before)) { lastSwipeMs = (int) (dev.now() - t0); justSwiped = true; return true; }
            }
        }
        lastSwipeMs = (int) (dev.now() - t0);
        if (!test && bot.isRunning()) finish(true, "утка не сменилась после свайпа — похоже, утки кончились");
        return false;
    }

    // ---------- проход ----------
    private void finish(boolean ok, String text) {
        if (feedEnd != null) return;
        feedEnd = new End(ok, text);
        if (Bot.FEED.equals(bot.mode())) {
            bot.stop(text);
            bot.buzz(ok ? 400 : 500);
        }
    }

    /** Один проход: смотрит утку, кормит, листает дальше — пока утки не кончатся. */
    End body() {
        int unknownRow = 0, winRow = 0, busyRow = 0;
        feedEnd = null;
        bot.sleep(150);
        int maxDucks = cfg.i("maxDucks");
        for (int i = 1; bot.isRunning() && feedEnd == null && i <= maxDucks; i++) {
            if (!bot.waitIfPaused()) break;
            if (bot.guardCheck(1500)) { i--; continue; }   // игра ушла с экрана — после продолжения смотрим ту же утку
            String why = bot.stopReason();
            if (why != null) { bot.autoStop(why); break; }

            Reader.State s = reader.getState(bot);
            if (!bot.isRunning()) break;
            Bot.Stats st = bot.stats;
            // Окно награды перекрывает утку: забрать/закрыть и посмотреть ту же утку ещё раз
            if (s.win != null) {
                if (++winRow > 8) { finish(false, "окна не закрываются"); break; }
                bot.say("#" + i + ": окно «" + Patterns.win(s.win).name + "» — закрываю");
                closeWin(s.win);
                // Окно выскочило прямо на свайпе и карточка «сменилась» из-за него: если под окном всё та же утка,
                // которую только что кормили, — листаем ещё раз, а не кормим её второй раз
                if (justSwiped && leftPrint != null && bot.isRunning()) {
                    int[] cur = cardPrint();
                    if (cur != null && printDiff(leftPrint, cur) <= cfg.d("cardTol")) {
                        bot.say("Свайп перекрыт окном — листаю ещё раз");
                        nextDuck();
                    }
                }
                i--;   // номер утки не меняется
                continue;
            }
            winRow = 0;
            justSwiped = false;
            st.ducks++;
            st.scanMs += reader.lastScanMs;
            st.swipeMs += lastSwipeMs;
            String tm = cfg.b("showTiming")
                ? " [скан " + reader.lastScanMs + " мс ×" + reader.lastScans + (i > 1 ? ", свайп " + lastSwipeMs + " мс" : "") + "]" : "";

            if (!s.known()) {
                unknownRow++;
                st.skipped++;
                if (cfg.i("unknownStop") > 0 && unknownRow >= cfg.i("unknownStop")) {
                    finish(false, "экран не распознаётся " + unknownRow + " раз подряд");
                    break;
                }
                bot.say("#" + i + ": не распознана — дальше" + tm);
                nextDuck();
                continue;
            }
            unknownRow = 0;

            if (s.popup) { st.popups++; bot.say("#" + i + ": закрываю окно" + tm); closePopup(); nextDuck(); continue; }
            if (s.locked) { finish(true, "дошли до заблокированной ячейки"); break; }
            if (s.sale) { st.sale++; bot.say("#" + i + ": на продаже — пропуск" + tm); nextDuck(); continue; }
            if (s.breed) { st.breed++; bot.say("#" + i + ": готова к разведению — пропуск" + tm); nextDuck(); continue; }

            if (s.busy) {
                // несколько «занятых» уток подряд — подозрительно: показываем, по какой надписи, чтобы её можно было убрать в настройках
                if (++busyRow == 3) {
                    String m = "3 «занятые» утки подряд — сработала надпись «" + s.busyText + "». Если утки не занятые, уберите её: Настройки → Кормление → Надписи «утка занята»";
                    dev.log("feed", m);
                    bot.toast(m);
                }
            } else busyRow = 0;
            int n = s.busy ? cfg.i("busyClicks") : reader.clicksFor(s);
            String label = "#" + i + " " + reader.describe(s);
            // Цена кормления выше предела из калькулятора — утка ещё не готова, не кликаем, листаем дальше
            if (!s.busy && cfg.b("priceCheck")) {
                double lim = reader.priceLimit(s);
                if (lim > 0 && s.price != null && s.price > lim) {
                    st.expensive++;
                    bot.say(label + ": цена " + num(s.price) + " > " + num(lim) + " — пропуск" + tm);
                    nextDuck();
                    continue;
                }
                if (lim > 0 && s.price == null && cfg.b("priceUnknownSkip")) {
                    st.skipped++;
                    bot.say(label + ": цена не прочитана — пропуск" + tm);
                    nextDuck();
                    continue;
                }
            }
            if (n <= 0) { st.skipped++; bot.say(label + " — 0 кликов, пропуск" + tm); nextDuck(); continue; }
            bot.say(label + " → " + n + " кл." + (s.price != null ? ", цена " + num(s.price) : "") + tm);

            // Последняя страховка: перед кормлением убеждаемся, что на экране уже не та утка, которую только что кормили
            if (i > 1 && leftPrint != null) {
                int[] cur = cardPrint();
                if (cur == null) {
                    finish(false, "не могу проверить, что утка сменилась (нет снимка экрана), — не кормлю вслепую");
                    break;
                }
                if (printDiff(leftPrint, cur) <= cfg.d("cardTol")) {
                    bot.say(label + ": карточка не сменилась — не кормлю, листаю ещё раз");
                    nextDuck();
                    continue;
                }
            }
            String r = tapChecked(s, n, label);
            if (R_STOP.equals(r)) break;
            if (R_BREED.equals(r)) {
                // Утка стала «готова к разведению» прямо во время кормления — дальше не кликаем.
                // Окно «Duck ready» может появиться чуть позже — коротко ждём его.
                st.fed++; st.ready++;
                bot.say(label + ": готова к разведению — клики прекращены");
                if (cfg.i("postClickWait") > 0 && waitPopup(cfg.i("postClickWait"))) dismissWindows();
            } else {
                // Окно «Duck ready» появляется у готовой к разведению утки, у занятой его не ждём
                if (R_DONE.equals(r) && !s.busy && cfg.i("postClickWait") > 0 && waitPopup(cfg.i("postClickWait"))) r = R_WINDOW;
                if (R_WINDOW.equals(r)) { dismissWindows(); st.fed++; }
                else if (s.busy) st.busy++;
                else { st.fed++; if (R_PRICE.equals(r)) st.pstop++; }
            }
            if (!bot.isRunning()) break;
            nextDuck();
        }
        if (bot.isRunning() && feedEnd == null) finish(true, "пройден лимит уток (" + maxDucks + ")");
        return feedEnd;
    }
}
