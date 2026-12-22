package ru.duckauto.core;

import java.util.Map;

import ru.duckauto.core.SimDevice.Duck;

/**
 * Проверка ядра на имитации игры. Запуск: tests/run.sh (обычные javac и java, без Android и без JUnit).
 * Каждый сценарий — отдельный метод; в конце печатается итог, при провале код выхода 1.
 */
public class CoreTests {
    static int checks, fails;
    static String current = "";

    static void check(boolean ok, String msg) {
        checks++;
        if (!ok) { fails++; System.out.println("  ✗ [" + current + "] " + msg); }
    }

    static void eq(Object exp, Object got, String msg) {
        check(String.valueOf(exp).equals(String.valueOf(got)), msg + ": ожидалось " + exp + ", получено " + got);
    }

    static void between(int lo, int hi, int got, String msg) {
        check(got >= lo && got <= hi, msg + ": ожидалось " + lo + "…" + hi + ", получено " + got);
    }

    interface Test { void run() throws Exception; }

    static String only;   // запуск части проверок: java … CoreTests «часть названия»

    static void run(String name, Test t) {
        if (only != null && !name.contains(only)) return;
        current = name;
        int f0 = fails;
        try { t.run(); }
        catch (Throwable e) { fails++; checks++; System.out.println("  ✗ [" + name + "] исключение: " + e); e.printStackTrace(System.out); }
        System.out.println((fails == f0 ? "✔ " : "✘ ") + name);
    }

    static Bot bot(SimDevice sim, Cfg cfg) {
        Bot b = new Bot(sim, cfg);
        b.inlineWatch = true;
        b.rng.setSeed(12345);
        return b;
    }

    static Cfg cfg() { return new Cfg(null); }

    /** Одна обычная утка RARE LVL3 (предел цены 180, кликов 86) и запуск кормления. Возвращает число кликов по ней. */
    static int oneDuck(Duck d, java.util.function.Consumer<Cfg> tune) {
        SimDevice sim = new SimDevice().add(d);
        Cfg c = cfg();
        if (tune != null) tune.accept(c);
        Bot b = bot(sim, c);
        b.runSync(Bot.FEED);
        check(!b.isRunning(), "бот остановился");
        return d.clicks;
    }

    static Duck rare3() { return new Duck("RARE", 3); }

    // ---------- сценарии ----------
    static void parsePrice() {
        eq(90.0, Reader.parsePrice("ЖМИ И КОРМИ dmd corn 90"), "90");
        eq(1200.0, Reader.parsePrice("dmd corn 1 200"), "1 200");
        eq(1200.0, Reader.parsePrice("dmd corn 1.2K"), "1.2K");
        eq(1500.0, Reader.parsePrice("dmd corn 1,500"), "1,500");
        eq(1500000.0, Reader.parsePrice("CORN 1.5M"), "1.5M");
        eq(null, Reader.parsePrice("жми и корми"), "нет цены");
    }

    static void cfgAndJson() {
        Cfg c = cfg();
        eq(20, c.i("pause"), "pause по умолчанию");
        eq(86, (int) c.tableValue("clicks", "RARE", 3, 0), "клики RARE 3");
        eq(125, (int) c.tableValue("clicks", "COMMON", 9, 0), "клики COMMON, уровня нет → default");
        eq(0, (int) c.tableValue("clicks", null, 2, -1), "редкость неизвестна → строка «?»");
        String backup = "{\"v\":3,\"cfg\":{\"pause\":33,\"unknownKey\":1,\"mode\":5,\"recheckAfter\":7," +
            "\"clicks\":{\"COMMON\":{\"1\":77,\"default\":55}},\"zone\":{\"x1\":0.1,\"y1\":0.2,\"x2\":0.9,\"y2\":0.8}}}";
        int n = c.importJson(backup);
        eq(4, n, "применено ключей (pause, recheckAfter, clicks, zone)");
        eq(33, c.i("pause"), "pause из копии");
        eq(7, c.i("recheckAfter"), "recheckAfter из копии");
        eq("feed", c.s("mode"), "ключ неподходящего типа не принят");
        check(!c.has("unknownKey"), "неизвестный ключ не принят");
        eq(77, (int) c.tableValue("clicks", "COMMON", 1, 0), "таблица кликов из копии");
        eq(0.8, c.zone("zone").y2, "зона из копии");
        Cfg c2 = cfg();
        c2.importJson(c.exportJson());
        eq(33, c2.i("pause"), "экспорт → импорт");
        final String[] saved = {"{\"mode\":\"combo\",\"pause\":44,\"autoRounds\":3}"};
        Cfg old = new Cfg(new Cfg.Store() {
            @Override public String load() { return saved[0]; }
            @Override public void save(String json) { }
        });
        eq("feed", old.s("mode"), "убранный режим «combo» в старых настройках заменён на кормление");
        eq(44, old.i("pause"), "остальные старые настройки сохранились");
        check(!old.has("autoRounds"), "ключи убранного круга не подхватываются");
        Map<String, Object> o = Json.parseObject("{\"a\":[1,2,{\"b\":null}],\"s\":\"x\\u0041\\n\",\"t\":true,\"n\":-1.5e2}");
        eq("xA\n", o.get("s"), "escape в строке");
        eq(-150.0, o.get("n"), "число с экспонентой");
        eq("{\"a\":1}", Json.stringify(Json.parseObject("{ \"a\" : 1 }")), "stringify");
    }

