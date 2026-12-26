package ru.duckauto.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static ru.duckauto.core.CoreTests.bot;
import static ru.duckauto.core.CoreTests.cfg;
import static ru.duckauto.core.CoreTests.check;
import static ru.duckauto.core.CoreTests.eq;

/** Сценарии мерджа на имитации поля (MergeSim). */
public class MergeTests {

    /** Поле в настройках и образцы предметов: как после мастера «Снять поле» (кандидаты берутся из collect). */
    static Map<Integer, String> teach(MergeSim sim, Bot b, Cfg c, Set<Integer> skip, int... types) {
        c.setZone("mRegion", sim.fx1, sim.fy1, sim.fx2, sim.fy2);
        c.set("mRows", Double.valueOf(sim.rows));
        c.set("mCols", Double.valueOf(sim.cols));
        int[] keep = sim.board.clone();
        // временно выкладываем по одному предмету каждого типа, чтобы все они попали в кадр
        Arrays.fill(sim.board, 0);
        for (int i = 0; i < types.length; i++) sim.board[i] = types[i];
        Frame f = sim.frame();
        List<Merge.Cand> cands = b.merge.collect(f);
        Map<Integer, String> ids = new HashMap<>();
        String emptyId = null;
        for (Merge.Cand k : cands) {
            int type = sim.board[k.row * sim.cols + k.col];
            if (type == 0) {
                if (emptyId == null) emptyId = Merge.addItem(c, "Пусто", Merge.EMPTY, k.sig).id;
                else Merge.addSample(c, emptyId, k.sig);
            } else if (!ids.containsKey(type)) {
                ids.put(type, Merge.addItem(c, "T" + type, skip != null && skip.contains(type) ? Merge.SKIP : Merge.MERGE, k.sig).id);
            } else Merge.addSample(c, ids.get(type), k.sig);
        }
        System.arraycopy(keep, 0, sim.board, 0, keep.length);
        return ids;
    }

    static Bot setup(MergeSim sim, Cfg c, int... types) {
        Bot b = bot(sim, c);
        teach(sim, b, c, null, types);
        c.set("mIdleStop", Double.valueOf(2));
        return b;
    }

    static MergeSim randomBoard(long seed, int... types) {
        MergeSim sim = new MergeSim(7, 7);
        sim.chain(1, 2, 3, 4, 5);
        sim.fill(seed, 0.2, types);
        return sim;
    }

    // ---------- сценарии ----------
    static void collectAndDescribe() {
        MergeSim sim = new MergeSim(7, 7);
        sim.chain(1, 2, 3);
        sim.fill(5, 0.3, 1, 2, 3);
        Cfg c = cfg();
        Bot b = bot(sim, c);
        c.setZone("mRegion", sim.fx1, sim.fy1, sim.fx2, sim.fy2);
        c.set("mRows", Double.valueOf(7));
        c.set("mCols", Double.valueOf(7));
        List<Merge.Cand> cs = b.merge.collect(sim.frame());
        int total = 0;
        for (Merge.Cand k : cs) total += k.count;
        eq(49, total, "все ячейки попали в группы");
        // три типа предметов + две плитки шахматки (пустые клетки)
        check(cs.size() >= 4 && cs.size() <= 6, "групп: " + cs.size() + " (ждём 3 предмета + 2 плитки)");
        Map<Integer, String> ids = teach(sim, b, c, null, 1, 2, 3);
        eq(3, ids.size(), "добавлено предметов");
        List<Merge.Cand> after = b.merge.collect(sim.frame());
        eq(0, after.size(), "после обучения неопознанных нет");
        String rep = b.merge.describe(sim.frame());
        check(!rep.contains("?"), "в отчёте нет «?»:\n" + rep);
        check(rep.contains("Пар для соединения"), "в отчёте есть число пар");
        // сохранение в настройках и обратно
        Cfg c2 = cfg();
        c2.importJson(c.exportJson());
        List<Merge.MItem> a = Merge.load(c), d = Merge.load(c2);
        eq(a.size(), d.size(), "предметов после экспорта/импорта");
        boolean same = a.size() == d.size();
        for (int i = 0; same && i < a.size(); i++) {
            same = a.get(i).id.equals(d.get(i).id) && a.get(i).sigs.size() == d.get(i).sigs.size();
            for (int j = 0; same && j < a.get(i).sigs.size(); j++) same = Arrays.equals(a.get(i).sigs.get(j), d.get(i).sigs.get(j));
        }
        check(same, "образцы не изменились при экспорте/импорте");
        // порядок и удаление
        int pos0 = indexOf(Merge.load(c), ids.get(3));
        Merge.move(c, ids.get(3), -1);
        eq(pos0 - 1, indexOf(Merge.load(c), ids.get(3)), "предмет переехал на одну позицию выше");
        Merge.remove(c, ids.get(1));
        eq(-1, indexOf(Merge.load(c), ids.get(1)), "предмет удалён");
    }

    static int indexOf(List<Merge.MItem> l, String id) {
        for (int i = 0; i < l.size(); i++) if (l.get(i).id.equals(id)) return i;
        return -1;
    }

    static void problemText() {
        MergeSim sim = new MergeSim(7, 7);
        Cfg c = cfg();
        Bot b = bot(sim, c);
        check(b.merge.problem() != null && b.merge.problem().contains("поле"), "нет поля: " + b.merge.problem());
        c.setZone("mRegion", sim.fx1, sim.fy1, sim.fx2, sim.fy2);
        check(b.merge.problem() != null && b.merge.problem().contains("предмет"), "нет предметов: " + b.merge.problem());
        b.runSync(Bot.MERGE);
        check(!b.isRunning(), "без настройки режим сразу останавливается");
        check(b.lastEnd().contains("Нет предметов") || b.lastEnd().contains("предмет"), "причина: " + b.lastEnd());
        eq(0, sim.drags, "ничего не нажато");
    }

    static void fullRun() {
        MergeSim sim = randomBoard(11, 1, 2, 3, 4);
        Cfg c = cfg();
        Bot b = setup(sim, c, 1, 2, 3, 4, 5);
        int before = 0;
        for (int v : sim.board) if (v != 0) before++;
        long t0 = sim.now();
        b.runSync(Bot.MERGE);
        long dt = sim.now() - t0;
        check(!b.isRunning(), "бот остановился (нечего соединять)");
        eq(0, sim.pairsLeft(), "все пары соединены");
        // единственное, что бот пробует зря, — два предмета высшего уровня (T5): они не соединяются, и он это замечает
        check(sim.wrongDrops <= 8, "лишних перетаскиваний: " + sim.wrongDrops);
        eq(0, sim.busyDrops, "ни одного жеста по ячейке в анимации");
        eq(sim.merged, b.stats.merges, "бот насчитал столько же соединений, сколько прошло в игре");
        check(sim.merged >= 15, "соединений: " + sim.merged + " (из " + before + " предметов)");
        check(sim.batchesDrag > 0, "жесты шли пачками");
        check(b.lastEnd().contains("нечего соединять"), "причина остановки: " + b.lastEnd());
        // время: без последних двух минут ожидания конца
        long work = dt - 2 * 60000;
        System.out.println("    ℹ соединений " + sim.merged + ", в среднем " + (work / Math.max(1, sim.merged)) + " мс на соединение (виртуальные часы), жестов " + sim.drags + ", пачек " + sim.batchesDrag);
        check(work / Math.max(1, sim.merged) < 900, "скорость: " + (work / Math.max(1, sim.merged)) + " мс на соединение");
        check(b.merge.rtDrag() < c.i("mDrag"), "при стабильной работе жест ускорился: " + b.merge.rtDrag() + " мс (было " + c.i("mDrag") + ")");
    }

    static void queueAndStopMerges() {
        MergeSim sim = randomBoard(21, 1, 2);
        sim.queue.addAll(Arrays.asList(1, 1, 2, 1));
        Cfg c = cfg();
        c.set("mStopMerges", Double.valueOf(40));
        Bot b = setup(sim, c, 1, 2, 3, 4, 5);
        b.runSync(Bot.MERGE);
        eq(40, sim.merged, "ровно столько соединений, сколько просили");
        eq(40, b.stats.merges, "счётчик бота");
        check(b.lastEnd().contains("выполнено 40"), "причина: " + b.lastEnd());
    }

    static void lostGestures() {
        MergeSim sim = randomBoard(31, 1, 2, 3);
        sim.dropProb = 0.3;
        Cfg c = cfg();
        Bot b = setup(sim, c, 1, 2, 3, 4, 5);
        b.runSync(Bot.MERGE);
        // при 30 % потерь предмет, у которого подряд не прошли четыре жеста, бот откладывает на 5 минут как «не соединяется»:
        // одна пара может остаться — это осознанная осторожность, а не сбой
        check(sim.pairsLeft() <= 1 && sim.merged >= 30, "несмотря на потерянные жесты соединены почти все пары: осталось " + sim.pairsLeft() + ", соединений " + sim.merged);
        check(sim.lostDrops > 0, "жесты действительно терялись: " + sim.lostDrops);
        check(b.stats.mergeFails > 0, "бот заметил несостоявшиеся соединения: " + b.stats.mergeFails);
        eq(sim.merged, b.stats.merges, "счётчик верный и при потерях");
        check(b.merge.rtDrag() >= 0, "скорость подстроилась");
    }

    static void batchRejected2() {
        MergeSim sim = randomBoard(41, 1, 2, 3);
        sim.rejectBatch = true;
        Cfg c = cfg();
        Bot b = setup(sim, c, 1, 2, 3, 4, 5);
        b.runSync(Bot.MERGE);
        eq(0, sim.pairsLeft(), "без пакетных жестов тоже всё соединено");
        check(sim.drags > 0, "одиночные перетаскивания шли");
        check(sim.batchesDrag <= 2, "пачку больше не пробовали: " + sim.batchesDrag);
        check(sim.logs.stream().anyMatch(s -> s.contains("отклонена")), "в журнале есть причина");
    }

