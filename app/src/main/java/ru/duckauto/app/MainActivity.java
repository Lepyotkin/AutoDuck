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
import android.view.View;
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
    private TextView tvService, tvGame, tvState, tvStats, tvCap;
    private View btnService, btnRestricted, btnPause, btnStop, btnCapOn, btnCapOff;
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
    private void build() {
        LinearLayout col = Ui.screen(this, "Duck Auto", "Кормление уток, реклама и мердж  ·  сборка " + App.version(this));

        LinearLayout c1 = Ui.card(this);
        c1.addView(Ui.text(this, "1. Служба", 13, Ui.SUB, true));
        tvService = Ui.text(this, "", 16, Ui.TEXT, true);
        c1.addView(tvService);
        btnService = Ui.button(this, "Открыть настройки спецвозможностей", Ui.BLUE, new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); }
                catch (RuntimeException e) { Toast.makeText(MainActivity.this, "Откройте: Настройки → Спецвозможности", Toast.LENGTH_LONG).show(); }
            }
        });
        c1.addView(btnService);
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
        c1.addView(btnRestricted);
        col.addView(c1);

        LinearLayout c2 = Ui.card(this);
        c2.addView(Ui.text(this, "2. Игра", 13, Ui.SUB, true));
        tvGame = Ui.text(this, "", 16, Ui.TEXT, true);
        c2.addView(tvGame);
        c2.addView(Ui.button(this, "Выбрать игру", Ui.GRAY, new View.OnClickListener() {
            @Override public void onClick(View v) { pickGame(); }
        }));
        col.addView(c2);

        LinearLayout c3 = Ui.card(this);
        c3.addView(Ui.text(this, "3. Запуск", 13, Ui.SUB, true));
        c3.addView(Ui.button(this, "🍽  Кормление", Ui.GREEN, new View.OnClickListener() {
            @Override public void onClick(View v) { startMode(Bot.FEED); }
        }));
        c3.addView(Ui.button(this, "📺  Реклама", Ui.GREEN, new View.OnClickListener() {
            @Override public void onClick(View v) { startMode(Bot.ADS); }
        }));
        c3.addView(Ui.button(this, "🧩  Мердж", Ui.GREEN, new View.OnClickListener() {
            @Override public void onClick(View v) { startMode(Bot.MERGE); }
        }));
        c3.addView(Ui.button(this, "🎁  Только открывать (без соединений)", Ui.GREEN, new View.OnClickListener() {
            @Override public void onClick(View v) { startMode(Bot.OPEN); }
        }));
        c3.addView(Ui.button(this, "🏆  Турнир: сдавать заказы", Ui.GREEN, new View.OnClickListener() {
            @Override public void onClick(View v) { startMode(Bot.TOUR); }
        }));
        c3.addView(Ui.button(this, "🧹  Упорядочить поле мерджа", Ui.GREEN, new View.OnClickListener() {
            @Override public void onClick(View v) { startMode(Bot.SORT); }
        }));
        c3.addView(Ui.button(this, "🧩  Настроить мердж: поле и предметы", Ui.BLUE, new View.OnClickListener() {
            @Override public void onClick(View v) { startActivity(new Intent(MainActivity.this, MergeActivity.class)); }
        }));
        c3.addView(Ui.button(this, "🔲  Показать панель", Ui.GRAY, new View.OnClickListener() {
            @Override public void onClick(View v) {
                Engine e = Engine.get();
                if (e == null) { Ui.info(MainActivity.this, "Служба выключена", "Сначала включите службу «Duck Auto» в спецвозможностях."); return; }
                e.panel.reopen(true);
                Toast.makeText(MainActivity.this, "Панель вернулась на место", Toast.LENGTH_SHORT).show();
            }
        }));
        tvState = Ui.text(this, "", 13.5f, Ui.TEXT, false);
        tvState.setPadding(0, Ui.dp(this, 8), 0, 0);
        c3.addView(tvState);
        btnPause = Ui.button(this, "⏸ Пауза / ▶ Продолжить", Ui.AMBER, new View.OnClickListener() {
            @Override public void onClick(View v) {
                Engine e = Engine.get();
                if (e == null) return;
                if (e.bot.isPaused()) e.bot.resume(); else e.bot.pause();
            }
        });
        btnStop = Ui.button(this, "■ Остановить", Ui.RED, new View.OnClickListener() {
            @Override public void onClick(View v) {
                Engine e = Engine.get();
                if (e != null) e.bot.stop("остановлено вами");
            }
        });
        c3.addView(btnPause);
        c3.addView(btnStop);
        tvStats = Ui.text(this, "", 13, Ui.SUB, false);
        tvStats.setPadding(0, Ui.dp(this, 6), 0, 0);
        c3.addView(tvStats);
        col.addView(c3);

        LinearLayout c4 = Ui.card(this);
        c4.addView(Ui.text(this, "Снимки экрана (для мерджа и проверки смены карточки)", 13, Ui.SUB, true));
        tvCap = Ui.text(this, "", 14, Ui.TEXT, false);
        c4.addView(tvCap);
        btnCapOn = Ui.button(this, "Разрешить захват экрана", Ui.BLUE, new View.OnClickListener() {
            @Override public void onClick(View v) { askCapture(); }
        });
        btnCapOff = Ui.button(this, "Выключить захват экрана", Ui.GRAY, new View.OnClickListener() {
            @Override public void onClick(View v) {
                startService(new Intent(MainActivity.this, CaptureService.class).setAction(CaptureService.ACTION_STOP));
            }
        });
        c4.addView(btnCapOn);
        c4.addView(btnCapOff);
        col.addView(c4);

        LinearLayout c5 = Ui.card(this);
        c5.addView(Ui.button(this, "⚙  Настройки", Ui.BLUE, new View.OnClickListener() {
            @Override public void onClick(View v) { startActivity(new Intent(MainActivity.this, SettingsActivity.class)); }
        }));
        c5.addView(Ui.button(this, "📋  Журнал", Ui.GRAY, new View.OnClickListener() {
            @Override public void onClick(View v) { showLog(); }
        }));
        col.addView(c5);
    }

    // ---------- обновление ----------
    private void refresh() {
        Engine e = Engine.get();
        boolean on = e != null && DuckService.instance != null;
        tvService.setText(on ? "✔ Служба включена" : "✖ Служба выключена");
        tvService.setTextColor(on ? Ui.GREEN : Ui.RED);
        btnService.setVisibility(on ? View.GONE : View.VISIBLE);
        btnRestricted.setVisibility(on || Build.VERSION.SDK_INT < 33 ? View.GONE : View.VISIBLE);

        String game = cfg.s("gameName"), pkg = cfg.s("gamePkg");
        tvGame.setText(pkg == null ? "Не выбрана (бот работает с тем, что на экране)" : (game != null ? game : pkg));

        boolean run = e != null && e.bot.isRunning();
        btnPause.setVisibility(run ? View.VISIBLE : View.GONE);
        btnStop.setVisibility(run ? View.VISIBLE : View.GONE);
        if (e != null) {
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

        boolean cap = Capture.isOn();
        if (cap) tvCap.setText("✔ Захват включён: мердж работает на полной скорости, а в кормлении бот после свайпа ждёт ровно столько, сколько нужно, и видит конец списка.");
        else if (Build.VERSION.SDK_INT >= 30) tvCap.setText("Захват не включён. Бот использует снимки через спецвозможности — это работает, но медленнее (для мерджа лучше включить захват).");
        else tvCap.setText("Без захвата экрана мердж не работает, а кормление после свайпа ждёт фиксированное время и не видит конец списка уток.");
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