    static void busyWords() {
        int normal = oneDuck(new Duck("COMMON", 2).kind("busy"), null);
        eq(1, normal, "по умолчанию надпись «занята с другой» распознаётся: 1 клик");
        int other = oneDuck(new Duck("COMMON", 2).kind("busy"), c -> c.set("busyWords", "ВЫГУЛ|ОТДЫХ"));
        check(other > 1, "своё слово не совпало — утка не считается занятой: " + other);
        int off = oneDuck(new Duck("COMMON", 2).kind("busy"), c -> c.set("busyWords", ""));
        check(off > 1, "пустая настройка — «занята» не определяется: " + off);
        int bad = oneDuck(new Duck("COMMON", 2).kind("busy"), c -> c.set("busyWords", "(["));
        eq(1, bad, "битое выражение — берётся значение по умолчанию");
        int mine = oneDuck(new Duck("COMMON", 2).kind("busy"), c -> c.set("busyWords", "С ДРУГОЙ УТКОЙ"));
        eq(1, mine, "своё слово, которое подходит");
    }

    static void feedPass() {
        SimDevice sim = new SimDevice()
            .add(new Duck("COMMON", 1).price(5))                              // 0: 100 кликов
            .add(new Duck("RARE", 3).price(100))                              // 1: 86
            .add(new Duck("COMMON", 2).price(250))                            // 2: дорого (предел 200) — пропуск
            .add(new Duck("COMMON", 1).kind("sale"))                          // 3: на продаже
            .add(new Duck("COMMON", 2).kind("busy"))                          // 4: занята — 1 клик
            .add(new Duck("UNCOMMON", 1).price(c -> c >= 5 ? 300 : 100))      // 5: после 5 кликов цена = пределу → стоп
            .add(new Duck("EPIC", 4).price(1).ready(60))                      // 6: окно «Duck ready» на 60-м клике
            .add(new Duck("COMMON", 3).kind("breed"))                         // 7: готова к разведению — пропуск
            .add(new Duck("COMMON", 5).price(50).xl())                        // 8: XL
            .add(new Duck("COMMON", 1).kind("locked"));                       // 9: заблокированная ячейка — конец
        Bot b = bot(sim, cfg());
        b.runSync(Bot.FEED);
        int[] exp = {100, 86, 0, 0, 1, 5, -1, 0, 125, 0};
        for (int i = 0; i < exp.length; i++) if (exp[i] >= 0) eq(exp[i], sim.ducks.get(i).clicks, "кликов по утке #" + i);
        between(60, 99, sim.ducks.get(6).clicks, "клики по утке #6 прерваны окном");
        check(!sim.popup, "окно «Duck ready» закрыто");
        Bot.Stats s = b.stats;
        eq(10, s.ducks, "уток просмотрено");
        eq(5, s.fed, "накормлено");
        eq(1, s.expensive, "дорогих");
        eq(1, s.sale, "на продаже");
        eq(1, s.breed, "готовых к разведению");
        eq(1, s.busy, "занятых");
        eq(1, s.pstop, "остановлено по цене");
        check(b.lastEnd().contains("заблокирован"), "причина остановки: " + b.lastEnd());
        check(Math.abs(s.clicks - sim.feedClicks) <= 20, "счётчик кликов близок к фактическому (разница — клики, пришедшиеся на окно): " + s.clicks + " / " + sim.feedClicks);
        check(!sim.telegramClosed, "верхняя «Закрыть» Telegram не нажата");
    }