    static void maxLevelAndSkip() {
        MergeSim sim = new MergeSim(7, 7);
        sim.chain(1, 2, 3);
        // тип 9 — «максимальный уровень»: у него нет следующего; тип 8 — отмечен «не трогать»
        int[] fixed = {1, 1, 1, 1, 9, 9, 9, 9, 9, 9, 9, 9, 8, 8, 8, 8, 8, 8, 2, 2};
        for (int i = 0; i < fixed.length; i++) sim.board[i] = fixed[i];
        Cfg c = cfg();
        Bot b = bot(sim, c);
        teach(sim, b, c, new HashSet<>(Arrays.asList(8)), 1, 2, 3, 8, 9);
        c.set("mIdleStop", Double.valueOf(1));
        b.runSync(Bot.MERGE);
        check(sim.mergedByType.getOrDefault(8, 0) == 0, "предметы «не трогать» не соединялись");
        check(sim.count(8) == 6 && sim.count(9) == 8, "их стало столько же: " + sim.count(8) + " и " + sim.count(9));
        check(sim.wrongDrops <= 20, "на максимальном уровне бот сдался быстро: попыток " + sim.wrongDrops);
        check(sim.events.stream().anyMatch(s -> s.contains("максимальный уровень")), "бот сообщил про максимальный уровень");
        eq(0, sim.count(1), "все единицы соединены");
        eq(0, sim.count(2), "все двойки соединены");
        eq(2, sim.count(3), "получилось две тройки");
        check(sim.mergedByType.getOrDefault(1, 0) >= 2, "обычные предметы соединялись: " + sim.mergedByType);
    }

    /** Сундук с таймером — «не трогать», готовый сундук — «открывать нажатием»: ячейка → окно → «ОТКРЫТЬ СУНДУК» → анимация → таймер снова. */
    static void openTimerChest() {
        final MergeSim sim = randomBoard(71, 1, 2, 3);
        sim.put(3, 3, 8);                 // сундук с таймером (тип 8), готовый сундук — тип 9
        sim.openType = 9;
        sim.afterOpenType = 8;
        sim.at(12000, () -> sim.board[3 * 7 + 3] = 9);   // таймер вышел
        Cfg c = cfg();
        Bot b = bot(sim, c);
        Map<Integer, String> ids = teach(sim, b, c, new HashSet<>(Arrays.asList(8)), 1, 2, 3, 4, 5, 8, 9);
        List<Merge.MItem> items = Merge.load(c);
        for (Merge.MItem it : items) if (it.id.equals(ids.get(9))) it.mode = Merge.OPEN;
        Merge.save(c, items);
        c.set("mIdleStop", Double.valueOf(1));
        b.runSync(Bot.MERGE);
        eq(1, sim.opened, "сундук открыт один раз");
        check(sim.events.contains("sheet") && sim.events.contains("open-anim"), "окно и кнопка «ОТКРЫТЬ СУНДУК» были");
        eq(8, sim.board[3 * 7 + 3], "после открытия — снова сундук с таймером");
        eq(0, sim.mergedByType.getOrDefault(8, 0) + sim.mergedByType.getOrDefault(9, 0), "сундуки не соединялись");
        eq(1, b.stats.opened, "в отчёте: открыто 1");
        eq(0, sim.pairsLeft(), "обычные предметы соединены до конца");
        check(b.autoPausedKind() == null, "паузы не было: " + b.autoPausedKind());

        // окно без «МОЖНО ОТКРЫТЬ!» (сундук ещё не готов) — кнопку не нажимаем, автопауза
        final MergeSim s2 = randomBoard(72, 1, 2, 3);
        s2.put(3, 3, 9);
        s2.openType = 9;
        s2.afterOpenType = 8;
        s2.sheetReady = false;
        Cfg c2 = cfg();
        c2.set("guardResume", Boolean.FALSE);
        final Bot b2 = bot(s2, c2);
        Map<Integer, String> ids2 = teach(s2, b2, c2, null, 1, 2, 3, 4, 5, 9);
        List<Merge.MItem> items2 = Merge.load(c2);
        for (Merge.MItem it : items2) if (it.id.equals(ids2.get(9))) it.mode = Merge.OPEN;
        Merge.save(c2, items2);
        final List<String> kinds = new ArrayList<>();
        s2.at(90000, () -> { kinds.add(String.valueOf(b2.autoPausedKind())); b2.stop("тест"); });
        b2.runSync(Bot.MERGE);
        eq("[open]", kinds.toString(), "автопауза «нет окна МОЖНО ОТКРЫТЬ»");
        eq(0, s2.opened, "кнопку не нажимали");
    }

    /** Предметы падают в очередь только после нажатия на сундук; режим «только открывать» ничего не соединяет. */
    static void chestTapAndOpenOnly() {
        for (int variant = 0; variant < 3; variant++) {
            final MergeSim sim = randomBoard(75 + variant, 1, 2, 3);
            sim.put(3, 3, 9);                 // готовый сундук
            sim.openType = 9;
            sim.afterOpenType = 8;
            sim.animNeedsTap = true;
            Cfg c = cfg();
            if (variant == 1) c.set("mChestTap", Boolean.FALSE);
            final Bot b = bot(sim, c);
            Map<Integer, String> ids = teach(sim, b, c, new HashSet<>(Arrays.asList(8)), 1, 2, 3, 4, 5, 8, 9);
            List<Merge.MItem> items = Merge.load(c);
            for (Merge.MItem it : items) if (it.id.equals(ids.get(9))) it.mode = Merge.OPEN;
            Merge.save(c, items);
            c.set("mIdleStop", Double.valueOf(1));
            c.set("guardResume", Boolean.FALSE);
            sim.at(300000, () -> b.stop("тест"));
            b.runSync(variant == 2 ? Bot.OPEN : Bot.MERGE);
            if (variant == 1) {
                eq(0, sim.opened, "без нажатия на сундук предметы не упали в очередь");
                continue;
            }
            eq(1, sim.opened, "сундук открыт, предметы упали в очередь (вариант " + variant + ")");
            check(sim.chestTaps >= 2, "нажатий на сундук: " + sim.chestTaps);
            if (variant == 2) {
                eq(0, sim.mergedByType.getOrDefault(1, 0) + sim.mergedByType.getOrDefault(2, 0) + sim.mergedByType.getOrDefault(3, 0), "в режиме «только открывать» ничего не соединяли");
                check(sim.pairsLeft() > 0, "пары на поле остались");
                eq(1, b.stats.opened, "в отчёте: открыто 1");
            } else eq(0, sim.pairsLeft(), "обычный мердж соединил всё");
        }
        // нечего открывать — запуск отказывает с понятной причиной
        Cfg c0 = cfg();
        Bot b0 = bot(randomBoard(79, 1, 2, 3), c0);
        check(b0.merge.problemOpen() != null, "без предметов «открывать нажатием» режим не запускается");
    }

    /** Мердж с настроенным полем и включённой сдачей заказов; остановки «нечего соединять» нет. */
    static Bot tourBot(MergeSim sim, Cfg c) {
        Bot b = setup(sim, c, 1);
        c.set("mIdleStop", Double.valueOf(0));
        c.set("mTourAlso", Boolean.TRUE);
        return b;
    }

    /** Турнир: «СДАТЬ» нажимается, когда кнопка встала на место; стоп по числу сдач, по тишине; не срабатывает — не долбим. */
    static void tournament() {
        // 1. кнопка выезжает с края экрана; стоп после четырёх сдач (счёт у кубка бот не читает — он на экране только до вступления)
        final MergeSim sim = new MergeSim(7, 7);
        sim.tourOrders = 6;
        sim.tourSlide = true;
        sim.tourStart();
        Cfg c = cfg();
        c.set("mTourMax", Double.valueOf(4));
        final Bot b = tourBot(sim, c);
        sim.at(600000, () -> b.stop("тест: завис"));
        b.runSync(Bot.MERGE);
        check(b.lastEnd().contains("сдано заказов: 4"), "остановка по числу сдач: " + b.lastEnd());
        eq(4, sim.tourDelivered, "сдано четыре заказа");
        eq(4, b.stats.delivered, "в отчёте: сдано 4");
        eq(0, sim.tourEdgeTaps, "по кнопке у края экрана (пока выезжает) не нажимали");

        // 2. заказы кончились — стоп по времени ожидания
        final MergeSim s2 = new MergeSim(7, 7);
        s2.tourOrders = 2;
        s2.tourStart();
        Cfg c2 = cfg();
        c2.set("mTourIdle", Double.valueOf(0.05));
        final Bot b2 = tourBot(s2, c2);
        s2.at(600000, () -> b2.stop("тест: завис"));
        b2.runSync(Bot.MERGE);
        check(b2.lastEnd().contains("заказов нет"), "стоп по тишине: " + b2.lastEnd());
        eq(2, s2.tourDelivered, "обе сдачи прошли");

        // 3. кнопка есть, но не срабатывает: не больше пары нажатий за паузу
        final MergeSim s3 = new MergeSim(7, 7);
        s3.tourOrders = 3;
        s3.tourWorks = false;
        s3.tourStart();
        Cfg c3 = cfg();
        final Bot b3 = tourBot(s3, c3);
        s3.at(60000, () -> b3.stop("тест: время вышло"));
        b3.runSync(Bot.MERGE);
        eq(0, s3.tourDelivered, "ничего не сдано");
        check(s3.tourBtnTaps >= 2 && s3.tourBtnTaps <= 14, "нажатий за минуту: " + s3.tourBtnTaps);

        // 4. предел по числу сдач
        final MergeSim s4 = new MergeSim(7, 7);
        s4.tourOrders = 9;
        s4.tourStart();
        Cfg c4 = cfg();
        c4.set("mTourMax", Double.valueOf(3));
        final Bot b4 = tourBot(s4, c4);
        s4.at(600000, () -> b4.stop("тест: завис"));
        b4.runSync(Bot.MERGE);
        check(b4.lastEnd().contains("сдано заказов: 3"), "стоп по числу сдач: " + b4.lastEnd());

        // 5. проверка «что видит бот»
        final MergeSim s5 = new MergeSim(7, 7);
        s5.tourOrders = 1;
        s5.tourStart();
        Bot b5 = bot(s5, cfg());
        String d = b5.tour.describe();
        check(d.contains("СДАТЬ") && d.contains("найдена"), "описание: " + d);

        // 5б. следующий покупатель приходит быстро (0,8 с): сдача засчитана, как только кнопка ушла, не дожидаясь конца ожидания
        final MergeSim q = new MergeSim(7, 7);
        q.tourGap = 800;
        q.tourOrders = 3;
        q.tourStart();
        Cfg cq = cfg();
        cq.set("mTourIdle", Double.valueOf(0.05));
        final Bot bq = tourBot(q, cq);
        q.at(600000, () -> bq.stop("тест: завис"));
        bq.runSync(Bot.MERGE);
        eq(3, q.tourDelivered, "быстрые покупатели: все три сдачи прошли");
        eq(3, bq.stats.delivered, "и в отчёте три, без «не сработала»");
        eq(3, q.tourBtnTaps, "по каждой кнопке нажали один раз");

        // 6. «Мердж» с включённой сдачей заказов: и поле доведено до конца, и заказы сданы
        final MergeSim s6 = randomBoard(61, 1, 2, 3);
        s6.tourOrders = 5;
        s6.tourStart();
        Cfg c6 = cfg();
        c6.set("mTourAlso", Boolean.TRUE);
        Bot b6 = setup(s6, c6, 1, 2, 3, 4, 5);
        b6.runSync(Bot.MERGE);
        eq(0, s6.pairsLeft(), "мердж довёл поле до конца");
        eq(5, s6.tourDelivered, "и заказы сданы");

        // 7. «Турнир» вместе с мерджем
        final MergeSim s7 = randomBoard(62, 1, 2, 3);
        s7.tourOrders = 4;
        s7.tourStart();
        Cfg c7 = cfg();
        c7.set("mTourAlso", Boolean.TRUE);
        c7.set("mTourIdle", Double.valueOf(3));   // в турнире мердж сам не останавливается: ждёт новые заказы
        Bot b7 = setup(s7, c7, 1, 2, 3, 4, 5);
        c7.set("mIdleStop", Double.valueOf(0));
        b7.runSync(Bot.MERGE);
        eq(0, s7.pairsLeft(), "в режиме «Турнир + соединять» поле доведено до конца");
        eq(4, s7.tourDelivered, "заказы сданы");
        check(b7.lastEnd().contains("заказов нет"), "остановка по тишине заказов: " + b7.lastEnd());
    }

