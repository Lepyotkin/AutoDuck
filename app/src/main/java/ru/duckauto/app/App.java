package ru.duckauto.app;

import android.app.Application;

import ru.duckauto.core.Cfg;

/** Приложение: общий конфиг. Он нужен и экрану настроек, когда служба ещё не включена. */
public final class App extends Application {
    private static volatile Cfg cfg;

    @Override public void onCreate() {
        super.onCreate();
        Logger.init(getFilesDir());
        cfg(this);
    }

    public static synchronized Cfg cfg(android.content.Context c) {
        if (cfg == null) cfg = new Cfg(new FileStore(c.getApplicationContext().getFilesDir()));
        return cfg;
    }
}