    static void recheck() {
        eq(86, oneDuck(rare3().price(c -> c >= 5 ? 170 : 100), null), "цена после 5 кликов ниже предела → кормим до конца");
        eq(5, oneDuck(rare3().price(c -> c >= 5 ? 180 : 100), null), "цена = пределу → стоп после 5");
        eq(5, oneDuck(rare3().price(c -> c >= 5 ? 200 : 100), null), "цена выше предела → стоп после 5");
        eq(0, oneDuck(rare3().price(181), null), "цена выше предела до кликов → пропуск");
        eq(86, oneDuck(rare3().price(c -> c >= 50 ? 400 : 100), null), "проверка ОДНА: после 50 кликов цена не смотрится");
        eq(86, oneDuck(rare3().price(c -> c >= 5 ? 180 : 100), c -> c.set("recheck", false)), "перепроверка выключена");
        eq(10, oneDuck(rare3().price(c -> c >= 10 ? 180 : 100), c -> c.set("recheckAfter", 10.0)), "recheckAfter = 10");
        eq(86, oneDuck(rare3().price(400), c -> c.set("priceCheck", false)), "проверка цены выключена");
        eq(86, oneDuck(rare3().price(100).hidePriceAt(5), null), "цена пропала после 5 кликов: кормим (по умолчанию)");
        eq(5, oneDuck(rare3().price(100).hidePriceAt(5), c -> c.set("priceUnknownSkip", true)), "цена пропала, «пропускать» → стоп");
        eq(86, oneDuck(rare3().hidden(), null), "цены нет с самого начала: кормим");
        eq(0, oneDuck(rare3().hidden(), c -> c.set("priceUnknownSkip", true)), "цены нет, «пропускать» → пропуск");
    }

    /** Окно, которое игра сама открывает, когда утка накормлена: «READY TO #UCK / Комиссия». Это окно, а не карточка «BORN TO #UCK». */
    static void readyToUck() {
        check(Patterns.POPUP.matcher("READY TO #UCK").find(), "READY TO #UCK — окно");
        check(Patterns.KW_POPUP.matcher("Ready to #UCK").find(), "быстрый поиск окна находит его");
        check(Patterns.KW_WATCH.matcher("READY TO #UCK").find(), "наблюдение за окнами во время кликов тоже");
        check(!Patterns.POPUP.matcher("BORN TO #UCK").find(), "BORN TO #UCK — не окно");
        Reader.State st = new Reader(new SimDevice(), cfg()).analyze(
            java.util.Collections.singletonList(new Types.Item("READY TO #UCK", 500, 700)), null);
        check(st.popup, "разбор: popup");
    }

    static void windows() {
        for (int variant = 0; variant < 4; variant++) {
            String wid = variant == 2 ? "stage" : variant == 3 ? "buyer" : "daily";
            SimDevice sim = new SimDevice().add(new Duck("COMMON", 1).price(5).win(wid));
            sim.claimTextHidden = variant == 1;
            sim.start();
            Bot b = bot(sim, cfg());
            b.runSync(Bot.FEED);
            String id = wid;
            check(sim.events.contains("win-closed:" + id), "окно «" + id + "» закрыто (вариант " + variant + ")");
            eq(100, sim.ducks.get(0).clicks, "после окна кормим как обычно (вариант " + variant + ")");
            check(b.stats.wins >= 1, "окно посчитано");
        }
        // окно, которое не закрывается: не зависаем, больше не трогаем
        SimDevice sim = new SimDevice().add(new Duck("COMMON", 1).price(5).win("daily")).add(new Duck("COMMON", 1).price(5));
        sim.stubbornWin = true;
        sim.start();
        Bot b = bot(sim, cfg());
        b.runSync(Bot.FEED);
        check(b.reader.ignoredWin.contains("daily"), "окно, которое не закрылось, запомнено");
        check(!b.isRunning(), "бот не завис");
        check(sim.now() - 1_000_000 < 120_000, "и не тянул время: " + (sim.now() - 1_000_000) + " мс");

        // свайп съеден окном награды
        sim = new SimDevice().add(new Duck("COMMON", 1).price(5)).add(new Duck("COMMON", 1).price(5)).add(new Duck("COMMON", 1).price(5));
        sim.eatSwipeAt = 0;
        b = bot(sim, cfg());
        b.runSync(Bot.FEED);
        check(sim.events.contains("swipe-eaten"), "окно выскочило на свайпе");
        check(sim.events.contains("win-closed:daily"), "окно закрыто");
        for (int i = 0; i < 3; i++) eq(100, sim.ducks.get(i).clicks, "утка #" + i + " накормлена");

        // окно выскочило посреди кликов
        Duck d = new Duck("COMMON", 1).price(5).ready(40);
        oneDuck(d, null);
        between(40, 90, d.clicks, "клики прерваны окном");

        // окно в самом конце кликов (ловится ожиданием после кликов)
        d = new Duck("COMMON", 1).price(5).ready(100);
        sim = new SimDevice().add(d);
        b = bot(sim, cfg());
        b.runSync(Bot.FEED);
        eq(100, d.clicks, "все клики сделаны");
        check(!sim.popup, "окно в конце кликов закрыто");

        // «готова к разведению» без окна — клики прекращаются
        d = new Duck("COMMON", 1).price(5).quietReady(40);
        sim = new SimDevice().add(d);
        b = bot(sim, cfg());
        b.runSync(Bot.FEED);
        between(40, 90, d.clicks, "клики прекращены, когда утка стала «готова к разведению»");
        eq(1, b.stats.ready, "готовых: 1");
    }