    /** Читает полосу заказов по набору надписей: текст, доля x, доля y, текст, … (как их отдаёт игра). */
    static Tour.View tourRead(Cfg c, Object... spec) {
        MergeSim s = new MergeSim(7, 7);
        for (int i = 0; i < spec.length; i += 3) s.label((String) spec[i], ((Number) spec[i + 1]).doubleValue(), ((Number) spec[i + 2]).doubleValue());
        return bot(s, c).tour.read();
    }

    /**
     * Надписи полосы заказов так, как их отдаёт игра: у элементов английская подпись перед текстом («button СДАТЬ»,
     * «clan logo СТАЯ»). Раньше кнопка с такой подписью не находилась (лог пользователя: «кнопка не найдена»).
     */
    static void tourLabels() {
        // 1. отбрасывание английской подписи
        eq("СДАТЬ", Tour.bare("button СДАТЬ"), "«button СДАТЬ» → «СДАТЬ»");
        eq("СДАТЬ", Tour.bare("СДАТЬ"), "голое «СДАТЬ» не меняется");
        eq("СТАЯ", Tour.bare("clan logo СТАЯ"), "несколько слов подписи");
        eq("СДАТЬ!", Tour.bare("  ui   main_button  СДАТЬ! "), "лишние пробелы и «_» в подписи");
        eq("button", Tour.bare("button"), "единственное слово остаётся");
        eq("Lpv94.KURKARU", Tour.bare("Lpv94.KURKARU"), "ник без пробелов не трогаем");
        eq("ЧЕРЕЗ 03:59:12", Tour.bare("ЧЕРЕЗ 03:59:12"), "русский текст не трогаем");
        eq("", Tour.bare(null), "null → пусто");

        // 2. весь набор надписей из лога пользователя (координаты — проценты экрана)
        Object[] real = {
            "Lpv94.KURKARU", .11, .14, "clan logo СТАЯ", .30, .14, "wallet", .49, .14, "674.7K", .71, .14,
            "dmd corn", .80, .14, "32", .87, .14, "dmd stars", .93, .14, "button СДАТЬ", .34, .27,
            "Tournament resource", .38, .19, "5", .41, .18, "Egg", .33, .25, "Checkmark", .36, .23,
            "cup icon", .11, .22, "СТАРТ", .11, .26};
        Tour.View v = tourRead(cfg(), real);
        check(v.btn != null && "button СДАТЬ".equals(v.btn.t), "кнопка «button СДАТЬ» найдена");
        eq(1, v.all.size(), "кнопкой считается одна надпись из четырнадцати");
        MergeSim sim = new MergeSim(7, 7);
        for (int i = 0; i < real.length; i += 3) sim.label((String) real[i], ((Number) real[i + 1]).doubleValue(), ((Number) real[i + 2]).doubleValue());
        Bot b = bot(sim, cfg());
        String d = b.tour.describe();
        check(d.contains("Кнопка «СДАТЬ»: найдена (34%, 27%)"), "проверка видит кнопку: " + d);
        check(b.tour.offer(), "кнопка видна — цикл мерджа ждёт сдачи");

        // 3. выражение из настроек: прежнее по умолчанию (оно уже сохранено у пользователей), своё, и такое, что ждёт подпись
        for (String re : new String[] {"^СДАТЬ[.!]?$", "^(СДАТЬ|ОТДАТЬ)$", "^button СДАТЬ$", "СДАТЬ"}) {
            Cfg c = cfg();
            c.set("mTourBtn", re);
            check(tourRead(c, real).btn != null, "выражение «" + re + "»: кнопка найдена");
        }
        Cfg other = cfg();
        other.set("mTourBtn", "^(СДАТЬ|ОТДАТЬ)$");
        check(tourRead(other, "button ОТДАТЬ", .5, .27).btn != null, "своё слово на кнопке находится");
        check(tourRead(cfg(), "button ОТДАТЬ", .5, .27).btn == null, "по умолчанию «ОТДАТЬ» — не кнопка");

        // 4. посторонние надписи кнопкой не считаются
        check(tourRead(cfg(), "button СДАТЬ ВСЁ", .34, .27).btn == null, "«СДАТЬ ВСЁ» — другая кнопка");
        check(tourRead(cfg(), "Tournament resource", .38, .19, "5", .41, .18, "Egg", .33, .25, "Checkmark", .36, .23).btn == null, "без кнопки — не найдена");
        check(tourRead(cfg(), "button СДАТЬ", .34, .60).btn == null, "кнопка вне полосы заказов не считается");
        Tour.View edge = tourRead(cfg(), "button СДАТЬ", .99, .27);
        check(edge.btn == null && edge.all.size() == 1, "кнопка у самого края (выезжает) ещё не готова, но замечена");

        // 5. счёт у кубка («5/30», «СТАРТ») — не кнопка и бота не сбивает
        check(tourRead(cfg(), "5/30", .07, .255, "СТАРТ", .11, .26).btn == null, "счёт и «СТАРТ» кнопкой не считаются");
        Tour.View both = tourRead(cfg(), "5/30", .07, .255, "button СДАТЬ", .34, .27);
        check(both.btn != null && both.all.size() == 1, "рядом со счётом кнопка находится");

        // 6. запуск режима с настоящей подписью и с голой — обе сдают заказы
        for (final String label : new String[] {"button СДАТЬ", "СДАТЬ"}) {
            final MergeSim s = new MergeSim(7, 7);
            s.tourBtnLabel = label;
            s.tourOrders = 2;
            s.tourStart();
            Cfg c = cfg();
            c.set("mTourIdle", Double.valueOf(0.05));
            final Bot bb = tourBot(s, c);
            s.at(600000, () -> bb.stop("тест: завис"));
            bb.runSync(Bot.MERGE);
            eq(2, s.tourDelivered, "надпись «" + label + "»: обе сдачи прошли");
        }
    }

    /**
     * Подбор под заказ: заказ ждёт без кнопки — бот сначала соединяет то, что даст недостающий предмет; предметы с зелёной рамкой
     * не трогает; сдача не голодает, даже когда соединения идут без перерыва.
     */
    static void tournamentHunt() {
        // 1. тип 1 стоит в списке первым, но из него выйдет 2 (их уже три на поле); тип 5 даст недостающий 6 — его и просят
        for (int variant = 0; variant < 2; variant++) {
            final MergeSim sim = new MergeSim(7, 7);
            sim.chain(1, 2);
            sim.chain(5, 6);
            sim.put(0, 0, 1).put(0, 1, 1).put(0, 2, 1).put(0, 3, 1).put(2, 0, 2).put(2, 1, 2).put(2, 2, 2).put(4, 0, 5).put(4, 1, 5);
            sim.tourNeeds.add(6);
            Cfg c = cfg();
            c.set("mTourHuntAfter", Double.valueOf(0));
            final Bot b = tourBot(sim, c);
            Map<Integer, String> ids = teach(sim, b, c, new HashSet<>(Arrays.asList(2)), 1, 2, 5, 6);
            Merge.setNext(c, ids.get(1), ids.get(2));
            Merge.setNext(c, ids.get(5), ids.get(6));
            c.set("mStopMerges", Double.valueOf(1));
            if (variant == 1) {   // подбор выключен, соединяем всё подряд по списку
                c.set("mTourHunt", Boolean.FALSE);
            }
            sim.at(300000, () -> b.stop("тест: завис"));
            b.runSync(Bot.MERGE);
            eq(1, sim.mergedTypes.size(), "одно соединение (вариант " + variant + ")");
            eq(variant == 0 ? 5 : 1, sim.mergedTypes.get(0).intValue(), "первым соединили " + (variant == 0 ? "то, что даёт недостающий предмет" : "по списку"));
        }

        // 2. подбор до конца: появился 6 — сдали заказ и остановились; остальное поле не тронуто
        final MergeSim s2 = new MergeSim(7, 7);
        s2.chain(1, 2);
        s2.chain(5, 6);
        s2.put(0, 0, 1).put(0, 1, 1).put(0, 2, 1).put(0, 3, 1).put(2, 0, 2).put(2, 1, 2).put(2, 2, 2).put(4, 0, 5).put(4, 1, 5);
        s2.tourNeeds.add(6);
        Cfg c2 = cfg();
        final Bot b2 = tourBot(s2, c2);
        c2.set("mTourHuntAfter", Double.valueOf(0));
        Map<Integer, String> ids2 = teach(s2, b2, c2, new HashSet<>(Arrays.asList(2)), 1, 2, 5, 6);
        Merge.setNext(c2, ids2.get(1), ids2.get(2));
        Merge.setNext(c2, ids2.get(5), ids2.get(6));
        c2.set("mTourMax", Double.valueOf(1));
        s2.at(300000, () -> b2.stop("тест: завис"));
        b2.runSync(Bot.MERGE);
        check(b2.lastEnd().contains("сдано заказов: 1"), "остановка после сдачи: " + b2.lastEnd());
        eq(1, s2.tourDelivered, "заказ сдан");

        // 3. предмет, подсвеченный зелёной рамкой, не соединяют: ближайшая пара — с ним, но берут другую
        final MergeSim s3 = new MergeSim(7, 7);
        s3.chain(7, 8);
        s3.put(0, 0, 7).put(0, 1, 7).put(5, 5, 7);
        s3.tourNeeds.add(7);
        s3.tourWorks = false;   // кнопка не срабатывает — рамка остаётся на месте
        Cfg c3 = cfg();
        c3.set("mTourAlso", Boolean.TRUE);
        c3.set("mStopMerges", Double.valueOf(1));
        final Bot b3 = bot(s3, c3);
        teach(s3, b3, c3, new HashSet<>(Arrays.asList(8)), 7, 8);
        s3.at(300000, () -> b3.stop("тест: завис"));
        b3.runSync(Bot.MERGE);
        eq(1, s3.merged, "одно соединение");
        check(!s3.mergedCells.contains(0), "подсвеченную ячейку (0,0) не соединяли: " + s3.mergedCells);
        check(s3.mergedCells.contains(1) && s3.mergedCells.contains(5 * 7 + 5), "соединили две другие: " + s3.mergedCells);

        // 4. соединения идут без перерыва (очередь не кончается), покупатель приходит позже — сдача не ждёт конца мерджа
        final MergeSim s4 = new MergeSim(7, 7);
        s4.chain(1, 2, 3, 4, 5, 6, 7, 8, 9);
        s4.fill(44, 0.0, 1, 1, 1, 2);
        s4.put(6, 6, 9);
        s4.queue.add(1);
        s4.tourNeeds.add(9);
        final long arrive = 20000 + s4.now();
        s4.tourNeedAt = arrive;
        Cfg c4 = cfg();
        c4.set("mTourAlso", Boolean.TRUE);
        c4.set("mTourMax", Double.valueOf(1));
        final Bot b4 = bot(s4, c4);
        teach(s4, b4, c4, new HashSet<>(Arrays.asList(9)), 1, 2, 3, 4, 5, 6, 7, 8, 9);
        s4.at(200000, () -> b4.stop("тест: завис"));
        b4.runSync(Bot.MERGE);
        check(b4.lastEnd().contains("сдано заказов: 1"), "сдали и остановились: " + b4.lastEnd());
        eq(1, s4.tourDelivered, "заказ сдан");
        check(s4.merged > 20, "соединения шли всё это время: " + s4.merged);
        long late = s4.deliveredAt.get(0) - arrive;
        check(late >= 0 && late <= 8000, "сдали не позже 8 с после прихода покупателя: " + late + " мс");

        // 5. проверка «что видит бот»: подсвеченная ячейка названа по ряду и столбцу
        final MergeSim s5 = new MergeSim(7, 7);
        s5.chain(7, 8);
        s5.put(2, 4, 7).put(5, 1, 7);
        s5.tourNeeds.add(7);
        Cfg c5 = cfg();
        Bot b5 = bot(s5, c5);
        check(b5.tour.describe().contains("Поле мерджа не задано"), "без поля подсветку не ищем");
        teach(s5, b5, c5, new HashSet<>(Arrays.asList(8)), 7, 8);
        String d5 = b5.tour.describe();
        check(d5.contains("ряд 3, столбец 5") && !d5.contains("ряд 6"), "подсвечена первая из двух одинаковых ячеек: " + d5);
    }

