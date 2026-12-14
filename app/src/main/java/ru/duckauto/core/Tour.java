package ru.duckauto.core;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import ru.duckauto.core.Types.Item;
import ru.duckauto.core.Types.Size;
import ru.duckauto.core.Types.Zone;

/**
 * Турнир. Над полем мерджа идёт полоса заказов: у стойки стоят утки-покупатели, на поле подсвечивается нужный предмет
 * (зелёная рамка с галочкой), а под уткой появляется кнопка «СДАТЬ». Нажатие забирает предмет с поля, и счёт у кубка
 * растёт («5/30», «10/30»…): за обычного покупателя +5, за покупателя с «x2» +10. Потом приходит следующий покупатель.
 * Бот находит кнопку по тексту, ждёт, пока она встанет на место (она выезжает с края экрана), нажимает и проверяет
 * по счёту или по исчезновению кнопки, что сдача прошла. Нет подходящего предмета — кнопки нет, бот просто ждёт.
 */
public final class Tour {
    static final String BTN = "^СДАТЬ[.!]?$";
    private static final String PROGRESS = "^(\\d{1,5})\\s*/\\s*(\\d{1,5})$";
    private static final Pattern PROGRESS_RE = Pattern.compile(PROGRESS);
    private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;

    /** Что сейчас видно на полосе заказов. */
    public static final class View {
        public Item btn;                 // кнопка «СДАТЬ» (самая левая из видимых на экране)
        public int pts = -1, goal = -1;  // «5/30»; −1 — счёт не прочитан
        public final List<Item> all = new ArrayList<>();   // всё, что нашли в области (для проверки «что видит бот»)
    }

    private final Bot bot;
    private final Device dev;
    private final Cfg cfg;

    private volatile int pts = -1, goal = -1;
    private int fails;
    private long blockUntil, nextPoll, lastOk, startAt;
    private String btnRe;
    private Pattern btnPat, anyPat;

    Tour(Bot bot) {
        this.bot = bot;
        this.dev = bot.dev;
        this.cfg = bot.cfg;
    }

    void reset() {
        pts = -1;
        goal = -1;
        fails = 0;
        blockUntil = 0;
        nextPoll = 0;
        startAt = dev.now();
        lastOk = startAt;
    }

    /** Очки на счётчике у кубка по последнему чтению; −1 — не читалось. */
    public int points() { return pts; }

    // ---------- чтение полосы ----------
    private Zone zonePx() {
        Zone z = cfg.zone("mTourZone");
        if (z == null) z = new Zone(0.0, 0.10, 1.0, 0.31);
        Size s = dev.size();
        return new Zone(z.x1 * s.w, z.y1 * s.h, z.x2 * s.w, z.y2 * s.h);
    }

    private void patterns() {
        String re = cfg.s("mTourBtn");
        if (re == null || re.length() == 0) re = BTN;
        if (re.equals(btnRe) && btnPat != null) return;
        try {
            btnPat = Pattern.compile(re, FLAGS);
        } catch (PatternSyntaxException e) {
            dev.log("tour", "неверное выражение кнопки «" + re + "»: " + e.getDescription());
            btnPat = Pattern.compile(BTN, FLAGS);
            re = BTN;
        }
        btnRe = re;
        anyPat = Pattern.compile("(?:" + btnPat.pattern() + ")|(?:" + PROGRESS + ")", FLAGS);
    }

    /** Читает полосу заказов: кнопку «СДАТЬ» и счёт. Кнопки вне экрана (спрятанные за краем) не считаются. */
    public View read() {
        patterns();
        View v = new View();
        Size sz = dev.size();
        List<Item> its = dev.scan(anyPat, 40, zonePx(), cfg.b("readGameOnly"));
        if (its == null) return v;
        for (Item it : its) {
            v.all.add(it);
            if (btnPat.matcher(it.t.trim()).find()) {
                if (it.cx < sz.w * 0.03 || it.cx > sz.w * 0.97) continue;   // ещё выезжает из-за края экрана
                if (v.btn == null || it.cx < v.btn.cx) v.btn = it;
            }
        }
        Item best = null;
        java.util.regex.Matcher bm = null;
        for (Item it : its) {
            java.util.regex.Matcher m = PROGRESS_RE.matcher(it.t.trim());
            if (!m.find()) continue;
            if (best == null || it.cx < best.cx) { best = it; bm = m; }
        }
        if (bm != null) {
            try {
                v.pts = Integer.parseInt(bm.group(1));
                v.goal = Integer.parseInt(bm.group(2));
            } catch (NumberFormatException e) { v.pts = -1; v.goal = -1; }
        }
        return v;
    }

    private void note(View v) {
        if (v.pts >= 0) { pts = v.pts; goal = v.goal; }
    }

