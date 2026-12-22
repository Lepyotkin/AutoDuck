package ru.duckauto.core;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import ru.duckauto.core.Types.Item;
import ru.duckauto.core.Types.Pt;
import ru.duckauto.core.Types.Size;

/**
 * Реклама: «Задания» → «Реклама». В игре внизу вкладка «ЗАДАНИЯ», в ней подвкладка «Реклама» с карточками наград.
 * У активной карточки кнопка «СМОТРЕТЬ» → экран «Ищем рекламу… N» → «Сейчас рекламы нет — награда всё равно
 * засчитана!» с жёлтой кнопкой «ЗАКРЫТЬ» (или настоящая реклама: её не закрываем, ждём конца) → снова вкладка, где у
 * карточки кнопка «ЗАБРАТЬ». После «ЗАБРАТЬ» активной становится следующая карточка; у карточки «СКОРО» реклама пока недоступна.
 * Все кнопки находятся по тексту, поэтому разные экраны и размеры не мешают.
 * Верхнюю левую кнопку «Закрыть» (это Telegram, она закрывает всю игру) бот не нажимает никогда.
 */
public final class Ads {
    public static final class End {
        public final boolean ok;
        public final String text;
        public final int claimed;
        End(boolean ok, String text, int claimed) { this.ok = ok; this.text = text; this.claimed = claimed; }
    }

    /** Что сейчас на экране. Кнопки — точки в пикселях или null. */
    public static final class View {
        public boolean search, noAds, page;
        public Integer secs;
        public Pt watch, claim, close, tab, topTasks, navTasks, navDucks;
        public int soon, n;
    }

    static final Pattern KW_ADS = Patterns.kw("смотреть", "забрать", "закрыть", "скоро", "ищем рекламу", "рекламы нет",
        "засчитана", "каждый просмотр", "просмотр рекламы", "реклама", "задания", "утки");
    static final Pattern KW_ADS_X = Patterns.kw("close", "закрыть", "пропустить", "skip", "×", "✕", "✖");
    static final int MAX_TXT = 200;

    private static final Pattern P_SEARCH = Pattern.compile("ищем рекламу");
    private static final Pattern P_SECS = Pattern.compile("(\\d+)\\s*$");
    private static final Pattern P_NOADS = Pattern.compile("рекламы нет|засчитана");
    private static final Pattern P_PAGE = Pattern.compile("каждый просмотр|просмотр рекламы");
    private static final Pattern P_TASKS = Pattern.compile("^задания( \\d+)?$");
    private static final Pattern P_DUCKS = Pattern.compile("^утки( \\d+)?$");
    private static final Pattern P_TAB = Pattern.compile("^реклама( \\d+)?$");

    private final Bot bot;
    private final Device dev;
    private final Cfg cfg;
    private volatile End last;

    Ads(Bot bot) {
        this.bot = bot;
        this.dev = bot.dev;
        this.cfg = bot.cfg;
    }

    void reset() {
        last = null;
    }

    public End last() { return last; }

    // ---------- чтение экрана ----------
    private List<Item> items(Pattern re) {
        return dev.scan(re, MAX_TXT, null, cfg.b("readGameOnly"));
    }

    static String norm(String t) {
        return t.replaceAll("\\s+", " ").trim().toLowerCase(Locale.ROOT);
    }

    private void tap(Pt p) { dev.tap((int) Math.round(p.x), (int) Math.round(p.y), Feed.BUTTON_PRESS_MS); }

    private static boolean near(Pt a, Pt b, double d) {
        return a != null && b != null && Math.abs(a.x - b.x) <= d && Math.abs(a.y - b.y) <= d;
    }

    private static Pt nearer(Pt a, Item it, double mid) {
        return (a == null || Math.abs(it.cx - mid) < Math.abs(a.x - mid)) ? new Pt(it.cx, it.cy) : a;
    }