    /** Названия с карточки: категория из текста перед скобками, уровень из скобок, цепочки по уровням. */
    static void autoNames() {
        MergeSim sim = new MergeSim(7, 7);
        sim.chain(1, 2, 3);
        sim.fill(81, 0.25, 1, 2, 3, 7);
        sim.cardText.put(1, "ЯЙЦО ЛЮБВИ [4] ♥ 131-178");
        sim.cardText.put(2, "ЯЙЦО ЛЮБВИ [5] ♥ 200-300");
        sim.cardText.put(3, "ЯЙЦО ЛЮБВИ [6]");
        sim.cardText.put(7, "СУНДУК С КОРНОМ [4] 5 500");
        Cfg c = cfg();
        Bot b = bot(sim, c);
        c.setZone("mRegion", sim.fx1, sim.fy1, sim.fx2, sim.fy2);
        c.set("mRows", Double.valueOf(sim.rows));
        c.set("mCols", Double.valueOf(sim.cols));
        // пустые клетки заранее отмечены (как советует инструкция)
        int[] keep = sim.board.clone();
        java.util.Arrays.fill(sim.board, 0);
        List<Merge.Cand> tiles = b.merge.collect(sim.frame());
        String emptyId = null;
        for (Merge.Cand k : tiles) {
            if (emptyId == null) emptyId = Merge.addItem(c, "Пусто", Merge.EMPTY, k.sig).id; else Merge.addSample(c, emptyId, k.sig);
        }
        System.arraycopy(keep, 0, sim.board, 0, keep.length);
        Frame f = sim.frame();
        List<Merge.Cand> found = b.merge.collect(f);
        eq(4, found.size(), "неопознанных видов: 4");
        List<Merge.Named> named = b.merge.readNames(f, found);
        int ok = 0;
        for (Merge.Named n : named) if (n.card != null && n.card.ok()) ok++;
        eq(4, ok, "карточка прочитана у всех");
        for (Merge.Named n : named) Merge.addNamed(c, n.card.category, n.card.level, n.cand.sig);
        int links = Merge.linkByLevel(c);
        eq(2, links, "связи 4→5→6");
        final Merge.MItem lov4 = byName(c, "Яйцо любви [4]");
        check(lov4 != null && lov4.level == 4 && lov4.cat != null, "предмет «Яйцо любви [4]» с уровнем и категорией");
        Merge.MItem lov5 = byName(c, "Яйцо любви [5]");
        check(lov5 != null && lov5.id.equals(lov4.next), "после [4] идёт [5]");
        eq(2, Merge.loadCats(c).size(), "категорий: «Яйцо любви» и «Сундук с корном»");
        // повторный сбор: всё опознано, нового нет
        eq(0, b.merge.collect(sim.frame()).size(), "после добавления неопознанных нет");

        // повторное нажатие на тот же предмет — ещё один вид, а не новый предмет
        Merge.MItem again = Merge.addNamed(c, "Яйцо любви", 4, new int[Merge.N]);
        eq(lov4.id, again.id, "тот же предмет, добавлен вид");
        eq(2, byName(c, "Яйцо любви [4]").sigs.size(), "видов у «[4]»: 2");
    }

    static Merge.MItem byName(Cfg c, String name) {
        for (Merge.MItem it : Merge.load(c)) if (it.name.equals(name)) return it;
        return null;
    }

    static Merge.MItem byId(Cfg c, String id) {
        for (Merge.MItem it : Merge.load(c)) if (it.id.equals(id)) return it;
        return null;
    }

    static int[] flat(int v) {
        int[] s = new int[Merge.N];
        java.util.Arrays.fill(s, v);
        return s;
    }

    /**
     * Одинаковое название — это ещё один вид того же предмета, где бы он ни лежал: в другой категории (перенесли руками,
     * в старой остались пустые), под другим именем (переименовали) или добавленный раньше без запомненной карточки.
     */
    static void namedDedupe() {
        // 1. предмет перенесли в другую категорию, прежняя осталась пустой — повторное названия не делает копию
        Cfg c = cfg();
        Merge.MItem g1 = Merge.addNamed(c, "Гроздь винограда", 1, flat(10));
        Merge.MItem p5 = Merge.addNamed(c, "Божественный пир", 5, flat(50));
        check(g1.cat != null && p5.cat != null && !g1.cat.equals(p5.cat), "две категории: у каждой карточки своя");
        final String oldCat = g1.cat;
        Merge.setCat(c, g1.id, p5.cat);                  // как сделал пользователь: «Гроздь винограда [1]» уехала в «Божественный пир»
        eq(2, Merge.loadCats(c).size(), "категорий две (прежняя теперь пустая)");
        Merge.MItem again = Merge.addNamed(c, "Гроздь винограда", 1, flat(11));
        eq(g1.id, again.id, "тот же предмет, а не копия");
        eq(2, Merge.load(c).size(), "предметов по-прежнему два");
        eq(2, byId(c, g1.id).sigs.size(), "у предмета два вида");
        eq(p5.cat, byId(c, g1.id).cat, "категория не изменилась — остался в «Божественный пир»");
        eq(2, Merge.loadCats(c).size(), "новых категорий нет");
        // прежняя пустая категория удалена — то же самое
        Merge.removeCat(c, oldCat);
        again = Merge.addNamed(c, "Гроздь винограда", 1, flat(12));
        eq(g1.id, again.id, "после удаления пустой категории — тот же предмет");
        eq(3, byId(c, g1.id).sigs.size(), "видов три");
        eq(1, Merge.loadCats(c).size(), "категория осталась одна, пустая не воскресла");
        eq(2, Merge.load(c).size(), "предметов всё ещё два");

        // 2. регистр и пробелы в карточке не важны
        again = Merge.addNamed(c, "  ГРОЗДЬ   винограда ", 1, flat(13));
        eq(g1.id, again.id, "регистр и лишние пробелы не мешают");
        eq(4, byId(c, g1.id).sigs.size(), "видов четыре");

        // 3. другой уровень — другой предмет
        Merge.MItem g2 = Merge.addNamed(c, "Гроздь винограда", 2, flat(20));
        check(!g2.id.equals(g1.id), "другой уровень — новый предмет");
        eq(3, Merge.load(c).size(), "предметов три");
        eq(2, g2.level, "у нового предмета уровень 2");

        // 4. переименовали предмет — находим по запомненной карточке, а не по имени
        List<Merge.MItem> items = Merge.load(c);
        for (Merge.MItem it : items) if (it.id.equals(g1.id)) it.name = "Виноград (мой)";
        Merge.save(c, items);
        again = Merge.addNamed(c, "Гроздь винограда", 1, flat(14));
        eq(g1.id, again.id, "переименованный предмет найден по карточке");
        eq("Виноград (мой)", byId(c, g1.id).name, "имя, данное пользователем, не затёрто");
        eq(3, Merge.load(c).size(), "копии нет");

        // 5. предмет без запомненной карточки (из старого файла настроек): имя вида «Название [N]»
        Cfg d = cfg();
        Merge.MItem old = Merge.addItem(d, "Яйцо любви [6]", Merge.MERGE, flat(60), null);
        check(old.card == null, "у старого предмета карточка не запомнена");
        again = Merge.addNamed(d, "Яйцо любви", 6, flat(61));
        eq(old.id, again.id, "старый предмет найден по имени");
        eq(1, Merge.load(d).size(), "копии нет");
        eq("ЯЙЦО ЛЮБВИ|6", byId(d, old.id).card, "карточка теперь запомнена");
        eq(6, byId(d, old.id).level, "уровень проставлен");
        eq(0, Merge.loadCats(d).size(), "категория не создана, если предмет уже есть");

        // 6. пустая клетка не принимает виды: карточка с тем же названием даёт отдельный предмет
        Merge.MItem blank = Merge.addItem(d, "Яйцо любви [7]", Merge.EMPTY, flat(70), null);
        again = Merge.addNamed(d, "Яйцо любви", 7, flat(71));
        check(!again.id.equals(blank.id) && !again.empty(), "пустая клетка не принимает карточку");
        eq(1, byId(d, blank.id).sigs.size(), "образцов у пустой клетки не прибавилось");
        eq(again.id, Merge.findByName(Merge.load(d), "яйцо любви [7]").id, "по имени находится предмет, а не пустая клетка");

        // 7. старые дубли в двух категориях — берём лежащий в категории с названием карточки (в любом порядке)
        for (int order = 0; order < 2; order++) {
            Cfg e = cfg();
            Merge.Cat other = Merge.addCat(e, "Чужая");
            Merge.Cat own = Merge.addCat(e, "Пирог");
            Merge.MItem a, b;
            if (order == 0) {
                a = Merge.addItem(e, "Пирог [1]", Merge.MERGE, flat(1), other.id);
                b = Merge.addItem(e, "Пирог [1]", Merge.MERGE, flat(2), own.id);
            } else {
                b = Merge.addItem(e, "Пирог [1]", Merge.MERGE, flat(2), own.id);
                a = Merge.addItem(e, "Пирог [1]", Merge.MERGE, flat(1), other.id);
            }
            again = Merge.addNamed(e, "Пирог", 1, flat(3));
            eq(b.id, again.id, "дубль: выбран предмет из категории «Пирог» (порядок " + order + ")");
            eq(2, byId(e, b.id).sigs.size(), "вид добавлен выбранному");
            eq(1, byId(e, a.id).sigs.size(), "второму дублю ничего не добавлено");
            eq(2, Merge.load(e).size(), "новых предметов нет (порядок " + order + ")");
        }

        // 8. «найти по названию» для ручного именования
        Cfg f = cfg();
        Merge.MItem k = Merge.addItem(f, "Нефрит [5]", Merge.MERGE, flat(5), null);
        eq(k.id, Merge.findByName(Merge.load(f), "  нефрит  [5]").id, "поиск по названию без учёта регистра и пробелов");
        check(Merge.findByName(Merge.load(f), "Нефрит [6]") == null, "другое название не находится");
        check(Merge.findByName(Merge.load(f), "   ") == null, "пустое название не находится");

        // 9. экспорт/импорт: ключ карточки сохраняется
        Cfg g = cfg();
        Merge.MItem q = Merge.addNamed(g, "Яйцо любви", 4, flat(40));
        String json = g.exportJson();
        Cfg h = cfg();
        h.importJson(json);
        eq("ЯЙЦО ЛЮБВИ|4", byId(h, q.id).card, "карточка пережила экспорт и импорт");
        again = Merge.addNamed(h, "Яйцо любви", 4, flat(41));
        eq(q.id, again.id, "после импорта новое название — снова ещё один вид");
        eq(1, Merge.load(h).size(), "копии после импорта нет");
    }

