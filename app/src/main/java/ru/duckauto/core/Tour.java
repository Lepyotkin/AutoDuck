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
    /** Счёт у кубка: «5/30» — и с подписью перед числом («очки 5/30»). */
    private static final Pattern PROGRESS_RE = Pattern.compile("(?:^|\\s)(\\d{1,5})\\s*/\\s*(\\d{1,5})$");
    private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    private static final Pattern ANY = Pattern.compile(".+", Pattern.DOTALL);
    private static final Pattern LATIN_WORD = Pattern.compile("^[A-Za-z][A-Za-z0-9_.\\-]*$");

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
    private volatile boolean btnVisible;
    private int fails;
    private long blockUntil, nextPoll, lastOk, lastBtn, startAt;
    private String btnRe;
    private Pattern btnPat;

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
        lastBtn = startAt;
        btnVisible = false;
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
    }

    /**
     * Игра подписывает элементы по-английски перед самим текстом: «button СДАТЬ», «clan logo СТАЯ», «cup icon».
     * Отбрасываем такие слова в начале (последнее слово остаётся), чтобы кнопка находилась и по голому «СДАТЬ».
     */
    static String bare(String t) {
        String s = t == null ? "" : t.trim();
        for (int guard = 0; guard < 4; guard++) {
            int sp = -1;
            for (int i = 0; i < s.length(); i++) if (Character.isWhitespace(s.charAt(i))) { sp = i; break; }
            if (sp <= 0 || !LATIN_WORD.matcher(s.substring(0, sp)).matches()) break;
            String rest = s.substring(sp).trim();
            if (rest.length() == 0) break;
            s = rest;
        }
        return s;
    }

    /** Подходит ли надпись под кнопку сдачи: целиком или без английской подписи в начале. */
    private boolean isBtn(String t) {
        String raw = t.trim();
        return btnPat.matcher(raw).find() || btnPat.matcher(bare(raw)).find();
    }

    /** Счёт «5/30» в надписи (целиком или после подписи); null — это не счёт. */
    private static java.util.regex.Matcher progress(String t) {
        java.util.regex.Matcher m = PROGRESS_RE.matcher(t.trim());
        return m.find() ? m : null;
    }

    /** Читает полосу заказов: кнопку «СДАТЬ» и счёт. Кнопки вне экрана (спрятанные за краем) не считаются. */
    public View read() {
        patterns();
        View v = new View();
        Size sz = dev.size();
        List<Item> its = dev.scan(ANY, 60, zonePx(), cfg.b("readGameOnly"));
        if (its == null) return v;
        Item best = null;
        java.util.regex.Matcher bm = null;
        for (Item it : its) {
            if (isBtn(it.t)) {
                v.all.add(it);
                if (it.cx < sz.w * 0.03 || it.cx > sz.w * 0.97) continue;   // ещё выезжает из-за края экрана
                if (v.btn == null || it.cx < v.btn.cx) v.btn = it;
                continue;
            }
            java.util.regex.Matcher m = progress(it.t);
            if (m == null) continue;
            v.all.add(it);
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
     * Видна ли кнопка «СДАТЬ» (по последнему опросу; опрос не чаще «mTourPoll»). Нужна циклу мерджа: пока кнопка есть,
     * новые соединения не начинаются — иначе сдаваемый предмет может уйти в соединение, а сдача ждать бесконечно.
     */
    boolean offer() {
        long now = dev.now();
        if (now < blockUntil) return false;
        if (now >= nextPoll) {
            nextPoll = now + Math.max(150, cfg.l("mTourPoll"));
            View v = read();
            note(v);
            btnVisible = v.btn != null;
            if (btnVisible) lastBtn = now;
        }
        return btnVisible;
    }

    /**
     * Подбор предметов под заказ: 0 — не нужен (кнопка есть или заказ ждёт недолго, или подбор выключен);
     * 1 — заказ ждёт, кнопки нет: соединяем так, чтобы появились недостающие предметы;
     * 2 — ждёт слишком долго: подходящего соединения нет, можно соединять что угодно.
     */
    int huntLevel() {
        if (!cfg.b("mTourHunt")) return 0;
        long idle = dev.now() - lastBtn;
        if (idle < (long) (Math.max(0, cfg.d("mTourHuntAfter")) * 1000)) return 0;
        double all = cfg.d("mTourHuntAll");
        return all > 0 && idle >= (long) (all * 1000) ? 2 : 1;
    }

    /** Сколько секунд заказ ждёт без кнопки (для статуса). */
    long waitedSec() { return Math.max(0, (dev.now() - lastBtn) / 1000); }

    /**
     * Одна проверка полосы: если есть кнопка «СДАТЬ» — нажимает и проверяет результат. true — нажимали (экран изменился).
     * throttle — не чаще раза в «mTourPoll» мс.
     */
    boolean step(boolean throttle) {
        long now = dev.now();
        if (now < blockUntil) return false;
        if (throttle && now < nextPoll) return false;
        nextPoll = now + Math.max(150, cfg.l("mTourPoll"));
        View v = read();
        note(v);
        btnVisible = v.btn != null;
        if (v.btn == null) return false;
        lastBtn = now;

        // кнопка выезжает с края и подпрыгивает — нажимаем, когда она встала на место (ждём до полутора секунд)
        View w = null;
        Item cur = v.btn;
        for (int i = 0; i < 6 && bot.isRunning(); i++) {
            bot.sleep(250);
            View c = read();
            note(c);
            if (c.btn == null) { cur = null; break; }
            if (Math.hypot(c.btn.cx - cur.cx, c.btn.cy - cur.cy) <= 12) { w = c; break; }
            cur = c.btn;
        }
        if (w == null) {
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
        btnVisible = false;

        if (ok) {
            fails = 0;
            lastOk = dev.now();
            lastBtn = lastOk;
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

    /** Остановка, если заказов нет дольше «mTourIdle» минут; null — продолжать. */
    String idleWhy() {
        double m = cfg.d("mTourIdle");
        if (m > 0 && dev.now() - lastOk >= m * 60000) return "заказов нет уже " + Bot.trim(m) + " мин.";
        return null;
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
            why = idleWhy();
            if (why != null) { bot.autoStop(why); break; }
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
        b.append("\n").append(bot.merge.highlightReport(dev.frame()));
        b.append("\nПодбор предметов под заказ: ");
        if (cfg.b("mTourHunt")) b.append("включён — если кнопки нет ").append(Bot.trim(cfg.d("mTourHuntAfter"))).append(" с, бот соединяет так, чтобы появились недостающие предметы.");
        else b.append("выключен.");
        return b.toString();
    }
}