    /** Что сейчас на экране. */
    public View read() {
        View r = read(false);
        // страница видна, а кнопок нет: возможно, узлы карусели помечены «скрытыми» — читаем без отсева
        if (r.page && r.watch == null && r.claim == null && !r.search && !r.noAds) {
            View l = read(true);
            if (l.watch != null || l.claim != null) return l;
        }
        return r;
    }

    private View read(boolean loose) {
        Size s = dev.size();
        double mid = s.w / 2.0;
        View r = new View();
        List<Item> list = loose ? dev.scanLoose(KW_ADS, MAX_TXT, null, cfg.b("readGameOnly")) : items(KW_ADS);
        for (Item it : list) {
            String t = norm(it.t);
            double fx = it.cx / s.w, fy = it.cy / s.h;
            r.n++;
            if (P_SEARCH.matcher(t).find()) {
                r.search = true;
                Matcher m = P_SECS.matcher(t);
                if (m.find()) { try { r.secs = Integer.valueOf(m.group(1)); } catch (NumberFormatException e) { /* без числа */ } }
                continue;
            }
            if (P_NOADS.matcher(t).find()) { r.noAds = true; continue; }
            if (P_PAGE.matcher(t).find()) { r.page = true; continue; }
            if (t.length() > 40) continue;
            if (fy > 0.15 && fy < 0.92 && fx > 0.05 && fx < 0.95) {
                if (t.equals("смотреть") || (t.length() <= 30 && t.contains("смотреть"))) { r.watch = nearer(r.watch, it, mid); continue; }
                if (t.equals("забрать") || (t.length() <= 30 && t.contains("забрать"))) { r.claim = nearer(r.claim, it, mid); continue; }
                if (t.equals("скоро")) { r.soon++; continue; }
                // жёлтая «ЗАКРЫТЬ» — ниже трети экрана; верхняя «Закрыть» (Telegram) сюда не попадает
                if (t.equals("закрыть") && fy > 0.25) { r.close = nearer(r.close, it, mid); continue; }
            }
            if (fy > 0.85 && P_TASKS.matcher(t).find()) { r.navTasks = new Pt(it.cx, it.cy); continue; }
            if (fy > 0.85 && P_DUCKS.matcher(t).find()) { r.navDucks = new Pt(it.cx, it.cy); continue; }
            if (fy > 0.06 && fy < 0.25 && P_TASKS.matcher(t).find()) { r.topTasks = new Pt(it.cx, it.cy); continue; }
            if (fy > 0.15 && fy < 0.42 && P_TAB.matcher(t).find()) r.tab = new Pt(it.cx, it.cy);
        }
        if (r.watch != null || r.claim != null) r.page = true;   // кнопки видны — значит это страница, даже если заголовок прокручен
        return r;
    }

    /** Крестик настоящей рекламы: по надписи справа вверху, иначе по запасным координатам. Левый верх — Telegram. */
    private String closeAd() {
        Size s = dev.size();
        Pt pt = null;
        for (Item it : items(KW_ADS_X)) {
            double fx = it.cx / s.w, fy = it.cy / s.h;
            if (fx > 0.5 && fy < 0.3 && pt == null) pt = new Pt(it.cx, it.cy);
        }
        String how = "по надписи";
        if (pt == null) {
            Pt p = cfg.pt("adsX");
            if (p == null) p = new Pt(0.91, 0.137);
            pt = new Pt(p.x * s.w, p.y * s.h);
            how = "по координатам";
        }
        tap(pt);
        return how;
    }

    /** Открывает «Задания» → «Реклама». true — страница рекламы открыта (или реклама уже идёт). */
    boolean openTab() {
        for (int k = 0; k < 7 && bot.isRunning(); k++) {
            if (!bot.waitIfPaused()) return false;
            View st = read();
            if (st.page || st.search || st.noAds) return true;
            Reader.State a = bot.reader.analyze(bot.reader.watchItems(), null);
            if (a.win != null || a.popup) { bot.feed.dismissWindows(); continue; }
            Pt pt = st.tab != null ? st.tab : (k >= 1 && st.topTasks != null ? st.topTasks : st.navTasks);
            if (pt != null) { bot.say("📺 Реклама: открываю вкладку заданий…"); tap(pt); bot.sleep(1000); }
            else bot.sleep(500);
        }
        return false;
    }