    static void swipeEnd() {
        SimDevice sim = new SimDevice();
        for (int i = 0; i < 3; i++) sim.add(new Duck("COMMON", 1).price(5));
        Bot b = bot(sim, cfg());
        b.runSync(Bot.FEED);
        check(b.lastEnd().contains("кончились"), "конец списка по неизменившейся карточке: " + b.lastEnd());
        eq(3, b.stats.ducks, "уток просмотрено");

        // без снимка экрана смену утки не проверить — не кормим вслепую: первая утка накормлена, свайпов нет
        sim = new SimDevice();
        for (int i = 0; i < 3; i++) sim.add(new Duck("COMMON", 1).price(5));
        sim.captureOk = false;
        b = bot(sim, cfg());
        b.runSync(Bot.FEED);
        check(b.lastEnd().contains("вслепую"), "без снимка экрана — остановка: " + b.lastEnd());
        eq(0, sim.swipes, "вслепую не листали");
        eq(100, sim.feedClicks, "накормлена только первая утка");
        eq(0, sim.ducks.get(1).clicks, "вторая не тронута");
    }

    /** Свайп не листает: после него не должно быть ни одного лишнего клика. */
    static void deadSwipe() {
        SimDevice sim = new SimDevice();
        for (int i = 0; i < 4; i++) sim.add(new Duck("COMMON", 1).price(5));
        sim.swipeDead = true;
        Bot b = bot(sim, cfg());
        b.runSync(Bot.FEED);
        eq(100, sim.feedClicks, "кормили одну утку и больше никого");
        eq(1, b.stats.ducks, "просмотрена одна утка");
        check(b.lastEnd().contains("не сменилась") || b.lastEnd().contains("кончились"), "остановка: " + b.lastEnd());
        check(sim.swipes >= 2, "свайп повторён перед остановкой: " + sim.swipes);
    }

    static void nextModes() {
        // нажатие справа листает
        SimDevice sim = new SimDevice();
        for (int i = 0; i < 3; i++) sim.add(new Duck("COMMON", 1).price(5));
        sim.nextTap = new double[]{0.95, 0.45};
        Cfg c = cfg();
        c.set("nextMode", "tapRight");
        c.setPt("tapPt", 0.95, 0.45);
        Bot b = bot(sim, c);
        b.runSync(Bot.FEED);
        for (int i = 0; i < 3; i++) eq(100, sim.ducks.get(i).clicks, "тап справа: утка #" + i);
        eq(0, sim.swipes, "свайпов нет");

        // шарик внизу
        sim = new SimDevice();
        for (int i = 0; i < 3; i++) sim.add(new Duck("COMMON", 1).price(5));
        sim.nextTap = new double[]{0.55, 0.80};
        c = cfg();
        c.set("nextMode", "tapDot");
        c.setPt("dotPt", 0.55, 0.80);
        b = bot(sim, c);
        b.runSync(Bot.FEED);
        for (int i = 0; i < 3; i++) eq(100, sim.ducks.get(i).clicks, "шарик: утка #" + i);

        // нажали мимо — утка не сменилась, не кормим
        sim = new SimDevice();
        for (int i = 0; i < 3; i++) sim.add(new Duck("COMMON", 1).price(5));
        sim.nextTap = new double[]{0.95, 0.45};
        c = cfg();
        c.set("nextMode", "tapRight");
        c.setPt("tapPt", 0.20, 0.20);
        b = bot(sim, c);
        b.runSync(Bot.FEED);
        eq(100, sim.feedClicks, "тап мимо: накормлена только первая");

        // точка не задана — тоже не листаем и не кормим дальше
        sim = new SimDevice();
        for (int i = 0; i < 3; i++) sim.add(new Duck("COMMON", 1).price(5));
        c = cfg();
        c.set("nextMode", "tapDot");
        b = bot(sim, c);
        b.runSync(Bot.FEED);
        check(b.lastEnd().contains("не задана точка"), "точка не задана: " + b.lastEnd());
        eq(100, sim.feedClicks, "накормлена только первая (точка не задана)");
    }