    /** Пустые клетки не выбираются: карточка от прежней ячейки к ним не приписывается. */
    static void autoNamesSkipsEmpty() {
        MergeSim sim = new MergeSim(7, 7);
        sim.chain(1, 2);
        sim.fill(82, 0.3, 1, 2);
        sim.cardText.put(1, "ЯЙЦО [1]");
        sim.cardText.put(2, "ЯЙЦО [2]");
        Cfg c = cfg();
        Bot b = bot(sim, c);
        c.setZone("mRegion", sim.fx1, sim.fy1, sim.fx2, sim.fy2);
        c.set("mRows", Double.valueOf(sim.rows));
        c.set("mCols", Double.valueOf(sim.cols));
        Frame f = sim.frame();
        List<Merge.Cand> found = b.merge.collect(f);
        List<Merge.Named> named = b.merge.readNames(f, found);
        int ok = 0;
        for (Merge.Named n : named) if (n.card != null && n.card.ok() && !n.stale) ok++;
        check(ok <= 2, "названы не больше двух видов предметов, пустые не названы: " + ok);
        check(ok >= 1, "хотя бы один предмет назван");
    }

    static void parseCardTexts() {
        java.util.List<Types.Item> its = new java.util.ArrayList<>();
        its.add(new Types.Item("ЯЙЦО ЛЮБВИ [6] 131-178", 300, 2000));
        Merge.Card c = Merge.parseCard(its, 30);
        check(c.ok() && c.category.equals("Яйцо любви") && c.level == 6, "одной надписью: " + c.category + " " + c.level);
        its.clear();
        its.add(new Types.Item("[12]", 400, 1990));
        its.add(new Types.Item("ЯЙЦО", 250, 2000));
        its.add(new Types.Item("ШАНС ПОЛУЧИТЬ 100000", 300, 2100));
        c = Merge.parseCard(its, 30);
        check(c.ok() && c.category.equals("Яйцо") && c.level == 12, "«[12]» отдельно: " + c.category + " " + c.level);
        // спрятанные «за» карточкой надписи не примешиваются к названию (как на настоящем экране)
        its.clear();
        its.add(new Types.Item("БОНУС СТАИ", 250, 1905));
        its.add(new Types.Item("МАЛЫЙ ПИР", 230, 1900));
        its.add(new Types.Item("60", 440, 1900));
        its.add(new Types.Item("[4]", 350, 1900));
        its.add(new Types.Item("СЛЕДУЮЩЕЕ ЯЙЦО И ЕЩЁ 3270", 700, 1905));
        its.add(new Types.Item("egg", 400, 2040));
        c = Merge.parseCard(its, 30);
        check(c.ok() && c.category.equals("Малый пир") && c.level == 4, "название без «БОНУС СТАИ»: " + c.category);
        its.clear();
        its.add(new Types.Item("ЯЙЦО ЛЮБВИ", 260, 2060));
        its.add(new Types.Item("[6]", 400, 2060));
        its.add(new Types.Item("131-178", 500, 2060));
        its.add(new Types.Item("СОЕДИНИ УР. 1-2", 250, 2065));
        its.add(new Types.Item("heart", 460, 2060));
        c = Merge.parseCard(its, 30);
        check(c.ok() && c.category.equals("Яйцо любви") && c.level == 6, "название без «СОЕДИНИ УР. 1-2»: " + c.category);
        its.clear();
        its.add(new Types.Item("СЛЕДУЮЩЕЕ ЯЙЦО И ЕЩЁ 3270", 300, 1900));
        check(!Merge.parseCard(its, 30).ok(), "без скобок — не карточка");
    }

    static void stopByQueue() {
        // очередь больше предела — работаем до конца; когда упала до предела — стоп
        final MergeSim sim = randomBoard(91, 1, 2, 3);
        sim.queueLeft = 3270;
        Cfg c = cfg();
        c.set("mStopQueue", Double.valueOf(3250));
        Bot b = setup(sim, c, 1, 2, 3, 4, 5);
        b.runSync(Bot.MERGE);
        check(b.lastEnd().contains("в очереди осталось яиц: 3250"), "остановка по очереди: " + b.lastEnd());
        check(b.stats.merges >= 20 && b.stats.merges <= 20, "одно соединение — минус одно яйцо: соединений " + b.stats.merges);
        check(sim.pairsLeft() > 0, "остановились, не доделав поле");

        // предел ниже очереди — не мешает
        final MergeSim s2 = randomBoard(92, 1, 2, 3);
        s2.queueLeft = 3270;
        Cfg c2 = cfg();
        c2.set("mStopQueue", Double.valueOf(100));
        Bot b2 = setup(s2, c2, 1, 2, 3, 4, 5);
        b2.runSync(Bot.MERGE);
        eq(0, s2.pairsLeft(), "очередь выше предела — поле доведено до конца");

        // надписи нет (закрыта окном) — не останавливаемся
        final MergeSim s3 = randomBoard(93, 1, 2, 3);
        Cfg c3 = cfg();
        c3.set("mStopQueue", Double.valueOf(100));
        Bot b3 = setup(s3, c3, 1, 2, 3, 4, 5);
        b3.runSync(Bot.MERGE);
        eq(0, s3.pairsLeft(), "без надписи очереди условие не срабатывает");
    }

    static void priorityAndStrategy() {
        // два вида предметов: первым соединяется тот, что выше в списке
        MergeSim sim = new MergeSim(7, 7);
        sim.chain(1, 2, 3).chain(11, 12);
        sim.put(0, 0, 1).put(0, 6, 1).put(6, 0, 11).put(6, 6, 11);
        Cfg c = cfg();
        Bot b = setup(sim, c, 1, 2, 3, 11, 12);
        b.runSync(Bot.MERGE);
        eq(1, sim.mergedTypes.get(0), "первым соединён предмет, стоящий выше в списке");

        MergeSim sim2 = new MergeSim(7, 7);
        sim2.chain(1, 2, 3).chain(11, 12);
        sim2.put(0, 0, 1).put(0, 6, 1).put(6, 0, 11).put(6, 6, 11);
        Cfg c2 = cfg();
        Bot b2 = bot(sim2, c2);
        Map<Integer, String> ids = teach(sim2, b2, c2, null, 1, 2, 3, 11, 12);
        c2.set("mIdleStop", Double.valueOf(1));
        Merge.move(c2, ids.get(11), -1);
        Merge.move(c2, ids.get(11), -1);
        Merge.move(c2, ids.get(11), -1);
        b2.runSync(Bot.MERGE);
        eq(11, sim2.mergedTypes.get(0), "после перестановки первым соединяется другой предмет");

        // «старшие сначала» / «младшие сначала» внутри цепочки (связи «следующий» заданы вручную)
        for (String st : new String[]{"high", "low"}) {
            MergeSim s3 = new MergeSim(7, 7);
            s3.chain(1, 2, 3);
            s3.put(0, 0, 1).put(0, 6, 1).put(6, 0, 2).put(6, 6, 2);
            Cfg c3 = cfg();
            Bot b3 = bot(s3, c3);
            Map<Integer, String> m3 = teach(s3, b3, c3, null, 1, 2, 3);
            List<Merge.MItem> li = Merge.load(c3);
            for (Merge.MItem it : li) {
                if (it.id.equals(m3.get(1))) it.next = m3.get(2);
                if (it.id.equals(m3.get(2))) it.next = m3.get(3);
            }
            Merge.save(c3, li);
            c3.set("mStrategy", st);
            c3.set("mIdleStop", Double.valueOf(1));
            c3.set("mMulti", Double.valueOf(1));
            b3.runSync(Bot.MERGE);
            eq("high".equals(st) ? 2 : 1, s3.mergedTypes.get(0), "стратегия " + st + ": первым соединён");
        }
    }

