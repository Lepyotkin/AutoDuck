package ru.duckauto.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

import ru.duckauto.core.Bot;
import ru.duckauto.core.Cfg;
import ru.duckauto.core.Frame;
import ru.duckauto.core.Merge;
import ru.duckauto.core.Types.Zone;

/**
 * Настройка мерджа: поле (область и число ячеек), предметы (снять с экрана и назвать), проверка, запуск.
 * Предметы собираются сразу все: бот снимает поле, группирует одинаковые ячейки и показывает по одной картинке на вид —
 * остаётся только назвать и сказать, соединять или не трогать.
 */
public final class MergeActivity extends Activity {
    /** Группа одинаковых неопознанных ячеек с миниатюрой. */
    static final class Cand {
        int[] sig;
        int count;
        Bitmap thumb;
    }

    private final Handler h = new Handler(Looper.getMainLooper());
    private Cfg cfg;
    private LinearLayout col;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        cfg = App.cfg(this);
        col = Ui.screen(this, "Мердж", "Поле, предметы и проверка");
    }

    @Override protected void onResume() {
        super.onResume();
        render();
        Engine e = Engine.get();
        if (e != null && e.report != null) {
            String r = e.report;
            e.report = null;
            showReport(r);
        }
    }

    // ---------- экран ----------
    private void render() {
        while (col.getChildCount() > 2) col.removeViewAt(2);
        Engine e = Engine.get();

        // 1. поле
        LinearLayout c1 = Ui.card(this);
        c1.addView(Ui.text(this, "1. Поле", 13, Ui.SUB, true));
        Zone z = cfg.zone("mRegion");
        c1.addView(Ui.text(this, z == null ? "Не задано" : "Область: " + Math.round(z.x1 * 100) + "–" + Math.round(z.x2 * 100) + "% × " +
            Math.round(z.y1 * 100) + "–" + Math.round(z.y2 * 100) + "%, сетка " + cfg.i("mCols") + " × " + cfg.i("mRows"), 15.5f, Ui.TEXT, false));
        c1.addView(Ui.button(this, "Обвести поле на экране игры", Ui.BLUE, new View.OnClickListener() {
            @Override public void onClick(View v) { pickField(); }
        }));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(half("Столбцов: " + cfg.i("mCols"), new View.OnClickListener() {
            @Override public void onClick(View v) { number("mCols", "Столбцов в сетке", "Сколько ячеек по горизонтали", 1, 30); }
        }));
        row.addView(half("Строк: " + cfg.i("mRows"), new View.OnClickListener() {
            @Override public void onClick(View v) { number("mRows", "Строк в сетке", "Сколько ячеек по вертикали", 1, 30); }
        }));
        c1.addView(row);
        c1.addView(Ui.button(this, "Показать сетку на экране игры", Ui.GRAY, new View.OnClickListener() {
            @Override public void onClick(View v) { showGrid(); }
        }));
        c1.addView(Ui.text(this, "Обводите только сетку с ячейками — без очереди, кнопок и рамки. Ячейки должны лечь ровно: проверьте кнопкой «Показать сетку».", 12.5f, Ui.SUB, false));
        col.addView(c1);

        // 2. предметы
        List<Merge.MItem> items = Merge.load(cfg);
        int n = 0, sm = 0;
        for (Merge.MItem it : items) { if (it.empty()) continue; n++; if (it.merges()) sm++; }
        LinearLayout c2 = Ui.card(this);
        c2.addView(Ui.text(this, "2. Предметы", 13, Ui.SUB, true));
        c2.addView(Ui.text(this, n == 0 ? "Пока нет ни одного. Нажмите «Снять поле» — бот найдёт все виды предметов на экране." :
            "Видов: " + n + ", соединяются: " + sm + ". Порядок в списке — приоритет: верхние соединяются первыми.", 14, Ui.TEXT, false));
        c2.addView(Ui.button(this, "📷  Снять поле и найти предметы", Ui.GREEN, new View.OnClickListener() {
            @Override public void onClick(View v) { snapField(); }
        }));
        col.addView(c2);

        // найденные на поле, но ещё не названные
        List<Cand> cands = e != null ? e.cands : null;
        if (cands != null && !cands.isEmpty()) {
            LinearLayout c3 = Ui.card(this);
            c3.addView(Ui.text(this, "Найдено на поле — что это?", 13, Ui.SUB, true));
            c3.addView(Ui.text(this, "Одинаковые ячейки собраны вместе. Нажмите на картинку, чтобы назвать предмет или отметить пустую клетку.", 12.5f, Ui.SUB, false));
            for (final Cand k : new ArrayList<>(cands)) c3.addView(candRow(k));
            c3.addView(Ui.button(this, "Все найденные — как «соединять»", Ui.GRAY, new View.OnClickListener() {
                @Override public void onClick(View v) { addAll(); }
            }));
            col.addView(c3);
        }

        if (!items.isEmpty()) {
            LinearLayout c4 = Ui.card(this);
            c4.addView(Ui.text(this, "Список предметов", 13, Ui.SUB, true));
            for (int i = 0; i < items.size(); i++) c4.addView(itemRow(items.get(i), i, items.size()));
            col.addView(c4);
        }

        // 3. проверка и запуск
        LinearLayout c5 = Ui.card(this);
        c5.addView(Ui.text(this, "3. Проверка и запуск", 13, Ui.SUB, true));
        c5.addView(Ui.button(this, "🔍  Что видит бот сейчас", Ui.GRAY, new View.OnClickListener() {
            @Override public void onClick(View v) { checkField(); }
        }));
        c5.addView(Ui.button(this, "🧩  Запустить мердж", Ui.GREEN, new View.OnClickListener() {
            @Override public void onClick(View v) { startMerge(); }
        }));
        c5.addView(Ui.text(this, "Скорость, пачки жестов, стоп по условиям — в «Настройки» → «Мердж». Для работы нужен захват экрана (главный экран) либо Android 11+.", 12.5f, Ui.SUB, false));
        col.addView(c5);
    }

    private TextView half(String t, View.OnClickListener l) {
        TextView v = Ui.button(this, t, Ui.GRAY, l);
        v.setLayoutParams(Ui.lp(this, 0, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 4, 4, 4));
        ((LinearLayout.LayoutParams) v.getLayoutParams()).weight = 1;
        return v;
    }

    private TextView small(String t, int bg, View.OnClickListener l) {
        TextView v = Ui.text(this, t, 15, Color.WHITE, true);
        v.setGravity(Gravity.CENTER);
        v.setBackground(Ui.round(bg, Ui.dp(this, 8)));
        v.setPadding(Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 6));
        v.setOnClickListener(l);
        v.setLayoutParams(Ui.lp(this, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 3, 0, 0, 0));
        return v;
    }

    private ImageView thumbView(Bitmap bmp) {
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setBackgroundColor(0xFF2A2A33);
        if (bmp != null) iv.setImageBitmap(bmp);
        iv.setLayoutParams(Ui.lp(this, Ui.dp(this, 56), Ui.dp(this, 56), 0, 0, 10, 0));
        return iv;
    }

    private View candRow(final Cand k) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        r.addView(thumbView(k.thumb));
        TextView t = Ui.text(this, "× " + k.count + " на поле", 15.5f, Ui.TEXT, false);
        r.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        r.addView(small("Назвать", Ui.BLUE, new View.OnClickListener() {
            @Override public void onClick(View v) { nameCand(k); }
        }));
        return r;
    }

    private View itemRow(final Merge.MItem it, final int pos, int total) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        r.addView(thumbView(loadThumb(it.id)));
        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.addView(Ui.text(this, it.name, 15.5f, Ui.TEXT, true));
        String sub = it.empty() ? "пустая клетка" : it.merges() ? "соединяется" : "не трогать";
        if (it.stopAt > 0) sub += " · стоп при ≥ " + it.stopAt;
        mid.addView(Ui.text(this, sub + " · образцов: " + it.sigs.size(), 12.5f, Ui.SUB, false));
        r.addView(mid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (pos > 0) r.addView(small("↑", Ui.GRAY, new View.OnClickListener() {
            @Override public void onClick(View v) { Merge.move(cfg, it.id, -1); render(); }
        }));
        if (pos < total - 1) r.addView(small("↓", Ui.GRAY, new View.OnClickListener() {
            @Override public void onClick(View v) { Merge.move(cfg, it.id, 1); render(); }
        }));
        r.addView(small("✎", Ui.BLUE, new View.OnClickListener() {
            @Override public void onClick(View v) { itemMenu(it.id); }
        }));
        return r;
    }

    // ---------- миниатюры ----------
    private File thumbFile(String id) {
        File d = new File(getFilesDir(), "mthumb");
        if (!d.exists()) d.mkdirs();
        return new File(d, id + ".png");
    }

    private Bitmap loadThumb(String id) {
        try {
            File f = thumbFile(id);
            return f.exists() ? BitmapFactory.decodeFile(f.getAbsolutePath()) : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private void saveThumb(String id, Bitmap b) {
        if (b == null) return;
        try {
            FileOutputStream o = new FileOutputStream(thumbFile(id));
            try { b.compress(Bitmap.CompressFormat.PNG, 100, o); } finally { o.close(); }
        } catch (java.io.IOException | RuntimeException e) {
            Logger.log("merge", "миниатюра не сохранена: " + e);
        }
    }

    // ---------- поле ----------
    private void number(final String key, String title, String hint, int min, int max) {
        Ui.inputNumber(this, title, hint, cfg.d(key), min, max, true, new Ui.NumberResult() {
            @Override public void done(double v) { cfg.set(key, Double.valueOf(v)); render(); }
        });
    }

    private void pickField() {
        final Engine e = Engine.get();
        if (e == null) { Ui.info(this, "Служба выключена", "Включите службу «Duck Auto» на главном экране."); return; }
        moveTaskToBack(true);
        e.picker.pickZone("Откройте экран мерджа и обведите всё игровое поле — только сетку с ячейками.", new Picker.Result() {
            @Override public void done(double[] v) {
                if (v != null) cfg.setZone("mRegion", v[0], v[1], v[2], v[3]);
                comeBack(v != null ? "Поле сохранено" : "Отменено");
            }
        });
    }

    private void showGrid() {
        final Engine e = Engine.get();
        Zone z = cfg.zone("mRegion");
        if (e == null) { Ui.info(this, "Служба выключена", "Включите службу «Duck Auto» на главном экране."); return; }
        if (z == null) { Ui.info(this, "Поле не задано", "Сначала обведите поле."); return; }
        Toast.makeText(this, "Откройте экран мерджа — сетка покажется на 6 секунд", Toast.LENGTH_LONG).show();
        moveTaskToBack(true);
        e.picker.showGrid(new double[]{z.x1, z.y1, z.x2, z.y2}, Math.max(1, cfg.i("mRows")), Math.max(1, cfg.i("mCols")), 6000);
    }

    private void comeBack(String msg) {
        Engine e = Engine.get();
        if (e == null) return;
        if (msg != null) e.dev.toast(msg);
        try {
            Intent i = new Intent(e.svc, MergeActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            e.svc.startActivity(i);
        } catch (RuntimeException ex) { /* система не разрешила — пользователь вернётся сам */ }
    }

    // ---------- снять поле ----------
    private interface FrameJob { void run(Engine e, Frame f); }

    /** Показывает подсказку с кнопкой; после нажатия убирает её, снимает экран и выполняет работу в фоне. */
    private void withFrame(final String hint, final String button, final FrameJob job) {
        final Engine e = Engine.get();
        if (e == null) { Ui.info(this, "Служба выключена", "Включите службу «Duck Auto» на главном экране."); return; }
        if (cfg.zone("mRegion") == null) { Ui.info(this, "Поле не задано", "Сначала обведите поле (шаг 1)."); return; }
        String pkg = cfg.s("gamePkg");
        Intent launch = pkg == null ? null : getPackageManager().getLaunchIntentForPackage(pkg);
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            startActivity(launch);
        } else moveTaskToBack(true);
        h.postDelayed(new Runnable() {
            @Override public void run() {
                e.picker.confirm(hint, button, new Picker.Result() {
                    @Override public void done(double[] v) {
                        if (v == null) { comeBack("Отменено"); return; }
                        new Thread(new Runnable() {
                            @Override public void run() {
                                try {
                                    Thread.sleep(450);   // подсказка успела исчезнуть с экрана
                                    Frame f = e.dev.frame();
                                    if (f == null) {
                                        e.dev.toast("Снимок экрана недоступен. Включите «Разрешить захват экрана» на главном экране");
                                        comeBack(null);
                                        return;
                                    }
                                    job.run(e, f);
                                } catch (Exception ex) {
                                    Logger.log("merge", "снимок: " + ex);
                                    e.dev.toast("Не получилось: " + ex);
                                }
                                comeBack(null);
                            }
                        }, "duckauto-snap").start();
                    }
                });
            }
        }, launch != null ? 1800 : 600);
    }

    private void snapField() {
        withFrame("Откройте экран мерджа так, чтобы на поле были предметы всех видов (и пустые клетки), и нажмите «Снять».", "📷 Снять", new FrameJob() {
            @Override public void run(Engine e, Frame f) {
                List<Merge.Cand> found = e.bot.merge.collect(f);
                List<Cand> out = new ArrayList<>();
                for (Merge.Cand c : found) {
                    Cand k = new Cand();
                    k.sig = c.sig;
                    k.count = c.count;
                    Frame.Crop cr = f.crop(c.x1, c.y1, c.x2, c.y2);
                    int[] px = new int[cr.px.length];
                    for (int i = 0; i < px.length; i++) px[i] = 0xFF000000 | cr.px[i];
                    k.thumb = Bitmap.createBitmap(px, cr.w, cr.h, Bitmap.Config.ARGB_8888);
                    out.add(k);
                }
                e.cands = out;
                e.dev.toast(out.isEmpty() ? "Новых предметов не найдено — всё на поле уже известно" : "Найдено видов: " + out.size());
            }
        });
    }

    private void checkField() {
        if (Merge.load(cfg).isEmpty()) { Ui.info(this, "Нет предметов", "Сначала снимите поле и добавьте предметы."); return; }
        withFrame("Откройте экран мерджа и нажмите «Проверить» — бот покажет, как он видит поле.", "🔍 Проверить", new FrameJob() {
            @Override public void run(Engine e, Frame f) {
                e.report = e.bot.merge.describe(f);
                Logger.log("merge", "проверка поля:\n" + e.report);
            }
        });
    }

    private void showReport(String text) {
        TextView t = Ui.text(this, text, 13, Ui.TEXT, false);
        t.setTypeface(Typeface.MONOSPACE);
        t.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 8));
        ScrollView sv = new ScrollView(this);
        sv.addView(t);
        new AlertDialog.Builder(this)
            .setTitle("Что видит бот")
            .setView(sv)
            .setPositiveButton("Понятно", null)
            .show();
    }

    // ---------- названия ----------
    private void nameCand(final Cand k) {
        final List<Merge.MItem> items = Merge.load(cfg);
        final List<String> labels = new ArrayList<>();
        labels.add("Новый предмет — соединять");
        labels.add("Новый предмет — не трогать");
        labels.add("Пустая клетка");
        labels.add("Ещё один образец уже добавленного…");
        new AlertDialog.Builder(this)
            .setTitle("Что это?")
            .setItems(labels.toArray(new String[0]), new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int which) {
                    if (which == 0) askName(k, Merge.MERGE);
                    else if (which == 1) askName(k, Merge.SKIP);
                    else if (which == 2) addEmpty(k);
                    else sampleOf(k, items);
                }
            })
            .setNegativeButton("Отмена", null)
            .show();
    }

    private void askName(final Cand k, final String mode) {
        final EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_TEXT);
        e.setText("Предмет " + (Merge.load(cfg).size() + 1));
        e.setSelectAllOnFocus(true);
        new AlertDialog.Builder(this)
            .setTitle("Название предмета")
            .setView(e)
            .setPositiveButton("Готово", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    String name = e.getText().toString().trim();
                    addNew(k, name.length() == 0 ? "Предмет" : name, mode);
                    render();
                }
            })
            .setNegativeButton("Отмена", null)
            .show();
    }

    private void addNew(Cand k, String name, String mode) {
        Merge.MItem it = Merge.addItem(cfg, name, mode, k.sig);
        saveThumb(it.id, k.thumb);
        dropCand(k);
    }

    private void addEmpty(Cand k) {
        for (Merge.MItem it : Merge.load(cfg)) {
            if (it.empty()) { Merge.addSample(cfg, it.id, k.sig); dropCand(k); render(); return; }
        }
        addNew(k, "Пустая клетка", Merge.EMPTY);
        render();
    }

    private void sampleOf(final Cand k, final List<Merge.MItem> items) {
        final List<Merge.MItem> list = new ArrayList<>();
        for (Merge.MItem it : items) if (!it.empty()) list.add(it);
        if (list.isEmpty()) { Toast.makeText(this, "Пока нет добавленных предметов", Toast.LENGTH_SHORT).show(); return; }
        String[] names = new String[list.size()];
        for (int i = 0; i < names.length; i++) names[i] = list.get(i).name;
        new AlertDialog.Builder(this)
            .setTitle("Чей это образец?")
            .setItems(names, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int which) {
                    Merge.addSample(cfg, list.get(which).id, k.sig);
                    dropCand(k);
                    render();
                }
            })
            .setNegativeButton("Отмена", null)
            .show();
    }

    private void addAll() {
        Engine e = Engine.get();
        if (e == null || e.cands == null) return;
        int n = Merge.load(cfg).size();
        for (Cand k : new ArrayList<>(e.cands)) addNew(k, "Предмет " + (++n), Merge.MERGE);
        render();
        Toast.makeText(this, "Добавлено. Переименуйте предметы и отметьте пустые клетки — кнопка ✎", Toast.LENGTH_LONG).show();
    }

    private void dropCand(Cand k) {
        Engine e = Engine.get();
        if (e != null && e.cands != null) {
            List<Cand> l = new ArrayList<>(e.cands);
            l.remove(k);
            e.cands = l;
        }
    }

    // ---------- правка предмета ----------
    private interface Edit { void apply(Merge.MItem it); }

    private void modify(String id, Edit ed) {
        List<Merge.MItem> items = Merge.load(cfg);
        for (Merge.MItem it : items) if (it.id.equals(id)) { ed.apply(it); break; }
        Merge.save(cfg, items);
        render();
    }

    private Merge.MItem find(String id) {
        for (Merge.MItem it : Merge.load(cfg)) if (it.id.equals(id)) return it;
        return null;
    }

    private void itemMenu(final String id) {
        final Merge.MItem it = find(id);
        if (it == null) return;
        String[] a = {"Переименовать", "Режим: соединять / не трогать / пустая клетка", "Остановить мердж, когда на поле ≥ N таких",
            "Что получается после соединения…", "Удалить"};
        new AlertDialog.Builder(this)
            .setTitle(it.name)
            .setItems(a, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int which) {
                    if (which == 0) rename(id, it.name);
                    else if (which == 1) pickMode(id);
                    else if (which == 2) stopAt(id, it.stopAt);
                    else if (which == 3) pickNext(id);
                    else confirmDelete(it);
                }
            })
            .setNegativeButton("Закрыть", null)
            .show();
    }

    private void rename(final String id, String cur) {
        final EditText e = new EditText(this);
        e.setText(cur);
        e.setSelectAllOnFocus(true);
        new AlertDialog.Builder(this)
            .setTitle("Название")
            .setView(e)
            .setPositiveButton("Готово", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    final String n = e.getText().toString().trim();
                    if (n.length() > 0) modify(id, new Edit() { @Override public void apply(Merge.MItem it) { it.name = n; } });
                }
            })
            .setNegativeButton("Отмена", null)
            .show();
    }

    private void pickMode(final String id) {
        final String[] modes = {Merge.MERGE, Merge.SKIP, Merge.EMPTY};
        new AlertDialog.Builder(this)
            .setTitle("Как поступать с этим предметом")
            .setItems(new String[]{"Соединять", "Не трогать (максимальный уровень, украшение)", "Это пустая клетка"}, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, final int which) {
                    modify(id, new Edit() { @Override public void apply(Merge.MItem it) { it.mode = modes[which]; } });
                }
            })
            .show();
    }

    private void stopAt(final String id, int cur) {
        Ui.inputNumber(this, "Стоп при количестве", "Мердж остановится, когда этих предметов на поле станет не меньше. 0 — не останавливать",
            cur, 0, 100, true, new Ui.NumberResult() {
                @Override public void done(final double v) {
                    modify(id, new Edit() { @Override public void apply(Merge.MItem it) { it.stopAt = (int) v; } });
                }
            });
    }

    private void pickNext(final String id) {
        final List<Merge.MItem> list = new ArrayList<>();
        for (Merge.MItem it : Merge.load(cfg)) if (!it.empty() && !it.id.equals(id)) list.add(it);
        String[] names = new String[list.size() + 1];
        names[0] = "Не задано (бот выучит сам)";
        for (int i = 0; i < list.size(); i++) names[i + 1] = list.get(i).name;
        new AlertDialog.Builder(this)
            .setTitle("Что получается после соединения")
            .setItems(names, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, final int which) {
                    modify(id, new Edit() { @Override public void apply(Merge.MItem it) { it.next = which == 0 ? null : list.get(which - 1).id; } });
                }
            })
            .show();
    }

    private void confirmDelete(final Merge.MItem it) {
        new AlertDialog.Builder(this)
            .setTitle("Удалить «" + it.name + "»?")
            .setPositiveButton("Удалить", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    Merge.remove(cfg, it.id);
                    thumbFile(it.id).delete();
                    render();
                }
            })
            .setNegativeButton("Отмена", null)
            .show();
    }

    // ---------- запуск ----------
    private void startMerge() {
        final Engine e = Engine.get();
        if (e == null) { Ui.info(this, "Служба выключена", "Сначала включите службу «Duck Auto» в спецвозможностях (главный экран)."); return; }
        String p = e.problem(Bot.MERGE);
        if (p != null) { Ui.info(this, "Нужна настройка", p); return; }
        cfg.set("mode", Bot.MERGE);
        String pkg = cfg.s("gamePkg");
        Intent launch = pkg == null ? null : getPackageManager().getLaunchIntentForPackage(pkg);
        Toast.makeText(this, "Откройте экран мерджа — бот начнёт через пару секунд.", Toast.LENGTH_LONG).show();
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            startActivity(launch);
        } else moveTaskToBack(true);
        h.postDelayed(new Runnable() {
            @Override public void run() {
                String err = e.start(Bot.MERGE);
                if (err != null) Toast.makeText(MergeActivity.this, err, Toast.LENGTH_LONG).show();
            }
        }, 3000);
    }
}
