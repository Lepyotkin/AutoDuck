package ru.duckauto.app;

import android.content.Intent;

import ru.duckauto.core.Bot;
import ru.duckauto.core.Cfg;

/** Всё, что живёт, пока включена служба: устройство, бот, панель. */
final class Engine {
    private static volatile Engine inst;

    final DuckService svc;
    final Cfg cfg;
    final AndroidDevice dev;
    final Bot bot;
    final Panel panel;
    final Picker picker;

    private Engine(DuckService svc) {
        this.svc = svc;
        this.cfg = App.cfg(svc);
        this.dev = new AndroidDevice(svc, cfg);
        Bot.OWN = svc.getPackageName();
        this.bot = new Bot(dev, cfg);
        this.panel = new Panel(svc, cfg, bot);
        this.picker = new Picker(svc);
        bot.listener = new Bot.Listener() {
            @Override public void onStateChanged() { panel.update(); }
        };
    }

    static Engine get() { return inst; }

    static synchronized Engine create(DuckService svc) {
        if (inst != null) inst.destroy();
        inst = new Engine(svc);
        return inst;
    }

    static synchronized void destroyCurrent() {
        if (inst != null) { inst.destroy(); inst = null; }
    }

    private void destroy() {
        try { bot.stop("служба выключена"); } catch (RuntimeException e) { /* уже остановлен */ }
        panel.remove();
        picker.cancel();
    }

    /** Что мешает запуску; null — можно запускать. */
    String problem() {
        if (cfg.b("guard") && (cfg.s("gamePkg") == null || cfg.s("gamePkg").length() == 0))
            return "Включена защита «игра на экране», но игра не выбрана — выберите её в приложении Duck Auto";
        return null;
    }

    /** Проверка для конкретного режима (у мерджа свои условия). */
    String problem(String mode) {
        String p = problem();
        if (p != null) return p;
        // «Турнир»: сдача заказов идёт по тексту и снимков не требует; поле и снимки нужны только для подбора предметов —
        // если их нет, бот сам перейдёт на «только сдача» (и скажет об этом)
        if (Bot.TOUR.equals(mode)) return null;
        if (Bot.isMergeLike(mode)) {
            if (!Capture.isOn() && android.os.Build.VERSION.SDK_INT < 30)
                return "Мерджу нужны снимки экрана: на Android ниже 11 включите «Разрешить захват экрана» на главном экране";
            return Bot.OPEN.equals(mode) ? bot.merge.problemOpen() : bot.merge.problem(Bot.SORT.equals(mode));
        }
        return null;
    }

    /** Результат последнего «Снять поле»: группы неопознанных ячеек с миниатюрами. Читает экран настройки мерджа. */
    volatile java.util.List<MergeActivity.Cand> cands;
    /** Предмет, для которого сейчас добавляем новые виды («Добавить вариант»): найденные на поле можно добавить к нему одним нажатием. */
    volatile String target;
    /** Текст последней проверки «Что видит бот» — экран настройки покажет его при возврате. */
    volatile String report;

    /** Запуск режима с проверкой. Возвращает текст проблемы или null. */
    String start(String mode) {
        String p = problem(mode);
        if (p != null) return p;
        panel.reopen(false);   // запуск из приложения — закрытая панель возвращается
        if (!bot.start(mode)) return "Уже работает";
        return null;
    }

    /** Панель видна в игре (и пока работает бот); в других приложениях прячется — если это не отключено. */
    void foregroundChanged(String pkg) {
        String game = cfg.s("gamePkg");
        boolean show = cfg.b("panelAlways") || bot.isRunning() || game == null || game.length() == 0 || game.equals(pkg);
        panel.setVisible(show);
    }

    /** Открывает экран «Мердж» (например, после «Снять поле» с панели — там список найденных предметов). */
    void openMerge() {
        try {
            Intent i = new Intent(svc, MergeActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            svc.startActivity(i);
        } catch (RuntimeException e) {
            Logger.log("panel", "не удалось открыть экран мерджа: " + e);
            dev.toast("Откройте в приложении «Мердж» — найденные предметы там");
        }
    }

    void openApp() {
        try {
            Intent i = new Intent(svc, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            svc.startActivity(i);
        } catch (RuntimeException e) {
            Logger.log("panel", "не удалось открыть приложение из панели: " + e);
            dev.toast("Откройте приложение Duck Auto вручную");
        }
    }
}