    static void stopAtCount() {
        MergeSim sim = new MergeSim(7, 7);
        sim.chain(1, 2, 3, 4);
        sim.fill(3, 0.2, 1, 2);
        Cfg c = cfg();
        Bot b = bot(sim, c);
        Map<Integer, String> ids = teach(sim, b, c, null, 1, 2, 3, 4);
        List<Merge.MItem> li = Merge.load(c);
        for (Merge.MItem it : li) if (it.id.equals(ids.get(3))) it.stopAt = 2;
        Merge.save(c, li);
        c.set("mIdleStop", Double.valueOf(2));
        b.runSync(Bot.MERGE);
        check(b.lastEnd().contains("на поле"), "стоп по числу предметов на поле: " + b.lastEnd());
        check(sim.count(3) >= 2, "на поле не меньше двух «T3»: " + sim.count(3));
    }

    static void windowOverlay() {
        // выскочило окно награды, закрывающее поле: бот закрывает его и продолжает
        final MergeSim sim = randomBoard(51, 1, 2, 3);
        sim.at(4000, () -> sim.win = "daily");
        Cfg c = cfg();
        Bot b = setup(sim, c, 1, 2, 3, 4, 5);
        b.runSync(Bot.MERGE);
        check(sim.events.contains("win:daily") || sim.win == null, "окно появлялось");
        check(sim.events.stream().anyMatch(s -> s.startsWith("win-closed")), "окно закрыто ботом: " + sim.events);
        eq(0, sim.pairsLeft(), "после окна работа продолжилась до конца");

        // окно, которое бот не знает (ничего не видно в тексте): автопауза, а не слепые нажатия
        final MergeSim sim2 = randomBoard(52, 1, 2, 3);
        final List<String> kinds = new ArrayList<>();
        Cfg c2 = cfg();
        c2.set("guardResume", Boolean.FALSE);
        final Bot b2 = setup(sim2, c2, 1, 2, 3, 4, 5);
        sim2.at(3000, () -> sim2.overlay = true);
        sim2.at(40000, () -> { kinds.add(String.valueOf(b2.autoPausedKind())); b2.stop("тест"); });
        int d0;
        b2.runSync(Bot.MERGE);
        eq("[field]", kinds.toString(), "автопауза «поле не распознаётся»");
        d0 = sim2.drags;
        check(d0 > 0, "до окна работа шла");
        check(sim2.sawStatus("поле не распознаётся"), "причина показана");
    }

    static void panelMask() {
        final MergeSim sim = new MergeSim(7, 7);
        sim.chain(1, 2, 3);
        sim.put(0, 0, 1).put(0, 1, 1);          // пара под панелью
        sim.put(6, 5, 1).put(6, 6, 1);          // пара вне панели
        double[] a = sim.cellCenter(0, 0), b0 = sim.cellCenter(0, 1);
        Cfg c = cfg();
        sim.panel = null;
        Bot b = setup(sim, c, 1, 2, 3);
        sim.panel = new int[]{(int) a[0] - 80, (int) a[1] - 80, (int) (b0[0] - a[0]) + 160, 160};
        b.runSync(Bot.MERGE);
        check(sim.board[0] == 1 && sim.board[1] == 1, "пара под панелью не тронута");
        check(sim.merged == 1, "вне панели соединили одну пару: " + sim.merged);
    }

    static void noFrames() {
        final MergeSim sim = randomBoard(61, 1, 2);
        Cfg c = cfg();
        c.set("guardResume", Boolean.FALSE);
        final Bot b = setup(sim, c, 1, 2, 3);
        sim.frameOk = false;
        final List<String> kinds = new ArrayList<>();
        sim.at(15000, () -> { kinds.add(String.valueOf(b.autoPausedKind())); b.stop("тест"); });
        b.runSync(Bot.MERGE);
        eq("[app]", kinds.toString(), "нет снимков — автопауза, а не слепая работа");
        eq(0, sim.drags, "ничего не нажато");
    }

    static void learnChain() {
        MergeSim sim = randomBoard(71, 1, 2);
        sim.chain(1, 2, 3, 4, 5);
        Cfg c = cfg();
        Bot b = setup(sim, c, 1, 2, 3, 4, 5);
        b.runSync(Bot.MERGE);
        Map<String, String> next = new HashMap<>();
        for (Merge.MItem it : Merge.load(c)) next.put(it.name, it.next == null ? "" : it.next);
        Map<String, String> names = new HashMap<>();
        for (Merge.MItem it : Merge.load(c)) names.put(it.id, it.name);
        eq("T2", names.get(next.get("T1")), "бот выучил: после «T1» получается «T2»");
        eq("T3", names.get(next.get("T2")), "бот выучил: после «T2» получается «T3»");
    }

    static void threadsAndStop() throws Exception {
        MergeSim sim = randomBoard(81, 1, 2, 3, 4);
        sim.queue.addAll(Arrays.asList(1, 1, 1, 2));
        sim.realDelayMs = 1;
        Cfg c = cfg();
        Bot b = setup(sim, c, 1, 2, 3, 4, 5);
        sim.realDelayMs = 1;
        b.start(Bot.MERGE);
        Thread.sleep(150);
        check(b.isRunning(), "работает");
        b.pause();
        Thread.sleep(80);
        int m1 = b.stats.merges;
        Thread.sleep(80);
        eq(m1, b.stats.merges, "на паузе соединений не прибавляется");
        b.resume();
        Thread.sleep(80);
        long t0 = System.currentTimeMillis();
        b.stop("тест");
        b.join(3000);
        check(!b.isRunning(), "остановлен");
        check(System.currentTimeMillis() - t0 < 2000, "остановка быстрая");
    }

    // ---------- категории, цепочки, варианты ----------
    static void categoriesApi() {
        Cfg c = cfg();
        Merge.MItem a = Merge.addItem(c, "A", Merge.MERGE, new int[Merge.N]);
        Merge.MItem b = Merge.addItem(c, "B", Merge.MERGE, new int[Merge.N]);
        Merge.MItem d = Merge.addItem(c, "D", Merge.SKIP, new int[Merge.N]);
        Merge.Cat c1 = Merge.addCat(c, "Первая"), c2 = Merge.addCat(c, "Вторая");
        eq(2, Merge.loadCats(c).size(), "категорий");
        Merge.setCat(c, b.id, c2.id);
        Merge.setCat(c, a.id, c1.id);
        List<Merge.MItem> view = Merge.sorted(Merge.load(c), Merge.loadCats(c));
        eq(a.id, view.get(0).id, "в категории «Первая» — A");
        eq(b.id, view.get(1).id, "затем «Вторая» — B");
        eq(d.id, view.get(2).id, "без категории — в конце");
        Merge.moveCat(c, c2.id, -1);
        view = Merge.sorted(Merge.load(c), Merge.loadCats(c));
        eq(b.id, view.get(0).id, "после сдвига категории B первым");
        // сдвиг предмета не выходит за пределы своей категории
        Merge.move(c, b.id, 1);
        eq(b.id, Merge.sorted(Merge.load(c), Merge.loadCats(c)).get(0).id, "предмет не перескочил в другую категорию");
        // флаг категории «не соединять»
        List<Merge.Cat> cats = Merge.loadCats(c);
        for (Merge.Cat k : cats) if (k.id.equals(c1.id)) k.merge = false;
        Merge.saveCats(c, cats);
        List<Merge.MItem> li = Merge.load(c);
        cats = Merge.loadCats(c);
        for (Merge.MItem it : li) {
            if (it.id.equals(a.id)) check(!Merge.canMerge(it, cats), "A в несоединяемой категории");
            if (it.id.equals(b.id)) check(Merge.canMerge(it, cats), "B соединяется");
            if (it.id.equals(d.id)) check(!Merge.canMerge(it, cats), "D помечен «не трогать»");
        }
        // удаление категории освобождает предметы
        Merge.removeCat(c, c1.id);
        for (Merge.MItem it : Merge.load(c)) check(it.cat == null || !it.cat.equals(c1.id), "предмет освобождён от удалённой категории");
        // сохранение в настройках
        Cfg c3 = cfg();
        c3.importJson(c.exportJson());
        eq(1, Merge.loadCats(c3).size(), "категории пережили экспорт/импорт");
        eq(b.id, Merge.load(c3).get(1).id.equals(b.id) ? b.id : "?", "предметы тоже");

        // цепочки вручную
        eq(Boolean.TRUE, Merge.setNext(c, a.id, b.id), "связь A → B");
        eq(Boolean.FALSE, Merge.setNext(c, b.id, a.id), "кольцо запрещено");
        eq(Boolean.FALSE, Merge.setNext(c, a.id, a.id), "связь на себя запрещена");
        eq(Boolean.TRUE, Merge.setNext(c, b.id, d.id), "связь B → D");
        List<List<Merge.MItem>> ch = Merge.chains(Merge.load(c));
        eq(1, ch.size(), "одна цепочка из трёх");
        eq(3, ch.get(0).size(), "в цепочке три предмета");
        eq(a.id, ch.get(0).get(0).id, "цепочка начинается с A");
        eq(2, Merge.chainLevels(Merge.load(c)).get(d.id), "уровень D — 2");
        Merge.setNext(c, a.id, null);
        eq(2, Merge.chains(Merge.load(c)).size(), "связь снята — цепочек две");
        Merge.remove(c, b.id);
        for (Merge.MItem it : Merge.load(c)) check(!b.id.equals(it.next), "ссылки на удалённый предмет убраны");
    }

    static void categoryPriorityRun() {
        // предмет 1 стоит в списке выше, но его категория ниже: сначала соединяется предмет 11
        MergeSim sim = new MergeSim(7, 7);
        sim.chain(1, 2, 3).chain(11, 12);
        sim.put(0, 0, 1).put(0, 6, 1).put(6, 0, 11).put(6, 6, 11);
        Cfg c = cfg();
        Bot b = bot(sim, c);
        Map<Integer, String> ids = teach(sim, b, c, null, 1, 2, 3, 11, 12);
        Merge.Cat top = Merge.addCat(c, "Сначала"), low = Merge.addCat(c, "Потом");
        Merge.setCat(c, ids.get(1), low.id);
        Merge.setCat(c, ids.get(11), top.id);
        c.set("mIdleStop", Double.valueOf(1));
        b.runSync(Bot.MERGE);
        eq(11, sim.mergedTypes.get(0), "категория «Сначала» соединяется первой");
        eq(2, sim.merged, "соединены обе пары");

        // категория «не соединять»: её предметы бот не трогает
        MergeSim s2 = new MergeSim(7, 7);
        s2.chain(1, 2, 3).chain(11, 12);
        s2.put(0, 0, 1).put(0, 6, 1).put(6, 0, 11).put(6, 6, 11);
        Cfg c2 = cfg();
        Bot b2 = bot(s2, c2);
        Map<Integer, String> i2 = teach(s2, b2, c2, null, 1, 2, 3, 11, 12);
        Merge.Cat freeze = Merge.addCat(c2, "Копим");
        List<Merge.Cat> cats = Merge.loadCats(c2);
        cats.get(0).merge = false;
        Merge.saveCats(c2, cats);
        Merge.setCat(c2, i2.get(1), freeze.id);
        c2.set("mIdleStop", Double.valueOf(1));
        b2.runSync(Bot.MERGE);
        eq(0, s2.mergedByType.containsKey(1) ? s2.mergedByType.get(1) : 0, "предметы из несоединяемой категории не тронуты");
        eq(1, s2.merged, "соединена только пара из обычной категории");

        // если соединять нечего из-за категорий — запуск с понятным сообщением
        Cfg c3 = cfg();
        Bot b3 = bot(s2, c3);
        teach(s2, b3, c3, null, 1, 2);
        List<Merge.Cat> only = new ArrayList<>();
        Merge.Cat z = Merge.addCat(c3, "Все");
        only = Merge.loadCats(c3);
        only.get(0).merge = false;
        Merge.saveCats(c3, only);
        for (Merge.MItem it : Merge.load(c3)) Merge.setCat(c3, it.id, z.id);
        check(b3.merge.problem() != null && b3.merge.problem().contains("Нет предметов"), "все категории выключены: " + b3.merge.problem());
        check(b3.merge.problem(true) == null, "для упорядочивания этого не требуется");
    }