    private End done(boolean ok, String text, int got0) {
        End e = new End(ok, text, bot.stats.adsClaimed - got0);
        last = e;
        if (!ok) bot.stats.adsFails++;
        return e;
    }

    /** Один проход: смотрит рекламу и забирает награды, пока у активной карточки есть «СМОТРЕТЬ» или «ЗАБРАТЬ». */
    End body(final String pre) {
        final Bot.Stats stt = bot.stats;
        final int got0 = stt.adsClaimed;
        final long maxWait = Math.max(10, cfg.i("adsMaxWait")) * 1000L, playWait = Math.max(5, cfg.i("adsPlayWait")) * 1000L;
        // Настоящую рекламу по умолчанию не закрываем: ждём, пока она закончится сама, и забираем награду в окне игры
        final boolean closeReal = cfg.b("adsCloseReal");
        final long endWait = Math.max(10, cfg.i("adsEndWait")) * 1000L;
        final long waitCap = closeReal ? playWait : endWait;
        long adSince = 0;   // когда впервые увидели идущую рекламу
        last = null;
        stt.adsPasses++;
        say(pre, "открываю вкладку «Реклама»…", got0);
        if (!openTab()) return done(false, bot.isRunning() ? "не нашёл вкладку «Задания» → «Реклама»" : "остановлено", got0);
        String stage = "page";
        long stageT = dev.now(), progress = dev.now();
        boolean sawOverlay = false;
        int idle = 0, closeTries = 0, claimTries = 0, watchTries = 0;
        long lastX = 0, lastOther = dev.now();   // lastOther — когда последний раз был виден экран рекламы/поиска
        while (bot.isRunning()) {
            if (!bot.waitIfPaused()) break;
            if (bot.guardCheck(1500)) continue;
            String why = bot.stopReason();
            if (why != null) { bot.autoStop(why); break; }
            int max = cfg.i("adsMax");
            if (max > 0 && stt.adsClaimed - got0 >= max) return done(true, "забрано, сколько просили (" + max + ")", got0);
            if (dev.now() - progress > maxWait + waitCap + 30000)
                return done(false, "реклама зависла — нет движения больше " + Math.round((maxWait + waitCap) / 1000.0 + 30) + " с", got0);
            long now = dev.now();
            View st = read();
            Size s = dev.size();

            // 1. Экран игры «Сейчас рекламы нет…» — его закрываем кнопкой «ЗАКРЫТЬ».
            //    Кнопку «ЗАКРЫТЬ» посреди настоящей рекламы трогаем, только если включено закрытие рекламы
            if (st.noAds || (closeReal && st.close != null && "playing".equals(stage))) {
                adSince = 0;
                if (!st.noAds) stt.adsReal++;
                if (++closeTries > 5) return done(false, "не удаётся закрыть экран рекламы", got0);
                say(pre, st.noAds ? "рекламы нет — награда засчитана, закрываю" : "закрываю рекламу", got0);
                if (st.noAds && closeTries == 1) stt.adsNoAds++;
                sawOverlay = true; stage = "playing"; stageT = now; progress = now; lastOther = now;
                if (st.close != null) tap(st.close);
                else {
                    Pt p = cfg.pt("adsCloseAt");
                    if (p == null) p = new Pt(0.5, 0.68);
                    tap(new Pt(p.x * s.w, p.y * s.h));
                }
                bot.sleep(900);
                continue;
            }
            closeTries = 0;

            // 2. Идёт поиск рекламы
            if (st.search) {
                sawOverlay = true; lastOther = now;
                adSince = 0;
                if (!"playing".equals(stage)) { stage = "playing"; stageT = now; }
                say(pre, "ищу рекламу…" + (st.secs != null ? " " + st.secs : ""), got0);
                progress = now;
                if (now - stageT > maxWait) {
                    if (!closeReal) return done(false, "реклама не нашлась за " + Math.round(maxWait / 1000.0) + " с — проверьте игру", got0);
                    if (now - lastX > 5000) { lastX = now; closeAd(); stt.adsReal++; }
                }
                bot.sleep(400);
                continue;
            }

            // 3. «ЗАБРАТЬ» — награда готова
            if (st.page && st.claim != null) {
                if ("playing".equals(stage) && now - stageT < 2500) { bot.sleep(300); continue; }   // экран рекламы ещё не перекрыл вкладку
                say(pre, "забираю награду", got0);
                tap(st.claim);
                bot.sleep(1300);
                View chk = read();
                if (chk.claim != null && near(chk.claim, st.claim, 40)) {
                    if (++claimTries >= 3) return done(false, "кнопка «ЗАБРАТЬ» не срабатывает", got0);
                    continue;
                }
                claimTries = 0; idle = 0; watchTries = 0; adSince = 0;
                stt.adsClaimed++;
                stage = "page"; progress = dev.now();
                say(pre, "награда получена", got0);
                bot.sleep(Math.max(300, cfg.i("adsGap")));
                continue;
            }

            // 4. «СМОТРЕТЬ» — запускаем следующую рекламу
            if (st.page && st.watch != null) {
                // реклама уже была на экране и закончилась (страница снова видна > 2,5 с) — стадию сбрасываем
                if ("playing".equals(stage) && sawOverlay && now - lastOther > 5000) { stage = "page"; watchTries = 0; }
                if ("playing".equals(stage)) {
                    // реклама уже запущена; если экран рекламы так и не появился — нажатие промахнулось, повторяем
                    boolean retry = !sawOverlay && now - stageT > 6000;
                    if (!retry) { if (now - stageT > waitCap + maxWait) stage = "page"; bot.sleep(300); continue; }
                }
                if (++watchTries > 4) return done(false, "кнопка «СМОТРЕТЬ» не открывает рекламу", got0);
                int k = stt.adsClaimed - got0;
                say(pre, "нажимаю «Смотреть»" + (k > 0 ? " (№" + (k + 1) + ")" : ""), got0);
                tap(st.watch);
                stt.adsWatched++;
                stage = "playing"; stageT = dev.now(); sawOverlay = false; progress = dev.now(); idle = 0; adSince = 0;
                bot.sleep(1200);
                continue;
            }

            // 5. Страница рекламы без кнопок
            if (st.page) {
                if ("playing".equals(stage) && !(sawOverlay && now - lastOther > 5000)) { bot.sleep(300); if (now - stageT > waitCap + maxWait) stage = "page"; continue; }
                stage = "page";
                if (st.soon > 0) return done(true, "доступная реклама закончилась — у следующей награды «Скоро»", got0);
                if (++idle >= 5) return done(true, "кнопок «Смотреть» и «Забрать» больше нет", got0);
                bot.sleep(400);
                continue;
            }

            // 6. Ничего не узнаём: настоящая реклама, загрузка или другой экран
            lastOther = now;
            if ("playing".equals(stage)) {
                sawOverlay = true; watchTries = 0;   // экран рекламы был — нажатие «Смотреть» сработало
                if (adSince == 0) { adSince = now; stt.adsReal++; }
                if (!closeReal) {
                    // Ничего не нажимаем: реклама закончится сама, награда появится в окне игры («ЗАБРАТЬ»)
                    long left = Math.max(0, Math.round((adSince + endWait - now) / 1000.0));
                    say(pre, "идёт реклама — жду её конца, закрывать не нужно (не дольше " + left + " с)", got0);
                    progress = now;
                    if (now - adSince > endWait)
                        return done(false, "реклама не закончилась за " + Math.round(endWait / 1000.0) + " с — закройте её вручную", got0);
                    bot.sleep(500);
                    continue;
                }
                long left = Math.max(0, Math.round((stageT + playWait - now) / 1000.0));
                say(pre, "идёт реклама" + (left > 0 ? " — жду её окончания, до закрытия крестиком ещё " + left + " с" : " — закрываю крестиком"), got0);
                progress = Math.max(progress, now - maxWait);   // идущая реклама — не зависание, но и не бесконечно
                if (now - stageT > playWait && now - lastX > 5000) {
                    lastX = now;
                    String how = closeAd();
                    bot.say(pre + "📺 Закрываю рекламу крестиком (" + how + ")");
                    if (++closeTries > 6) return done(false, "не удалось закрыть рекламу — закройте её вручную", got0);
                }
                bot.sleep(500);
                continue;
            }
            Reader.State a = bot.reader.analyze(bot.reader.watchItems(), null);
            if (a.win != null || a.popup) { bot.feed.dismissWindows(); continue; }
            if (++idle >= 3) {
                idle = 0;
                if (!openTab()) return done(false, bot.isRunning() ? "не узнаю экран — откройте «Задания» → «Реклама»" : "остановлено", got0);
            } else bot.sleep(400);
        }
        return done(false, "остановлено", got0);
    }

