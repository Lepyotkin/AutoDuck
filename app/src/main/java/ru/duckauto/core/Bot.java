package ru.duckauto.core;

import ru.duckauto.core.Types.Stopped;

/**
 * Запуск и остановка работы: режимы «Кормление», «Реклама», «Кормление + реклама»,
 * пауза и автопауза, сторож (игра не на экране / экран заблокирован), условия остановки,
 * восстановление после сбоев. Порт управляющей части скрипта Duck Auto.
 */
public final class Bot {
    /** Пакет самого приложения: панель управления не считается «уходом из игры». */
    public static String OWN = "ru.duckauto";

    public static final String FEED = "feed", ADS = "ads", COMBO = "combo", MERGE = "merge";

    /** Счётчики за запуск. Пишет только рабочий поток. */
    public static final class Stats {
        public volatile int ducks, clicks, fed, skipped, expensive, pstop, busy, ready, sale, breed, popups, wins;
        public volatile long scanMs, swipeMs;
        public volatile int adsClaimed, adsWatched, adsNoAds, adsReal, adsFails, adsPasses;
        public volatile int merges, mergeFails;
        public volatile long start, end;
        int flushedClicks, flushedAds;
    }

    public interface Listener {
        /** Состояние (идёт / пауза / стоп) изменилось — обновить кнопки. */
        void onStateChanged();
    }

    public final Device dev;
    public final Cfg cfg;
    public final Reader reader;
    public final Feed feed;
    public final Ads ads;
    public final Merge merge;
    public volatile Stats stats = new Stats();
    public volatile Listener listener;
    /** Случайные добавки к точкам кликов и паузам. В тестах засевается для повторяемости. */
    public final java.util.Random rng = new java.util.Random();

    private volatile boolean running, paused;
    private volatile String autoPausedKind;
    private volatile String mode = "";
    private volatile String lastStatus = "";
    private volatile String lastEnd = "";
    private Thread worker;

    long startTime, pauseStart, phaseEnd, lastGuardT;
    /** Для тестов: следить за окнами не в отдельном потоке, а между пачками кликов. */
    public boolean inlineWatch;

    public Bot(Device dev, Cfg cfg) {
        this.dev = dev;
        this.cfg = cfg;
        this.reader = new Reader(dev, cfg);
        this.feed = new Feed(this);
        this.ads = new Ads(this);
        this.merge = new Merge(this);
    }

    // ---------- состояние ----------
    public boolean isRunning() { return running; }
    public boolean isPaused() { return paused; }
    public String mode() { return mode; }
    public String status() { return lastStatus; }
    public String lastEnd() { return lastEnd; }
    public String autoPausedKind() { return autoPausedKind; }

    private void changed() {
        Listener l = listener;
        if (l != null) { try { l.onStateChanged(); } catch (RuntimeException e) { /* интерфейс не должен ронять бота */ } }
    }

    void say(String text) {
        lastStatus = text;
        try { dev.status(text); } catch (RuntimeException e) { /* не критично */ }
    }

    void buzz(int ms) {
        if (cfg.b("vibrate")) { try { dev.vibrate(ms); } catch (RuntimeException e) { /* не критично */ } }
    }

    void toast(String t) {
        try { dev.toast(t); } catch (RuntimeException e) { /* не критично */ }
    }

    // ---------- запуск ----------
    public static String modeName(String m) {
        if (ADS.equals(m)) return "Реклама";
        if (COMBO.equals(m)) return "Кормление + реклама";
        if (MERGE.equals(m)) return "Мердж";
        return "Кормление";
    }

    /** Запускает режим в отдельном потоке. false — уже работает. */
    public synchronized boolean start(final String m) {
        if (running) return false;
        prepare(m);
        worker = new Thread(new Runnable() {
            @Override public void run() { body(m); }
        }, "duckauto-bot");
        worker.setDaemon(true);
        worker.start();
        return true;
    }

    /** Ждёт завершения рабочего потока (для тестов и корректного выхода). */
    public void join(long ms) throws InterruptedException {
        Thread w = worker;
        if (w != null) w.join(ms);
    }

    /** Для тестов: выполняет режим в текущем потоке и возвращается, когда бот остановился. */
    public void runSync(String m) {
        synchronized (this) {
            if (running) return;
            prepare(m);
        }
        body(m);
    }

    private void prepare(String m) {
        if (!FEED.equals(m) && !ADS.equals(m) && !COMBO.equals(m) && !MERGE.equals(m)) m = FEED;
        mode = m;
        stats = new Stats();
        stats.start = dev.now();
        reader.ignoredWin.clear();   // окна, которые не удалось закрыть в прошлый раз, пробуем снова
        feed.reset();
        ads.reset();
        startTime = dev.now();
        phaseEnd = 0;
        lastGuardT = 0;
        lastEnd = "";
        autoPausedKind = null;
        paused = false;
        running = true;
        say(modeName(m) + ": запуск…" + stopSummary());
        changed();
    }