    static void variantsOfItem() {
        // «Один предмет — несколько видов»: второй вид добавляется образцом, и бот перестаёт считать его неизвестным
        MergeSim sim = new MergeSim(7, 7);
        sim.chain(1, 2, 3).chain(101, 2);
        sim.put(0, 0, 1).put(0, 1, 101).put(0, 2, 2);
        Cfg c = cfg();
        Bot b = bot(sim, c);
        Map<Integer, String> ids = teach(sim, b, c, null, 1, 2, 3);
        int unknown = b.merge.collect(sim.frame()).size();
        check(unknown >= 1, "вид 101 пока неизвестен: " + unknown);
        List<Merge.Cand> cs = b.merge.collect(sim.frame());
        Merge.Cand k101 = null;
        for (Merge.Cand k : cs) if (sim.board[k.row * sim.cols + k.col] == 101) k101 = k;
        check(k101 != null, "вид 101 найден среди неопознанных");
        check(Merge.addSample(c, ids.get(1), k101.sig), "образец добавлен к предмету");
        eq(0, b.merge.collect(sim.frame()).size(), "после добавления варианта неопознанных нет");
        int n = 0;
        for (Merge.MItem it : Merge.load(c)) if (it.id.equals(ids.get(1))) n = it.sigs.size();
        check(n >= 2, "у предмета несколько образцов: " + n);
        check(Merge.removeSample(c, ids.get(1), n - 1), "вариант удалён");
        eq(false, Merge.removeSample(c, ids.get(1), 5), "несуществующий вариант");
        for (Merge.MItem it : Merge.load(c)) {
            if (it.id.equals(ids.get(1))) eq(n - 1, it.sigs.size(), "образцов стало меньше");
            if (it.id.equals(ids.get(1)) && it.sigs.size() == 1) eq(false, Merge.removeSample(c, it.id, 0), "последний образец не удаляется");
        }
    }

    // ---------- упорядочивание ----------
    private static List<Integer> occupied(MergeSim sim) {
        List<Integer> l = new ArrayList<>();
        for (int t : sim.board) if (t != 0) l.add(t);
        return l;
    }

    static void sortField() {
        MergeSim sim = new MergeSim(7, 7);
        sim.chain(1, 2, 3);
        sim.fill(21, 0.25, 1, 2, 3, 11);
        int[] before = new int[]{sim.count(1), sim.count(2), sim.count(3), sim.count(11)};
        Cfg c = cfg();
        Bot b = bot(sim, c);
        Set<Integer> skip = new HashSet<>();
        skip.add(11);
        Map<Integer, String> ids = teach(sim, b, c, skip, 1, 2, 3, 11);
        Merge.setNext(c, ids.get(1), ids.get(2));
        Merge.setNext(c, ids.get(2), ids.get(3));
        c.set("mIdleStop", Double.valueOf(1));
        b.runSync(Bot.SORT);
        check(b.lastEnd().contains("упорядочено"), "причина остановки: " + b.lastEnd());
        eq(0, sim.merged, "при упорядочивании ничего не соединилось");
        eq(before[0], sim.count(1), "предметов вида 1 столько же");
        eq(before[3], sim.count(11), "предметов вида 11 столько же");
        // «не трогать» — первыми, дальше старшие уровни цепочки раньше младших
        List<Integer> seq = occupied(sim), want = new ArrayList<>();
        for (int i = 0; i < before[3]; i++) want.add(11);
        for (int i = 0; i < before[2]; i++) want.add(3);
        for (int i = 0; i < before[1]; i++) want.add(2);
        for (int i = 0; i < before[0]; i++) want.add(1);
        eq(want.toString(), seq.toString(), "порядок предметов на поле");
        check(sim.wrongDrops > 0 && sim.wrongDrops <= 300, "перестановок: " + sim.wrongDrops);
        check(b.stats.swaps > 0, "счётчик перестановок: " + b.stats.swaps);

        // уже упорядоченное поле: ничего не делается
        int drags = sim.drags;
        Bot b2 = bot(sim, c);
        b2.runSync(Bot.SORT);
        eq(drags, sim.drags, "на упорядоченном поле жестов нет");
        check(b2.lastEnd().contains("упорядочено"), "сразу готово: " + b2.lastEnd());
    }

    static void sortByCategories() {
        MergeSim sim = new MergeSim(6, 6);
        sim.chain(1, 2).chain(5, 6);
        sim.fill(8, 0.3, 1, 2, 5, 6);
        int n1 = sim.count(1), n2 = sim.count(2), n5 = sim.count(5), n6 = sim.count(6);
        Cfg c = cfg();
        Bot b = bot(sim, c);
        Map<Integer, String> ids = teach(sim, b, c, null, 1, 2, 5, 6);
        Merge.setNext(c, ids.get(1), ids.get(2));
        Merge.setNext(c, ids.get(5), ids.get(6));
        Merge.Cat a = Merge.addCat(c, "Первые"), z = Merge.addCat(c, "Вторые");
        Merge.setCat(c, ids.get(5), a.id);
        Merge.setCat(c, ids.get(6), a.id);
        Merge.setCat(c, ids.get(1), z.id);
        Merge.setCat(c, ids.get(2), z.id);
        c.set("mStrategy", "low");
        b.runSync(Bot.SORT);
        List<Integer> seq = occupied(sim), want = new ArrayList<>();
        for (int i = 0; i < n5; i++) want.add(5);
        for (int i = 0; i < n6; i++) want.add(6);
        for (int i = 0; i < n1; i++) want.add(1);
        for (int i = 0; i < n2; i++) want.add(2);
        eq(want.toString(), seq.toString(), "категории по порядку, внутри — младшие первыми");
    }

    static void sortLostGestures() {
        MergeSim sim = new MergeSim(7, 7);
        sim.fill(33, 0.2, 1, 2, 3);
        sim.dropProb = 0.3;
        Cfg c = cfg();
        Bot b = bot(sim, c);
        teach(sim, b, c, null, 1, 2, 3);
        b.runSync(Bot.SORT);
        List<Integer> seq = occupied(sim);
        boolean ordered = true;
        for (int i = 0; i + 1 < seq.size(); i++) if (seq.get(i) > seq.get(i + 1)) ordered = false;
        check(ordered || b.lastEnd().contains("перестановки не проходят"), "порядок или внятная остановка: " + b.lastEnd());
        check(sim.lostDrops > 0, "часть жестов терялась: " + sim.lostDrops);
    }

    // ---------- награды ----------
    static void rewardWindows() {
        for (int kind = 1; kind <= 2; kind++) {
            final int k = kind;
            final MergeSim sim = randomBoard(61, 1, 2, 3);
            sim.at(4000, () -> sim.reward = k);
            Cfg c = cfg();
            Bot b = setup(sim, c, 1, 2, 3, 4, 5);
            b.runSync(Bot.MERGE);
            eq(1, sim.rewardTaps, (k == 1 ? "кнопка «Забрать»" : "крестик") + " нажаты ровно один раз");
            eq(0, sim.reward, "окно награды закрыто");
            eq(0, sim.pairsLeft(), "после окна работа дошла до конца");
        }

        // награда не закрывает поле: ловится периодической проверкой, а не потерей поля
        final MergeSim s2 = randomBoard(62, 1, 2, 3);
        s2.rewardCover = false;
        s2.at(4000, () -> s2.reward = 1);
        Cfg c2 = cfg();
        c2.set("mWinEvery", Double.valueOf(3));
        Bot b2 = setup(s2, c2, 1, 2, 3, 4, 5);
        b2.runSync(Bot.MERGE);
        check(s2.rewardTaps >= 1 && s2.reward == 0, "награда без перекрытия поля закрыта: нажатий " + s2.rewardTaps);

        // кнопка, которая не закрывается: после нескольких нажатий — пауза, а не бесконечные клики
        final MergeSim s3 = randomBoard(63, 1, 2, 3);
        s3.rewardSticky = true;
        s3.at(3000, () -> s3.reward = 1);
        final List<String> kinds = new ArrayList<>();
        Cfg c3 = cfg();
        c3.set("guardResume", Boolean.FALSE);
        final Bot b3 = setup(s3, c3, 1, 2, 3, 4, 5);
        s3.at(60000, () -> { kinds.add(String.valueOf(b3.autoPausedKind())); b3.stop("тест"); });
        b3.runSync(Bot.MERGE);
        eq("[reward]", kinds.toString(), "автопауза «награда не закрывается»");
        eq(4, s3.rewardTaps, "нажатий до паузы (пятое подряд на том же месте — уже пауза)");

        // жёлтая кнопка с надписью про покупку не нажимается
        final MergeSim s4 = randomBoard(64, 1, 2, 3);
        s4.rewardLabel = "Купить за 99 ⭐";
        s4.at(3000, () -> s4.reward = 1);
        final List<String> k4 = new ArrayList<>();
        Cfg c4 = cfg();
        c4.set("guardResume", Boolean.FALSE);
        final Bot b4 = setup(s4, c4, 1, 2, 3, 4, 5);
        s4.at(40000, () -> { k4.add(String.valueOf(b4.autoPausedKind())); b4.stop("тест"); });
        b4.runSync(Bot.MERGE);
        eq(0, s4.rewardTaps, "кнопку покупки не нажимали");
        eq("[field]", k4.toString(), "вместо этого — автопауза");

        // автозакрытие можно выключить
        final MergeSim s5 = randomBoard(65, 1, 2, 3);
        s5.at(3000, () -> s5.reward = 1);
        final List<String> k5 = new ArrayList<>();
        Cfg c5 = cfg();
        c5.set("guardResume", Boolean.FALSE);
        c5.set("mRewardAuto", Boolean.FALSE);
        final Bot b5 = setup(s5, c5, 1, 2, 3, 4, 5);
        s5.at(40000, () -> { k5.add(String.valueOf(b5.autoPausedKind())); b5.stop("тест"); });
        b5.runSync(Bot.MERGE);
        eq(0, s5.rewardTaps, "при выключенном автозакрытии награда не нажимается");
    }