    private void say(String pre, String t, int got0) {
        int k = bot.stats.adsClaimed - got0;
        bot.say(pre + "📺 " + t + "\nНаград забрано: " + k + (got0 > 0 ? " (за запуск " + bot.stats.adsClaimed + ")" : ""));
    }

    /** Для проверки в настройках: что бот видит сейчас и что сделал бы. */
    public static String explain(View st) {
        StringBuilder b = new StringBuilder();
        b.append("Страница «Реклама»: ").append(st.page ? "✔ открыта" : "— не видна").append('\n');
        b.append("Подвкладка «Реклама»: ").append(pt(st.tab)).append('\n');
        b.append("Вкладка «Задания» (внизу): ").append(pt(st.navTasks)).append('\n');
        b.append("Вкладка «Утки» (внизу): ").append(pt(st.navDucks)).append('\n');
        b.append("Кнопка «СМОТРЕТЬ»: ").append(pt(st.watch)).append('\n');
        b.append("Кнопка «ЗАБРАТЬ»: ").append(pt(st.claim)).append('\n');
        b.append("Кнопок «СКОРО»: ").append(st.soon).append('\n');
        b.append("Экран «Ищем рекламу»: ").append(st.search ? "✔ идёт" + (st.secs != null ? " (" + st.secs + ")" : "") : "— нет").append('\n');
        b.append("Экран «Рекламы нет»: ").append(st.noAds ? "✔" : "— нет").append('\n');
        b.append("Кнопка «ЗАКРЫТЬ»: ").append(pt(st.close)).append("\n\n");
        String plan = st.noAds || st.close != null ? "закрыть экран рекламы" : st.search ? "ждать поиск рекламы" :
            st.page && st.claim != null ? "нажать «ЗАБРАТЬ»" : st.page && st.watch != null ? "нажать «СМОТРЕТЬ»" :
            st.page ? (st.soon > 0 ? "закончить: реклама пока недоступна" : "закончить: кнопок нет") :
            (st.tab != null || st.navTasks != null) ? "открыть «Задания» → «Реклама»" : "не узнаю экран";
        b.append("Бот сделал бы: ").append(plan);
        if (st.n == 0) b.append("\n\nНадписей не видно. Проверьте, что служба спецвозможностей Duck Auto включена и игра открыта.");
        return b.toString();
    }

    private static String pt(Pt p) {
        return p != null ? "✔ найдена (" + Math.round(p.x) + ", " + Math.round(p.y) + ")" : "— нет";
    }
}