    private void body(String m) {
        try {
            if (FEED.equals(m)) {
                runGuarded("feed", new Runnable() { @Override public void run() { feed.body(); } });
            } else if (MERGE.equals(m)) {
                runGuarded("merge", new Runnable() { @Override public void run() { merge.body(); } });
            } else if (ADS.equals(m)) {
                runGuarded("ads", new Runnable() { @Override public void run() { adsRun(); } });
            } else {
                runGuarded("combo", new Runnable() { @Override public void run() { comboLoop(); } });
            }
        } catch (Stopped e) {
            // остановили — ничего не делаем
        } catch (Throwable t) {
            dev.log("bot", "необработанная ошибка: " + t);
            if (running) stop("ошибка: " + t);
        }
        if (running) stop(null);
    }

    // ---------- стоп / пауза ----------
    public void stop(String reason) {
        boolean was;
        synchronized (this) {
            was = running;
            running = false;
            paused = false;
            phaseEnd = 0;
            autoPausedKind = null;
            if (was) {
                stats.end = dev.now();
                cfg.add("totalClicks", stats.clicks - stats.flushedClicks);
                stats.flushedClicks = stats.clicks;
                cfg.add("totalAds", stats.adsClaimed - stats.flushedAds);
                stats.flushedAds = stats.adsClaimed;
            }
        }
        lastEnd = reason == null ? "Остановлено" : reason;
        say((reason != null ? "Стоп: " + reason : "Остановлено") + counterLine());
        Thread w = worker;
        if (was && w != null && w != Thread.currentThread()) w.interrupt();
        changed();
    }

    /** Стоп по условию (время, число кругов): со вздохом и вибрацией. */
    void autoStop(String reason) {
        stop(reason);
        toast("Duck Auto остановлен: " + reason);
        buzz(700);
    }

    public void pause() {
        if (!running || paused) return;
        paused = true;
        pauseStart = dev.now();
        say("⏸ Пауза" + counterLine());
        changed();
    }

    public void resume() {
        if (!paused) return;
        autoPausedKind = null;
        // время паузы не считается в «остановить через M минут» и в фазы
        long d = dev.now() - pauseStart;
        startTime += d;
        if (phaseEnd > 0) phaseEnd += d;
        paused = false;
        say("Продолжаю…" + stopSummary());
        changed();
    }

    /** Автопауза: kind — "app" (игра не на экране: вернёмся сами) или "field" (нужно вмешательство). */
    void autoPause(String kind, String reason) {
        if (paused || !running) return;
        pause();
        autoPausedKind = kind;
        say("⏸ Автопауза: " + reason + ". " +
            ("app".equals(kind) && cfg.b("guardResume") ? "Вернусь сама, когда игра будет на экране." : "Нажмите ▶, когда всё в порядке."));
        toast("Duck Auto: автопауза — " + reason);
        buzz(300);
    }

    // ---------- сторож ----------
    boolean inGame() {
        if (cfg.b("recover") && !dev.screenAwake()) return false;
        String pkg = cfg.s("gamePkg");
        if (pkg == null || pkg.length() == 0) return true;
        String cur = dev.foregroundPackage();
        return cur == null || cur.length() == 0 || cur.equals(pkg) || cur.equals(OWN);
    }

    /** true — бот на паузе (в том числе только что поставленной автопаузой). minGap — не чаще раза в minGap мс. */
    boolean guardCheck(long minGap) {
        if (paused) return true;
        if (minGap > 0) {
            long now = dev.now();
            if (now - lastGuardT < minGap) return false;
            lastGuardT = now;
        }
        if (cfg.b("recover") && !dev.screenAwake()) { autoPause("app", "экран выключен или заблокирован"); return true; }
        String pkg = cfg.s("gamePkg");
        if (cfg.b("guard") && pkg != null && pkg.length() > 0 && !inGame()) { autoPause("app", "игра не на экране"); return true; }
        return false;
    }

    /** Ждёт, пока стоит пауза. false — за это время бота остановили. */
    boolean waitIfPaused() {
        int n = 0;
        while (running && paused) {
            sleep(200);
            // автопауза «игра не на экране» снимается сама, когда игра вернулась
            if ("app".equals(autoPausedKind) && cfg.b("guardResume") && (++n % 5 == 0) && inGame()) resume();
        }
        return running;
    }

    // ---------- время ----------
    void sleep(long ms) {
        if (!running) throw new Stopped();
        dev.sleep(ms);
    }

    boolean phaseOver() { return phaseEnd > 0 && dev.now() >= phaseEnd; }

    String stopSummary() {
        double m = cfg.d("stopMinutes");
        if (m > 0) return "\nстоп через " + fmtTime((long) (startTime + m * 60000 - dev.now()));
        return "";
    }

    String stopReason() {
        double m = cfg.d("stopMinutes");
        if (m > 0 && dev.now() - startTime >= m * 60000) return "прошло " + trim(m) + " мин.";
        return null;
    }