    // ---------- способ перетаскивания ----------
    static void dragModes() {
        // по умолчанию — простая линия, без удержания
        MergeSim sim = randomBoard(71, 1, 2, 3);
        Cfg c = cfg();
        Bot b = setup(sim, c, 1, 2, 3, 4, 5);
        b.runSync(Bot.MERGE);
        eq(0, sim.holdDrags, "по умолчанию жесты без удержания");
        eq(0, sim.pairsLeft(), "поле доведено до конца");
        eq(0, b.merge.rtHold(), "рабочее удержание — 0");

        // игра принимает жест только с удержанием: «auto» сам переключается и запоминает
        MergeSim s2 = randomBoard(72, 1, 2, 3);
        s2.needHold = true;
        Cfg c2 = cfg();
        Bot b2 = setup(s2, c2, 1, 2, 3, 4, 5);
        b2.runSync(Bot.MERGE);
        check(s2.ignoredDrags >= 5 && s2.ignoredDrags < 40, "до переключения — несколько неудач: " + s2.ignoredDrags);
        check(s2.holdDrags > 0, "после неудач бот попробовал удержание");
        eq(0, s2.pairsLeft(), "с удержанием поле доведено до конца");
        eq("hold", c2.s("mDragAuto"), "сработавший способ запомнен");
        // следующий запуск сразу с удержанием — без неудач
        MergeSim s2b = randomBoard(73, 1, 2, 3);
        s2b.needHold = true;
        Cfg c2b = cfg();
        c2b.set("mDragAuto", "hold");
        Bot b2b = setup(s2b, c2b, 1, 2, 3, 4, 5);
        b2b.runSync(Bot.MERGE);
        eq(0, s2b.ignoredDrags, "запомненный способ работает сразу");
        eq(0, s2b.pairsLeft(), "поле доведено до конца");

        // только линия: «auto» остаётся на линии и ничего не переключает
        MergeSim s3 = randomBoard(74, 1, 2, 3);
        s3.noHold = true;
        Cfg c3 = cfg();
        Bot b3 = setup(s3, c3, 1, 2, 3, 4, 5);
        b3.runSync(Bot.MERGE);
        eq(0, s3.ignoredDrags, "линия принята с первого раза");
        eq(0, s3.pairsLeft(), "поле доведено до конца");

        // фиксированный способ не меняется сам
        MergeSim s4 = randomBoard(75, 1, 2, 3);
        s4.needHold = true;
        Cfg c4 = cfg();
        c4.set("mDragMode", "line");
        Bot b4 = setup(s4, c4, 1, 2, 3, 4, 5);
        b4.runSync(Bot.MERGE);
        eq(0, s4.holdDrags, "в режиме «только линия» удержания нет");
        eq(0, s4.merged, "а значит, и соединений");

        // не работает ничего: понятная пауза, а не бесконечные попытки
        final MergeSim s5 = randomBoard(76, 1, 2, 3);
        s5.needHold = true;
        s5.noHold = true;
        final List<String> kinds = new ArrayList<>();
        Cfg c5 = cfg();
        c5.set("guardResume", Boolean.FALSE);
        final Bot b5 = setup(s5, c5, 1, 2, 3, 4, 5);
        s5.at(600000, () -> { kinds.add(String.valueOf(b5.autoPausedKind())); b5.stop("тест"); });
        b5.runSync(Bot.MERGE);
        eq("[drag]", kinds.toString(), "автопауза «жесты не срабатывают»");
        check(s5.holdDrags > 0 && s5.ignoredDrags >= 15, "перепробованы оба способа: " + s5.ignoredDrags);
    }

    /** Свой допуск предмета: строгий предмет не «забирает» чужие ячейки, а слабый узнаётся там, где общий допуск не пускает. */
    static void itemTolerance() {
        Cfg c = cfg();
        Merge.MItem a = Merge.addNamed(c, "Яйцо", 1, flat(100));
        Merge.MItem b = Merge.addNamed(c, "Яйцо золотое", 1, flat(130));
        double glob = 16;
        double[] d = new double[1];
        // общий допуск: образец 110 ближе к «Яйцо» (10) — узнан
        Merge.MItem r = Merge.nearest(Merge.load(c), flat(110), d, glob);
        eq(a.id, r.id, "общий допуск: узнан ближайший");
        check(d[0] <= 16, "разность в допуске: " + d[0]);
        // у «Яйцо» допуск 6 — 110 уже не его; «Яйцо золотое» далеко (20 > 16) — не узнан никем
        a.tol = 6;
        java.util.List<Merge.MItem> items = Merge.load(c);
        for (Merge.MItem it : items) if (it.id.equals(a.id)) it.tol = 6;
        r = Merge.nearest(items, flat(110), d, glob);
        check(d[0] > Merge.tolOf(r, glob), "строгий допуск: 110 не узнан (разность " + d[0] + ", допуск " + Merge.tolOf(r, glob) + ")");
        // но 105 всё ещё «Яйцо»
        r = Merge.nearest(items, flat(105), d, glob);
        eq(a.id, r.id, "строгий допуск: 105 по-прежнему «Яйцо»");
        check(d[0] <= Merge.tolOf(r, glob), "105 в допуске");
        // 120: «Яйцо» не пускает (20 > 6), «Яйцо золотое» (10) — пускает: узнан именно он, а не ближайший в целом
        r = Merge.nearest(items, flat(122), d, glob);
        eq(b.id, r.id, "строгий сосед не мешает: 122 — «золотое»");
        // слабый допуск расширяет только свой предмет
        for (Merge.MItem it : items) if (it.id.equals(b.id)) it.tol = 40;
        r = Merge.nearest(items, flat(160), d, glob);
        eq(b.id, r.id, "широкий допуск: 160 узнан как «золотое» (разность 30)");
        // сохраняется и читается обратно; 0 — общий и в файл не пишется
        Merge.save(c, items);
        eq(6, byId(c, a.id).tol, "допуск сохранён");
        eq(40, byId(c, b.id).tol, "допуск сохранён (2)");
        java.util.List<Merge.MItem> l2 = Merge.load(c);
        for (Merge.MItem it : l2) it.tol = 0;
        Merge.save(c, l2);
        eq(0, byId(c, a.id).tol, "сброс на общий");
    }

    /** Слитый переключатель окон: старое «mWinCheck: false» даёт интервал 0; убранный режим «Турнир» превращается в мердж со сдачей. */
    static void settingsMigration() {
        final String raw = "{\"mWinCheck\": false, \"mWinEvery\": 8, \"mode\": \"tour\"}";
        Cfg c = new Cfg(new Cfg.Store() {
            @Override public String load() { return raw; }
            @Override public void save(String json) { }
        });
        eq(0.0, c.d("mWinEvery"), "выключенная проверка окон → интервал 0");
        eq("merge", c.s("mode"), "убранный режим «Турнир» → мердж");
        check(c.b("mTourAlso"), "и сдача заказов включена");
        check(!c.has("mWinCheck"), "старого ключа больше нет");
        Cfg d = cfg();
        eq(8.0, d.d("mWinEvery"), "по умолчанию окна проверяются раз в 8 с");
        d.importJson("{\"mWinCheck\": false}");
        eq(0.0, d.d("mWinEvery"), "импорт старого файла с выключенной проверкой");
        d.importJson("{\"mWinCheck\": true, \"mWinEvery\": 5}");
        eq(5.0, d.d("mWinEvery"), "импорт старого файла с включённой проверкой");
    }

    /** «Подождите, завершаем объединения»: соединения не принимаются — бот ждёт паузу, не считает это неудачей и не замедляется. */
    static void gameBusyBanner() {
        // 1. плашка висит 8 секунд: пауза, потом всё доводится до конца без блокировок предметов
        MergeSim sim = randomBoard(131, 1, 2, 3);
        sim.busyUntil = sim.now() + 8000;
        Cfg c = cfg();
        Bot b = setup(sim, c, 1, 2, 3, 4, 5);
        b.runSync(Bot.MERGE);
        eq(0, sim.pairsLeft(), "после плашки поле доведено до конца");
        check(sim.busyRejected > 0, "соединения действительно отклонялись: " + sim.busyRejected);
        check(sim.busyRejected <= 40, "бот не долбил игру, а ждал: отклонено жестов " + sim.busyRejected);
        // эталон: то же поле без плашки (неудачи бывают и так — предмет последнего уровня не соединяется)
        MergeSim base = randomBoard(131, 1, 2, 3);
        Bot bb = setup(base, cfg(), 1, 2, 3, 4, 5);
        bb.runSync(Bot.MERGE);
        eq(bb.stats.mergeFails, b.stats.mergeFails, "плашка не добавила неудач соединений");
        check(sim.logs.stream().anyMatch(x -> x.contains("игра завершает объединения")), "в журнале есть причина паузы");

        // 2. пауза выключена (0): как раньше — неудачи считаются
        MergeSim s2 = randomBoard(131, 1, 2, 3);
        s2.busyUntil = s2.now() + 8000;
        Cfg c2 = cfg();
        c2.set("mBusyPause", Double.valueOf(0));
        Bot b2 = setup(s2, c2, 1, 2, 3, 4, 5);
        b2.runSync(Bot.MERGE);
        check(b2.stats.mergeFails > bb.stats.mergeFails, "без паузы плашка даёт лишние неудачи: " + b2.stats.mergeFails + " против " + bb.stats.mergeFails);
        check(s2.logs.stream().noneMatch(x -> x.contains("игра завершает объединения")), "паузы нет");

        // 3. плашка не уходит: понятная автопауза, а не вечное ожидание
        final MergeSim s3 = randomBoard(132, 1, 2, 3);
        s3.busyUntil = Long.MAX_VALUE;
        final List<String> kinds = new ArrayList<>();
        Cfg c3 = cfg();
        c3.set("guardResume", Boolean.FALSE);
        final Bot b3 = setup(s3, c3, 1, 2, 3, 4, 5);
        s3.at(600000, () -> { kinds.add(String.valueOf(b3.autoPausedKind())); b3.stop("тест"); });
        b3.runSync(Bot.MERGE);
        eq("[busy]", kinds.toString(), "автопауза «игра долго завершает объединения»");
    }
}