    static void swipeZoneUse() {
        SimDevice sim = new SimDevice();
        for (int i = 0; i < 3; i++) sim.add(new Duck("COMMON", 1).price(5));
        Cfg c = cfg();
        c.setZone("swipeZone", 0.10, 0.60, 0.90, 0.70);
        Bot b = bot(sim, c);
        b.runSync(Bot.FEED);
        for (int i = 0; i < 3; i++) eq(100, sim.ducks.get(i).clicks, "утка #" + i);
        eq((int) Math.round(0.65 * sim.h), sim.lastSwipe[1], "свайп по середине зоны, y");
        eq((int) Math.round(0.90 * sim.w), sim.lastSwipe[0], "начало у правого края зоны");
        eq((int) Math.round(0.10 * sim.w), sim.lastSwipe[2], "конец у левого края зоны");

        // слева направо
        sim = new SimDevice();
        for (int i = 0; i < 3; i++) sim.add(new Duck("COMMON", 1).price(5));
        c = cfg();
        c.set("swipeDir", "lr");
        b = bot(sim, c);
        b.runSync(Bot.FEED);
        check(sim.lastSwipe[0] < sim.lastSwipe[2], "направление lr");

        // старые настройки: swipeY → зона той же высоты
        c = cfg();
        c.importJson("{\"swipeY\":0.7}");
        Types.Zone z = c.zone("swipeZone");
        check(z != null && Math.abs((z.y1 + z.y2) / 2 - 0.7) < 0.01, "swipeY перенесён в зону");
    }

