package ru.duckauto.app;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.view.accessibility.AccessibilityEvent;

/**
 * Служба спецвозможностей: читает экран игры, нажимает и листает. Система держит её сама, поэтому, в отличие от
 * скрипта, ничего не нужно «запускать» — включил переключатель один раз.
 */
public final class DuckService extends AccessibilityService {
    static volatile DuckService instance;

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        Logger.log("service", "служба подключена");
        Engine e = Engine.create(this);
        e.panel.show();
        e.foregroundChanged(null);
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        CharSequence p = event.getPackageName();
        if (p == null) return;
        String pkg = p.toString();
        if (pkg.equals(getPackageName())) return;   // окна самого приложения и панели
        Engine e = Engine.get();
        if (e != null) e.foregroundChanged(pkg);
    }

    @Override public void onInterrupt() { /* ничего не делаем: бот остановится по команде пользователя */ }

    @Override public boolean onUnbind(Intent intent) {
        shutdown();
        return super.onUnbind(intent);
    }

    @Override public void onDestroy() {
        shutdown();
        super.onDestroy();
    }

    private void shutdown() {
        if (instance == this) {
            instance = null;
            Engine.destroyCurrent();
            Logger.log("service", "служба отключена");
        }
    }
}