    // ---------- сдача ----------
    /**
     * Одна проверка полосы: если есть кнопка «СДАТЬ» — нажимает и проверяет результат. true — нажимали (экран изменился).
     * throttle — не чаще раза в «mTourPoll» мс (когда проверка встроена в цикл мерджа).
     */
    boolean step(boolean throttle) {
        long now = dev.now();
        if (now < blockUntil) return false;
        if (throttle && now < nextPoll) return false;
        nextPoll = now + Math.max(150, cfg.l("mTourPoll"));
        View v = read();
        note(v);
        if (v.btn == null) return false;

        // кнопка выезжает с края и подпрыгивает — нажимаем, когда она встала на место
        bot.sleep(250);
        View w = read();
        note(w);
        if (w.btn == null || Math.hypot(w.btn.cx - v.btn.cx, w.btn.cy - v.btn.cy) > 12) {
            nextPoll = dev.now() + 150;
            return false;
        }

        int before = w.pts;
        dev.tap((int) Math.round(w.btn.cx), (int) Math.round(w.btn.cy), 60);
        long t0 = dev.now(), wait = Math.max(800, cfg.l("mTourWait"));
        int gone = 0;
        boolean ok = false;
        String how = null;
        while (bot.isRunning() && dev.now() - t0 < wait) {
            bot.sleep(250);
            View c = read();
            note(c);
            if (c.pts >= 0 && before >= 0 && c.pts > before) { ok = true; how = "счёт " + before + " → " + c.pts; break; }
            if (c.btn == null) gone++; else gone = 0;
        }
        if (!ok && gone >= 2) { ok = true; how = "кнопка ушла"; }

        if (ok) {
            fails = 0;
            lastOk = dev.now();
            bot.stats.delivered++;
            dev.log("tour", "сдал заказ №" + bot.stats.delivered + " (" + how + ")");
            bot.say("🏆 Сдал заказ №" + bot.stats.delivered + (pts >= 0 ? " · очки: " + pts + (goal > 0 ? "/" + goal : "") : "") + bot.stopSummary());
            return true;
        }
        fails++;
        dev.log("tour", "«СДАТЬ» не сработала (попытка " + fails + ")");
        if (fails >= 2) {
            fails = 0;
            blockUntil = dev.now() + Math.max(1000, cfg.l("mTourRetry"));
            bot.say("🏆 «СДАТЬ» не срабатывает — подожду и попробую снова" + bot.stopSummary());
        }
        return true;
    }

    /** Условия остановки по очкам и по числу сдач; null — продолжать. */
    String stopWhy() {
        int g = cfg.i("mTourStop");
        if (g > 0 && pts >= g) return "набрано очков: " + pts + " (цель " + g + ")";
        int m = cfg.i("mTourMax");
        if (m > 0 && bot.stats.delivered >= m) return "сдано заказов: " + bot.stats.delivered;
        return null;
    }

    // ---------- режим «Турнир» без мерджа ----------
    private long nextWin;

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
            dev.log("tour", "проверка окон: " + e);
        }
        return false;
    }

    /** Режим «Турнир»: только сдаёт заказы. Поле и снимки экрана не нужны — всё по тексту. */
    public void body() {
        reset();
        bot.say("🏆 Турнир: запуск…" + bot.stopSummary());
        bot.sleep(300);
        while (bot.isRunning()) {
            if (!bot.waitIfPaused()) break;
            if (bot.guardCheck(1500)) continue;
            String why = stopWhy();
            if (why != null) { bot.autoStop(why); break; }
            if (cfg.b("mWinCheck") && dev.now() >= nextWin) {
                nextWin = dev.now() + (long) (Math.max(2, cfg.d("mWinEvery")) * 1000);
                if (windowsClosed()) continue;
            }
            if (step(false)) continue;
            double idleMin = cfg.d("mTourIdle");
            if (idleMin > 0 && dev.now() - lastOk >= idleMin * 60000) {
                bot.autoStop("заказов нет уже " + Bot.trim(idleMin) + " мин.");
                break;
            }
            bot.say("🏆 Жду заказ… сдано: " + bot.stats.delivered + (pts >= 0 ? " · очки: " + pts + (goal > 0 ? "/" + goal : "") : "") + bot.stopSummary());
            bot.sleepChecked(Math.max(150, cfg.l("mTourPoll")));
        }
    }

    // ---------- «что видит бот» ----------
    /** Текст проверки для настройки: что найдено в области заказов и что бот собирается сделать. */
    public String describe() {
        patterns();
        StringBuilder b = new StringBuilder("🏆 Полоса заказов\n");
        Zone z = zonePx();
        Size s = dev.size();
        b.append("Область: ").append(Math.round(z.x1 / s.w * 100)).append("–").append(Math.round(z.x2 / s.w * 100)).append("% × ")
            .append(Math.round(z.y1 / s.h * 100)).append("–").append(Math.round(z.y2 / s.h * 100)).append("% экрана\n");
        List<Item> everything = dev.scan(Pattern.compile(".+", Pattern.DOTALL), 60, z, cfg.b("readGameOnly"));
        if (everything == null || everything.isEmpty()) {
            b.append("\nВ области нет ни одной надписи. Либо открыт не экран мерджа, либо игра не отдаёт текст этой полосы боту, ")
                .append("либо область лежит не там (Настройки → Турнир → «Область заказов»).\n");
        } else {
            b.append("\nНадписи в области (").append(everything.size()).append("):\n");
            for (Item it : everything) {
                b.append("• ").append(it.t).append("  @").append(Math.round(it.cx / s.w * 100)).append("%,")
                    .append(Math.round(it.cy / s.h * 100)).append("%\n");
            }
        }
        View v = read();
        b.append("\nКнопка «СДАТЬ»: ");
        if (v.btn != null) b.append("найдена (").append(Math.round(v.btn.cx / s.w * 100)).append("%, ").append(Math.round(v.btn.cy / s.h * 100)).append("%) — бот нажмёт её.");
        else b.append("не найдена (нет подходящего предмета или текст кнопки не виден боту).");
        b.append("\nСчёт: ");
        if (v.pts >= 0) b.append(v.pts).append("/").append(v.goal);
        else b.append("не прочитан (проверка по счёту не работает, бот ориентируется на исчезновение кнопки).");
        return b.toString();
    }
}
