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
        eq(0, sim.pairsLeft(), "несмотря на потерянные жесты все пары соединены");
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
}
