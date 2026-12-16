package ru.duckauto.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import ru.duckauto.core.Bot;
import ru.duckauto.core.Cfg;

/** Главный экран: включить службу, выбрать игру, запустить режим, посмотреть итоги и журнал. */
public final class MainActivity extends Activity {
    private static final int REQ_CAPTURE = 41, REQ_NOTIF = 42;

    private final Handler h = new Handler(Looper.getMainLooper());
    private Cfg cfg;
    private TextView tvService, tvGame, tvState, tvStats, tvCap, tvBadge, btnPause;
    private View btnService, btnRestricted, btnStop, btnCapOn, btnCapOff;
    private final java.util.Map<String, View> tiles = new java.util.HashMap<>();
    private android.graphics.drawable.GradientDrawable heroBg;   // рамка карточки «Сейчас» меняет цвет: идёт / пауза / ждёт
    private int heroState = -1;
    private boolean resumed;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!resumed) return;
            refresh();
            h.postDelayed(this, 1000);
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        cfg = App.cfg(this);
        build();
        if (!cfg.b("onboarded")) {
            cfg.set("onboarded", Boolean.TRUE);
            Ui.info(this, "Как это работает",
                "1. Включите службу «Duck Auto» в спецвозможностях — один раз.\n" +
                "2. Выберите игру (Telegram с мини-приложением).\n" +
                "3. Нажмите нужный режим. Игра откроется, поверх неё появится панель с кнопками ▶ ⏸ ■.\n\n" +
                "Бот читает текст на экране и нажимает за вас. Он не лезет в саму игру и ничего не отправляет в сеть.");
        }
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        refresh();
        h.postDelayed(tick, 1000);
    }

    @Override protected void onPause() {
        resumed = false;
        h.removeCallbacks(tick);
        super.onPause();
    }

    // ---------- построение ----------
    private int dp(float v) { return Ui.dp(this, v); }

    /** Ряд «значок · название и пояснение · кнопки» внутри карточки. */
    private LinearLayout line(View lead, TextView title, TextView sub, View... actions) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(6), 0, dp(6));
        if (lead != null) r.addView(lead);
        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.addView(title);
        if (sub != null) mid.addView(sub);
        r.addView(mid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        for (View a : actions) r.addView(a);
        return r;
    }

    /** Небольшая кнопка справа в ряду. */
    private TextView side(String text, int variant, View.OnClickListener l) {
        TextView v = Ui.button(this, text, variant, l);
        v.setMinHeight(dp(40));
        v.setPadding(dp(14), dp(8), dp(14), dp(8));
        v.setTextSize(14);
        v.setLayoutParams(Ui.lp(this, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 10, 0, 0, 0));
        return v;
    }

    private View tile(final String mode, String icon, int tint, String title, String sub) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setPadding(dp(14), dp(14), dp(14), dp(12));
        t.setMinimumHeight(dp(116));
        t.addView(Ui.iconBox(this, icon, tint, 42, 21, 13));
        TextView ti = Ui.text(this, title, 15.5f, Ui.TEXT, true);
        ti.setPadding(0, dp(10), 0, dp(1));
        t.addView(ti);
        t.addView(Ui.text(this, sub, 12, Ui.SUB, false));
        t.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { startMode(mode); }
        });
        t.setLayoutParams(Ui.share(this, 4, 4, 4, 4));
        tiles.put(mode, t);
        return t;
    }

    /** Рамка плитки: жёлтая у режима, который запускает кнопка ▶ на панели. */
    private void markMode() {
        String cur = cfg.s("mode");
        float r = dp(18);
        for (java.util.Map.Entry<String, View> en : tiles.entrySet()) {
            boolean on = en.getKey().equals(cur);
            en.getValue().setBackground(Ui.ripple(Ui.shape(Ui.CARD, r, on ? Ui.BRAND : Ui.LINE, on ? dp(2) : dp(1)), r, Ui.PRESS));
        }
    }

    private void build() {
        LinearLayout col = Ui.page(this);

        // шапка: значок, название, состояние службы
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(2), 0, dp(2), dp(8));
        top.addView(Ui.iconBox(this, "🦆", Ui.TINT_AMBER, 48, 26, 15));
        LinearLayout names = new LinearLayout(this);
        names.setOrientation(LinearLayout.VERTICAL);
        names.setPadding(dp(12), 0, dp(8), 0);
        names.addView(Ui.title(this, "Duck Auto", 22, Ui.TEXT));
        names.addView(Ui.text(this, "сборка " + App.version(this), 12.5f, Ui.SUB, false));
        top.addView(names, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        tvBadge = Ui.pill(this, "", Ui.TINT_RED, Ui.RED_TX, 12.5f);
        top.addView(tvBadge);
        col.addView(top);

        // «Сейчас»: что делает бот; пауза и стоп — только пока он работает
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        heroBg = Ui.gradient(Ui.HERO_1, Ui.HERO_2, dp(20), 0x26FFFFFF, Math.max(1, dp(1)));
        hero.setBackground(heroBg);
        hero.setPadding(dp(18), dp(16), dp(18), dp(16));
        hero.setLayoutParams(Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 4, 0, 4));
        TextView now = Ui.text(this, "СЕЙЧАС", 11.5f, Ui.BRAND, true);
        now.setLetterSpacing(0.1f);
        hero.addView(now);
        tvState = Ui.text(this, "", 17, Color.WHITE, true);
        tvState.setPadding(0, dp(4), 0, 0);
        hero.addView(tvState);
        tvStats = Ui.text(this, "", 12.5f, 0xB8FFFFFF, false);
        tvStats.setPadding(0, dp(6), 0, 0);
        hero.addView(tvStats);
        LinearLayout ctl = new LinearLayout(this);
        ctl.setOrientation(LinearLayout.HORIZONTAL);
        btnPause = Ui.button(this, "⏸  Пауза", Ui.AMBER, new View.OnClickListener() {
            @Override public void onClick(View v) {
                Engine e = Engine.get();
                if (e == null) return;
                if (e.bot.isPaused()) e.bot.resume(); else e.bot.pause();
            }
        });
        btnPause.setLayoutParams(Ui.share(this, 0, 12, 6, 0));
        btnStop = Ui.button(this, "■  Остановить", Ui.RED, new View.OnClickListener() {
            @Override public void onClick(View v) {
                Engine e = Engine.get();
                if (e != null) e.bot.stop("остановлено вами");
            }
        });
        btnStop.setLayoutParams(Ui.share(this, 6, 12, 0, 0));
        ctl.addView(btnPause);
        ctl.addView(btnStop);
        hero.addView(ctl);
        col.addView(hero);

        // режимы
        col.addView(Ui.label(this, "Запуск"));
        String[][] modes = {
            {Bot.FEED, "🍽", "Кормление", "Утки по списку", "3A2F12"},
            {Bot.ADS, "📺", "Реклама", "Награды за просмотр", "1D2B4D"},
            {Bot.MERGE, "🧩", "Мердж", "Соединять предметы", "16352A"},
            {Bot.TOUR, "🏆", "Турнир", "Сдавать заказы", "3D2716"},
            {Bot.OPEN, "🎁", "Открывать", "Только сундуки", "3A1D31"},
            {Bot.SORT, "🧹", "Порядок", "Упорядочить поле", "2A2548"},
        };
        for (int i = 0; i < modes.length; i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setLayoutParams(Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, -4, 0, -4, 0));
            for (int k = i; k < i + 2; k++) {
                String[] m = modes[k];
                row.addView(tile(m[0], m[1], 0xFF000000 | Integer.parseInt(m[4], 16), m[2], m[3]));
            }
            col.addView(row);
        }

        // подготовка: служба, игра, захват экрана
        col.addView(Ui.label(this, "Подготовка"));
        LinearLayout prep = Ui.card(this);
        prep.setPadding(dp(16), dp(8), dp(16), dp(8));

        tvService = Ui.text(this, "", 12.5f, Ui.SUB, false);
        btnService = side("Включить", Ui.GREEN, new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); }
                catch (RuntimeException e) { Toast.makeText(MainActivity.this, "Откройте: Настройки → Спецвозможности", Toast.LENGTH_LONG).show(); }
            }
        });
        prep.addView(line(null, Ui.text(this, "Служба спецвозможностей", 15.5f, Ui.TEXT, true), tvService, btnService));
        btnRestricted = Ui.button(this, "Переключатель серый? Что делать", Ui.GRAY, new View.OnClickListener() {
            @Override public void onClick(View v) {
                new AlertDialog.Builder(MainActivity.this)
                    .setTitle("Ограниченные настройки")
                    .setMessage("Если приложение установлено из файла, Android 13+ блокирует включение службы.\n\n" +
                        "Откройте «Сведения о приложении» → меню ⋮ в углу → «Разрешить ограниченные настройки». " +
                        "После этого вернитесь и включите «Duck Auto» в спецвозможностях.")
                    .setPositiveButton("Сведения о приложении", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int w) {
                            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
                        }
                    })
                    .setNegativeButton("Закрыть", null)
                    .show();
            }
        });
        prep.addView(btnRestricted);
        prep.addView(Ui.divider(this));

        tvGame = Ui.text(this, "", 12.5f, Ui.SUB, false);
        prep.addView(line(null, Ui.text(this, "Игра", 15.5f, Ui.TEXT, true), tvGame, side("Выбрать", Ui.GRAY, new View.OnClickListener() {
            @Override public void onClick(View v) { pickGame(); }
        })));
        prep.addView(Ui.divider(this));

        tvCap = Ui.text(this, "", 12.5f, Ui.SUB, false);
        btnCapOn = side("Включить", Ui.BLUE, new View.OnClickListener() {
            @Override public void onClick(View v) { askCapture(); }
        });
        btnCapOff = side("Выключить", Ui.GRAY, new View.OnClickListener() {
            @Override public void onClick(View v) {
                startService(new Intent(MainActivity.this, CaptureService.class).setAction(CaptureService.ACTION_STOP));
            }
        });
        prep.addView(line(null, Ui.text(this, "Захват экрана", 15.5f, Ui.TEXT, true), tvCap, btnCapOn, btnCapOff));
        col.addView(prep);

        // остальное
        col.addView(Ui.label(this, "Ещё"));
        LinearLayout r1 = Ui.pair(this);
        r1.addView(Ui.half(this, "🧩  Настроить мердж", Ui.BLUE, new View.OnClickListener() {
            @Override public void onClick(View v) { startActivity(new Intent(MainActivity.this, MergeActivity.class)); }
        }));
        r1.addView(Ui.half(this, "⚙  Настройки", Ui.BLUE, new View.OnClickListener() {
            @Override public void onClick(View v) { startActivity(new Intent(MainActivity.this, SettingsActivity.class)); }
        }));
        col.addView(r1);
        LinearLayout r2 = Ui.pair(this);
        r2.addView(Ui.half(this, "🔲  Показать панель", Ui.GRAY, new View.OnClickListener() {
            @Override public void onClick(View v) {
                Engine e = Engine.get();
                if (e == null) { Ui.info(MainActivity.this, "Служба выключена", "Сначала включите службу «Duck Auto» в спецвозможностях."); return; }
                e.panel.reopen(true);
                Toast.makeText(MainActivity.this, "Панель вернулась на место", Toast.LENGTH_SHORT).show();
            }
        }));
        r2.addView(Ui.half(this, "📋  Журнал", Ui.GRAY, new View.OnClickListener() {
            @Override public void onClick(View v) { showLog(); }
        }));
        col.addView(r2);
    }

    // ---------- обновление ----------
    private void refresh() {
        Engine e = Engine.get();
        boolean on = e != null && DuckService.instance != null;
        tvBadge.setText(on ? "●  Служба вкл." : "●  Служба выкл.");
        tvBadge.setTextColor(on ? Ui.GREEN_TX : Ui.RED_TX);
        tvBadge.setBackground(Ui.round(on ? Ui.TINT_GREEN : Ui.TINT_RED, Ui.dp(this, 100)));
        tvService.setText(on ? "Включена — бот может нажимать за вас" : "Выключена — включите «Duck Auto» в спецвозможностях");
        tvService.setTextColor(on ? Ui.GREEN_TX : Ui.RED_TX);
        btnService.setVisibility(on ? View.GONE : View.VISIBLE);
        btnRestricted.setVisibility(on || Build.VERSION.SDK_INT < 33 ? View.GONE : View.VISIBLE);

        String game = cfg.s("gameName"), pkg = cfg.s("gamePkg");
        tvGame.setText(pkg == null ? "Не выбрана — бот работает с тем, что на экране" : (game != null ? game : pkg));

        boolean run = e != null && e.bot.isRunning();
        int hs = !run ? 0 : e.bot.isPaused() ? 2 : 1;
        if (hs != heroState) {
            heroState = hs;
            heroBg.setStroke(hs == 0 ? Math.max(1, dp(1)) : dp(2), hs == 0 ? 0x26FFFFFF : hs == 1 ? Ui.RUN : Ui.BRAND);
        }
        btnPause.setVisibility(run ? View.VISIBLE : View.GONE);
        btnStop.setVisibility(run ? View.VISIBLE : View.GONE);
        if (e != null) {
            btnPause.setText(e.bot.isPaused() ? "▶  Продолжить" : "⏸  Пауза");
            String st = e.bot.status();
            tvState.setText(st.length() == 0 ? "Готов к запуску" : st);
            Bot.Stats s = e.bot.stats;
            StringBuilder b = new StringBuilder();
            if (s.ducks > 0) b.append("За запуск: уток ").append(s.ducks).append(", кликов ").append(s.clicks)
                .append(", накормлено ").append(s.fed).append(", пропущено ").append(s.skipped + s.expensive + s.sale + s.breed);
            if (s.adsClaimed > 0) { if (b.length() > 0) b.append('\n'); b.append("Наград за рекламу: ").append(s.adsClaimed); }
            if (s.merges > 0) { if (b.length() > 0) b.append('\n'); b.append("Соединений в мердже: ").append(s.merges); }
            if (s.swaps > 0) { if (b.length() > 0) b.append('\n'); b.append("Перестановок на поле: ").append(s.swaps); }
            if (b.length() > 0) b.append('\n');
            b.append("За всё время: кликов ").append(cfg.l("totalClicks")).append(", реклам ").append(cfg.l("totalAds"));
            tvStats.setText(b.toString());
        } else {
            tvState.setText("Включите службу, чтобы запускать бота");
            tvStats.setText("");
        }
        markMode();

        boolean cap = Capture.isOn();
        tvCap.setTextColor(cap ? Ui.GREEN_TX : Ui.SUB);
        if (cap) tvCap.setText("Включён — мердж на полной скорости, кормление видит конец списка");
        else if (Build.VERSION.SDK_INT >= 30) tvCap.setText("Не включён — снимки через спецвозможности, медленнее. Для мерджа лучше включить");
        else tvCap.setText("Без захвата мердж не работает, а кормление ждёт фиксированное время и не видит конец списка");
        btnCapOn.setVisibility(cap ? View.GONE : View.VISIBLE);
        btnCapOff.setVisibility(cap ? View.VISIBLE : View.GONE);
    }

    // ---------- запуск ----------
    private void startMode(final String mode) {
        final Engine e = Engine.get();
        if (e == null) {
            Ui.info(this, "Служба выключена", "Сначала включите службу «Duck Auto» в спецвозможностях (кнопка выше).");
            return;
        }
        String p = e.problem(mode);
        if (p != null) {
            if (Bot.isMergeLike(mode)) {
                final String msg = p;
                new AlertDialog.Builder(this).setTitle("Нужна настройка").setMessage(msg)
                    .setPositiveButton("Настроить мердж", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int w) { startActivity(new Intent(MainActivity.this, MergeActivity.class)); }
                    })
                    .setNegativeButton("Закрыть", null).show();
            } else Ui.info(this, "Нужна настройка", p);
            return;
        }
        cfg.set("mode", mode);
        String pkg = cfg.s("gamePkg");
        Intent launch = pkg == null ? null : getPackageManager().getLaunchIntentForPackage(pkg);
        String hint = Bot.ADS.equals(mode) ? "Бот сам откроет «Задания» → «Реклама»."
            
            : Bot.TOUR.equals(mode) ? "Откройте экран мерджа с полосой заказов — бот будет нажимать «СДАТЬ» и подбирать недостающие предметы."
            : Bot.isMergeLike(mode) ? "Откройте экран мерджа — бот начнёт через пару секунд."
            : "Откройте экран кормления уток — бот начнёт через пару секунд.";
        Toast.makeText(this, hint, Toast.LENGTH_LONG).show();
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            startActivity(launch);
        } else {
            moveTaskToBack(true);
        }
        h.postDelayed(new Runnable() {
            @Override public void run() {
                String err = e.start(mode);
                if (err != null) Toast.makeText(MainActivity.this, err, Toast.LENGTH_LONG).show();
            }
        }, 3000);
    }

    // ---------- выбор игры ----------
    private void pickGame() {
        final PackageManager pm = getPackageManager();
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> all = pm.queryIntentActivities(i, 0);
        final List<String[]> apps = new ArrayList<>();   // {название, пакет}
        for (ResolveInfo r : all) {
            String pkg = r.activityInfo.packageName;
            if (pkg.equals(getPackageName())) continue;
            apps.add(new String[]{String.valueOf(r.loadLabel(pm)), pkg});
        }
        Collections.sort(apps, new Comparator<String[]>() {
            @Override public int compare(String[] a, String[] b) { return a[0].compareToIgnoreCase(b[0]); }
        });
        String[] labels = new String[apps.size()];
        for (int k = 0; k < labels.length; k++) labels[k] = apps.get(k)[0];
        new AlertDialog.Builder(this)
            .setTitle("Где открыта игра?")
            .setItems(labels, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int which) {
                    cfg.set("gameName", apps.get(which)[0]);
                    cfg.set("gamePkg", apps.get(which)[1]);
                    refresh();
                }
            })
            .setNeutralButton("Не выбирать", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    cfg.set("gamePkg", null);
                    cfg.set("gameName", null);
                    refresh();
                }
            })
            .setNegativeButton("Отмена", null)
            .show();
    }

    // ---------- захват экрана ----------
    private void askCapture() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, REQ_NOTIF);   // продолжим в onRequestPermissionsResult
            return;
        }
        MediaProjectionManager m = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        startActivityForResult(m.createScreenCaptureIntent(), REQ_CAPTURE);
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code == REQ_NOTIF) {
            MediaProjectionManager m = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            startActivityForResult(m.createScreenCaptureIntent(), REQ_CAPTURE);   // уведомление необязательно — захват работает и без него
        }
    }

    @Override protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (req == REQ_CAPTURE && result == RESULT_OK && data != null) {
            Intent s = new Intent(this, CaptureService.class).putExtra(CaptureService.EXTRA_CODE, result).putExtra(CaptureService.EXTRA_DATA, data);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(s); else startService(s);
            h.postDelayed(new Runnable() {
                @Override public void run() { refresh(); }
            }, 800);
        }
    }

    // ---------- журнал ----------
    private void showLog() {
        final String text = Logger.read();
        TextView t = Ui.text(this, text.length() == 0 ? "Журнал пуст." : text, 11.5f, Ui.TEXT, false);
        t.setTypeface(android.graphics.Typeface.MONOSPACE);
        t.setTextIsSelectable(true);
        t.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 14), Ui.dp(this, 8));
        ScrollView sv = new ScrollView(this);
        sv.addView(t);
        new AlertDialog.Builder(this)
            .setTitle("Журнал")
            .setView(sv)
            .setPositiveButton("Копировать", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    ((ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Duck Auto", text));
                    Toast.makeText(MainActivity.this, "Скопировано", Toast.LENGTH_SHORT).show();
                }
            })
            .setNeutralButton("Очистить", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) { Logger.clear(); }
            })
            .setNegativeButton("Закрыть", null)
            .show();
    }
}