    /** Пауза, которая прерывается остановкой, концом фазы и условием «стоп через M минут». false — прервана. */
    boolean sleepChecked(long ms) {
        long end = dev.now() + ms;
        while (running && dev.now() < end) {
            if (phaseOver()) return false;
            if (paused) {
                long p0 = dev.now();
                if (!waitIfPaused()) return false;
                end += dev.now() - p0;   // пауза не «съедает» ожидание
            }
            sleep(Math.max(1, Math.min(250, end - dev.now())));
            String why = stopReason();
            if (why != null) { autoStop(why); return false; }
        }
        return running;
    }

    String counterLine() {
        StringBuilder b = new StringBuilder();
        Stats s = stats;
        if (s.ducks > 0) b.append("уток: ").append(s.ducks).append(", кликов: ").append(s.clicks);
        if (s.adsClaimed > 0) { if (b.length() > 0) b.append("; "); b.append("реклам: ").append(s.adsClaimed); }
        if (s.merges > 0) { if (b.length() > 0) b.append("; "); b.append("соединений: ").append(s.merges); }
        return b.length() > 0 ? "\n" + b : "";
    }

    static String trim(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v);
    }

    public static String fmtTime(long ms) {
        long s = Math.max(0, ms / 1000);
        long h = s / 3600, m = (s % 3600) / 60, sec = s % 60;
        return h > 0 ? String.format("%d:%02d:%02d", h, m, sec) : String.format("%d:%02d", m, sec);
    }

    // ---------- восстановление после сбоев ----------
    /** Выполняет тело; при сбое пишет в журнал и повторяет (не более 5 раз за 10 минут). */
    boolean runGuarded(String name, Runnable body) {
        java.util.ArrayList<Long> crashes = new java.util.ArrayList<>();
        while (running) {
            try {
                body.run();
                return true;
            } catch (Stopped e) {
                throw e;
            } catch (RuntimeException e) {
                dev.log(name, "сбой: " + e);
                long t = dev.now();
                for (int i = crashes.size() - 1; i >= 0; i--) if (t - crashes.get(i) >= 600000L) crashes.remove(i);
                crashes.add(t);
                if (!cfg.b("recover") || crashes.size() > 5) {
                    toast("Ошибка: " + e);
                    if (running) stop("ошибка, см. журнал");
                    return false;
                }
                say("⚠ Сбой (" + String.valueOf(e).substring(0, Math.min(60, String.valueOf(e).length())) + "). Перезапуск через 3 с… (" + crashes.size() + "/5)");
                sleep(3000);
            }
        }
        return true;
    }

    // ---------- режим «Реклама» ----------
    private void adsRun() {
        int rounds = 0;
        while (running) {
            rounds++;
            Ads.End e = ads.body("");
            if (!running) return;
            if (!e.ok) { stop(e.text); buzz(500); return; }
            double rep = cfg.d("adsRepeat");
            if (rep <= 0) { stop(e.text); buzz(400); return; }
            long next = dev.now() + (long) (rep * 60000);
            while (running && dev.now() < next) {
                say("📺 Реклама: " + e.text + "\n⏳ следующий проход через " + fmtTime(next - dev.now()) +
                    " (проход " + rounds + ", забрано " + stats.adsClaimed + ")");
                if (!sleepChecked(1000)) return;
            }
        }
    }

    // ---------- режим «Кормление + реклама» ----------
    private int round, lastDucks;

    private String head() {
        int r = cfg.i("autoRounds");
        return "Круг " + round + (r > 0 ? "/" + r : "");
    }

    private void comboLoop() {
        round = 1;
        lastDucks = 0;
        while (running) {
            if (!waitIfPaused()) break;
            int rounds = cfg.i("autoRounds");
            if (rounds > 0 && round > rounds) { autoStop("выполнено кругов: " + rounds); break; }
            phaseEnd = 0;
            // реклама: заходим в «Задания», забираем награды и возвращаемся на «Утки»
            if (cfg.b("adsInAuto") && ads.due()) {
                ads.autoStep(head() + " · ");
                if (!running) break;
            }
            if (cfg.b("autoRewind")) feed.rewind(head(), lastDucks);
            if (!running) break;
            int before = stats.ducks;
            double mins = cfg.d("autoFeedMin");
            phaseEnd = mins > 0 ? dev.now() + (long) (mins * 60000) : 0;
            say(head() + " · 🍽 кормление");
            Feed.End fe = feed.body();
            phaseEnd = 0;
            if (!running) break;
            lastDucks = stats.ducks - before;
            if (fe != null && !fe.ok) {   // нужна помощь: пауза; после продолжения проход повторится
                autoPause("field", fe.text + " — проверьте экран кормления");
                continue;
            }
            round++;
            // круг закончен — отдых
            double rest = cfg.d("autoRest");
            boolean last = rounds > 0 && round > rounds;
            if (rest > 0 && !last) {
                long restEnd = dev.now() + (long) (rest * 60000);
                while (running && dev.now() < restEnd) {
                    say(head() + " · 💤 отдых, осталось " + fmtTime(restEnd - dev.now()) + stopSummary());
                    if (!sleepChecked(1000)) break;
                }
            }
        }
    }
}