    /** Эталонные настройки (settings/etalon.json) должны загружаться целиком в любой версии: каждый ключ известен и нужного типа. */
    static void etalon() throws Exception {
        String json = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("settings/etalon.json")), "UTF-8");
        Map<String, Object> src = Json.parseObject(json);
        Cfg c = cfg();
        c.set("gamePkg", "my.game");
        c.set("totalClicks", 7.0);
        int n = c.importJson(json, true);
        int personal = 0;
        for (String k : new String[]{"gamePkg", "gameName", "totalClicks", "totalAds", "onboarded", "mItems", "mCats"}) if (src.containsKey(k)) personal++;
        eq(src.size() - personal, n, "все ключи эталона приняты (неизвестные или не того типа: " + (src.size() - personal - n) + ")");
        eq("my.game", c.s("gamePkg"), "игра не затёрта");
        eq(7, c.i("totalClicks"), "счётчик не затёрт");
        eq("tapRight", c.s("nextMode"), "режим листания из эталона");
        eq(7, c.i("mRows"), "сетка 7×7");
        Types.Zone z = c.zone("mRegion");
        check(z != null && Math.abs(z.x1 - 0.072) < 1e-6 && Math.abs(z.y2 - 0.696) < 1e-6, "поле мерджа из эталона");
        eq(125, ((Number) ((Map<?, ?>) ((Map<?, ?>) c.get("clicks")).get("COMMON")).get("default")).intValue(), "таблица кликов из эталона");
        // полный импорт тоже принимает всё
        eq(src.size(), cfg().importJson(json), "полный импорт эталона");
    }

    static void readZone() {
        SimDevice sim = new SimDevice().add(new Duck("COMMON", 1).price(5));
        Cfg c = cfg();
        c.setZone("readZone", 0.2, 0.30, 0.8, 0.65);
        Bot b = bot(sim, c);
        b.runSync(Bot.FEED);
        check(sim.lastZone != null, "зона чтения передана устройству");
        if (sim.lastZone != null) {
            eq(216, (int) Math.round(sim.lastZone.x1), "левая граница, px");
            eq(1560, (int) Math.round(sim.lastZone.y2), "нижняя граница, px");
        }
        eq(100, sim.ducks.get(0).clicks, "в зоне всё распознаётся — кормим");

        sim = new SimDevice();
        for (int i = 0; i < 5; i++) sim.add(new Duck("COMMON", 1).price(5));
        c = cfg();
        c.setZone("readZone", 0.0, 0.70, 1.0, 0.90);   // карточки в зоне нет
        b = bot(sim, c);
        b.runSync(Bot.FEED);
        eq(0, sim.ducks.get(0).clicks, "карточка вне зоны — не распознана, не кормим");
        check(b.lastEnd().contains("не распознаётся"), "остановка: " + b.lastEnd());
    }

    static void batchRejected() {
        SimDevice sim = new SimDevice().add(new Duck("COMMON", 1).price(5));
        sim.rejectBatch = true;
        Bot b = bot(sim, cfg());
        b.runSync(Bot.FEED);
        eq(100, sim.ducks.get(0).clicks, "система отклонила пачки — кликаем по одному");
        check(sim.logs.toString().contains("gestures"), "причина записана в журнал");
    }

    static void ads() {
        // настоящая реклама: бот её не трогает, ждёт конца и забирает награду
        SimDevice sim = new SimDevice();
        sim.adModes.add("noads"); sim.adModes.add("noads"); sim.adModes.add("real");
        Cfg c = cfg();
        Bot b = bot(sim, c);
        b.runSync(Bot.ADS);
        eq(3, sim.adsClaimed, "наград забрано");
        eq(3, b.stats.adsClaimed, "в счётчике");
        eq(2, b.stats.adsNoAds, "«рекламы нет»");
        eq(1, b.stats.adsReal, "настоящая реклама посчитана один раз");
        eq(0, sim.xTaps, "крестик настоящей рекламы не нажимали");
        check(!sim.events.contains("ad-aborted"), "рекламу не обрывали");
        check(b.lastEnd().contains("Скоро"), "причина: " + b.lastEnd());
        check(!sim.telegramClosed, "верхняя «Закрыть» Telegram не нажата");
        eq("TASKS", sim.scene.name(), "остались на вкладке заданий");
        eq(3, (int) c.d("totalAds"), "общий счётчик реклам");
        check(b.stats.adsWatched == 3, "«Смотреть» нажато ровно 3 раза (во время рекламы повторов нет): " + b.stats.adsWatched);

        // длинная реклама дольше ожидания: не закрываем, сообщаем
        sim = new SimDevice();
        sim.adModes.add("real");
        sim.realMs = 60_000;
        c = cfg();
        c.set("adsEndWait", 10.0);
        b = bot(sim, c);
        b.runSync(Bot.ADS);
        eq(0, sim.xTaps, "и тут крестик не нажимали");
        eq(0, sim.adsClaimed, "награды нет");
        check(b.lastEnd().contains("не закончилась"), "причина: " + b.lastEnd());

        // минутные реальные рекламы подряд: после каждой снова находим «СМОТРЕТЬ»
        sim = new SimDevice();
        sim.adModes.add("real"); sim.adModes.add("real"); sim.adModes.add("real");
        sim.realMs = 60_000;
        c = cfg();
        c.set("adsEndWait", 120.0);
        b = bot(sim, c);
        b.runSync(Bot.ADS);
        eq(3, sim.adsClaimed, "минутные рекламы: наград забрано");
        check(b.lastEnd().contains("Скоро"), "минутные: причина " + b.lastEnd());

        // кнопки помечены системой «невидимыми» — всё равно находим
        sim = new SimDevice();
        sim.buttonsHidden = true;
        b = bot(sim, cfg());
        b.runSync(Bot.ADS);
        eq(3, sim.adsClaimed, "скрытые кнопки: наград забрано");

        // закрытие настоящей рекламы можно включить (старое поведение)
        sim = new SimDevice();
        sim.adModes.add("noads"); sim.adModes.add("noads"); sim.adModes.add("real");
        sim.realAutoEnd = false;
        c = cfg();
        c.set("adsCloseReal", true);
        c.set("adsPlayWait", 5.0);
        b = bot(sim, c);
        b.runSync(Bot.ADS);
        eq(3, sim.adsClaimed, "с закрытием: наград забрано");
        check(sim.xTaps >= 1, "с закрытием: крестик нажат");

        // лимит наград за проход
        sim = new SimDevice();
        c = cfg();
        c.set("adsMax", 2.0);
        b = bot(sim, c);
        b.runSync(Bot.ADS);
        eq(2, sim.adsClaimed, "забрано, сколько просили");
        check(b.lastEnd().contains("сколько просили"), "причина: " + b.lastEnd());

        // кнопки «Смотреть» нет и ничего не происходит — не зависаем
        sim = new SimDevice();
        sim.adsAvail = 0;
        b = bot(sim, cfg());
        b.runSync(Bot.ADS);
        check(b.lastEnd().contains("Скоро"), "ничего не доступно: " + b.lastEnd());

        // повтор через N минут: два прохода, потом стоп по времени
        sim = new SimDevice();
        sim.adsAvail = 1;
        c = cfg();
        c.set("adsRepeat", 1.0);
        c.set("stopMinutes", 2.5);
        b = bot(sim, c);
        b.runSync(Bot.ADS);
        check(b.stats.adsPasses >= 2, "проходов: " + b.stats.adsPasses);
        check(b.lastEnd().contains("прошло"), "стоп по времени: " + b.lastEnd());
    }

    static void guard() {
        final SimDevice sim = new SimDevice().add(new Duck("COMMON", 1).price(5));
        sim.foreground = "other.app";
        sim.at(5000, () -> sim.foreground = "game.pkg");
        Cfg c = cfg();
        c.set("guard", true);
        c.set("gamePkg", "game.pkg");
        Bot b = bot(sim, c);
        b.runSync(Bot.FEED);
        check(sim.sawStatus("Автопауза: игра не на экране"), "автопауза при уходе из игры");
        eq(100, sim.ducks.get(0).clicks, "после возврата в игру кормление продолжилось само");
        eq(null, b.autoPausedKind(), "пауза снята");

        final SimDevice sim2 = new SimDevice().add(new Duck("COMMON", 1).price(5));
        sim2.awake = false;
        sim2.at(3000, () -> sim2.awake = true);
        b = bot(sim2, cfg());
        b.runSync(Bot.FEED);
        check(sim2.sawStatus("экран выключен или заблокирован"), "автопауза при блокировке экрана");
        eq(100, sim2.ducks.get(0).clicks, "после разблокировки продолжили");
    }

    static void stopMinutes() {
        SimDevice sim = new SimDevice();
        for (int i = 0; i < 40; i++) sim.add(new Duck("COMMON", 1).price(5));
        Cfg c = cfg();
        c.set("stopMinutes", 0.1);
        Bot b = bot(sim, c);
        b.runSync(Bot.FEED);
        check(b.lastEnd().contains("прошло"), "причина: " + b.lastEnd());
        check(b.stats.ducks < 40, "остановились раньше конца колоды: " + b.stats.ducks);
    }

    static void pauseResume() {
        SimDevice sim = new SimDevice();
        for (int i = 0; i < 5; i++) sim.add(new Duck("COMMON", 1).price(5));
        sim.realDelayMs = 1;
        Cfg c = cfg();
        Bot b = new Bot(sim, c);
        b.start(Bot.FEED);
        try {
            Thread.sleep(40);
            b.pause();
            check(b.isPaused(), "поставлена на паузу");
            Thread.sleep(80);
            int d1 = b.stats.ducks, k1 = b.stats.clicks;
            Thread.sleep(80);
            eq(d1, b.stats.ducks, "на паузе утки не меняются");
            check(b.stats.clicks - k1 <= 10, "на паузе клики почти не идут");
            b.resume();
            b.join(20000);
        } catch (InterruptedException e) { throw new RuntimeException(e); }
        check(!b.isRunning(), "закончили после продолжения");
        eq(100, sim.ducks.get(4).clicks, "дошли до последней утки");
    }

    static void threads() throws Exception {
        // обычный запуск в рабочем потоке, с настоящим наблюдателем за окнами
        SimDevice sim = new SimDevice();
        sim.add(new Duck("COMMON", 1).price(5).ready(40)).add(new Duck("RARE", 3).price(100)).add(new Duck("COMMON", 1).kind("locked"));
        sim.realDelayMs = 1;
        Bot b = new Bot(sim, cfg());
        check(b.start(Bot.FEED), "запущен");
        check(!b.start(Bot.FEED), "второй запуск отклонён");
        b.join(30000);
        check(!b.isRunning(), "закончил сам");
        eq(86, sim.ducks.get(1).clicks, "вторая утка накормлена");
        check(sim.ducks.get(0).clicks >= 40 && sim.ducks.get(0).clicks <= 100, "окно замечено наблюдателем: " + sim.ducks.get(0).clicks);

        // остановка из другого потока посреди работы
        sim = new SimDevice();
        for (int i = 0; i < 200; i++) sim.add(new Duck("COMMON", 1).price(5));
        sim.realDelayMs = 2;
        b = new Bot(sim, cfg());
        b.start(Bot.FEED);
        Thread.sleep(60);
        check(b.isRunning(), "ещё работает");
        long t0 = System.currentTimeMillis();
        b.stop("тест");
        b.join(3000);
        check(!b.isRunning(), "остановлен");
        check(System.currentTimeMillis() - t0 < 2000, "остановка быстрая");
        boolean alive = true;
        for (int i = 0; i < 40 && alive; i++) {   // потоки заканчиваются сразу после остановки, но не мгновенно — даём до 2 с
            alive = false;
            for (Thread t : Thread.getAllStackTraces().keySet()) if (t.getName().startsWith("duckauto") && t.isAlive()) alive = true;
            if (alive) Thread.sleep(50);
        }
        check(!alive, "рабочие потоки завершились");
        eq("тест", b.lastEnd(), "причина остановки");
    }

    public static void main(String[] args) throws Exception {
        System.setOut(new java.io.PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.out), true, "UTF-8"));
        if (args.length > 0) only = args[0];
        run("Разбор цены", CoreTests::parsePrice);
        run("Настройки и JSON, импорт копии из скрипта", CoreTests::cfgAndJson);
        run("Проход кормления (все состояния уток)", CoreTests::feedPass);
        run("Одна проверка цены после первых кликов", CoreTests::recheck);
        run("Окна наград и «Duck ready»", CoreTests::windows);
        run("Окно «READY TO #UCK»", CoreTests::readyToUck);
        run("Конец списка уток", CoreTests::swipeEnd);
        run("Свайп не листает — не кормим", CoreTests::deadSwipe);
        run("Тап справа / по шарику", CoreTests::nextModes);
        run("Зона свайпа", CoreTests::swipeZoneUse);
        run("Эталонные настройки", CoreTests::etalon);
        run("Зона чтения текста", CoreTests::readZone);
        run("Пакетные клики отклонены системой", CoreTests::batchRejected);
        run("Реклама", CoreTests::ads);
        run("Сторож: игра не на экране, экран заблокирован", CoreTests::guard);
        run("Остановка по времени", CoreTests::stopMinutes);
        run("Пауза и продолжение", CoreTests::pauseResume);
        run("Рабочие потоки и остановка", () -> threads());
        run("Мердж: сбор предметов, отчёт, сохранение", MergeTests::collectAndDescribe);
        run("Мердж: без настройки не запускается", MergeTests::problemText);
        run("Мердж: полный проход, скорость", MergeTests::fullRun);
        run("Мердж: очередь и стоп по числу соединений", MergeTests::queueAndStopMerges);
        run("Мердж: потерянные жесты", MergeTests::lostGestures);
        run("Мердж: пакетные жесты отклонены", MergeTests::batchRejected2);
        run("Мердж: максимальный уровень и «не трогать»", MergeTests::maxLevelAndSkip);
        run("Мердж: приоритет и стратегии", MergeTests::priorityAndStrategy);
        run("Мердж: стоп по числу предметов на поле", MergeTests::stopAtCount);
        run("Мердж: окна поверх поля", MergeTests::windowOverlay);
        run("Мердж: поле под панелью", MergeTests::panelMask);
        run("Мердж: нет снимков экрана", MergeTests::noFrames);
        run("Мердж: бот сам выучивает цепочки", MergeTests::learnChain);
        run("Мердж: пауза и остановка в потоке", () -> MergeTests.threadsAndStop());
        run("Мердж: категории, цепочки, варианты (данные)", MergeTests::categoriesApi);
        run("Мердж: приоритет и запрет по категориям", MergeTests::categoryPriorityRun);
        run("Мердж: несколько видов одного предмета", MergeTests::variantsOfItem);
        run("Упорядочивание поля", MergeTests::sortField);
        run("Упорядочивание: по категориям", MergeTests::sortByCategories);
        run("Упорядочивание: потерянные жесты", MergeTests::sortLostGestures);
        run("Мердж: окна наград", MergeTests::rewardWindows);
        run("Мердж: сундук с таймером", MergeTests::openTimerChest);
        run("Мердж: нажатие на сундук, режим «только открывать»", MergeTests::chestTapAndOpenOnly);
        run("Турнир: сдача заказов", MergeTests::tournament);
        run("Турнир: надписи полосы заказов", MergeTests::tourLabels);
        run("Турнир: подбор предметов под заказ", MergeTests::tournamentHunt);
        run("Мердж: стоп по очереди яиц", MergeTests::stopByQueue);
        run("Мердж: разбор карточки", MergeTests::parseCardTexts);
        run("Мердж: названия с карточек", MergeTests::autoNames);
        run("Мердж: одинаковое название — ещё один вид", MergeTests::namedDedupe);
        run("Мердж: свой допуск узнавания предмета", MergeTests::itemTolerance);
        run("Настройки: перенос старых ключей", MergeTests::settingsMigration);
        run("Мердж: плашка «завершаем объединения» — пауза вместо замедления", MergeTests::gameBusyBanner);
        run("Мердж: названия — пустые клетки", MergeTests::autoNamesSkipsEmpty);
        run("Мердж: способ перетаскивания (линия / удержание)", MergeTests::dragModes);
        run("Кормление: слова «занята» настраиваются", CoreTests::busyWords);
        System.out.println();
        System.out.println(fails == 0 ? "Все проверки пройдены: " + checks : "ПРОВАЛЕНО: " + fails + " из " + checks);
        System.exit(fails == 0 ? 0 : 1);
    }
}
