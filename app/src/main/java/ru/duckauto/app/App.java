package ru.duckauto.app;

import android.app.Application;

import ru.duckauto.core.Cfg;

/** Приложение: общий конфиг. Он нужен и экрану настроек, когда служба ещё не включена. */
public final class App extends Application {
    private static volatile Cfg cfg;

    @Override public void onCreate() {
        super.onCreate();
        Logger.init(getFilesDir());
        // сбой в любом потоке попадает в журнал вместе со стеком — иначе после вылета нечего смотреть
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override public void uncaughtException(Thread t, Throwable e) {
                try { Logger.log("crash", "поток " + t.getName() + ": " + android.util.Log.getStackTraceString(e)); } catch (RuntimeException x) { /* не мешаем штатному вылету */ }
                if (prev != null) prev.uncaughtException(t, e);
            }
        });
        Logger.log("app", "запуск, сборка " + version(this));
        cfg(this);
    }

    /** Номер сборки (растёт с каждой сборкой в CI), например «1.0.57». */
    public static String version(android.content.Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; }
        catch (Exception e) { return "?"; }
    }

    public static synchronized Cfg cfg(android.content.Context c) {
        if (cfg == null) cfg = new Cfg(new FileStore(c.getApplicationContext().getFilesDir()));
        return cfg;
    }
}
