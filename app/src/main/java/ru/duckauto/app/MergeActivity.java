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
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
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
    private String lastCat;   // категория, выбранная при последнем добавлении, — предлагается снова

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
        c1.addView(Ui.head(this, "1. Поле"));
        Zone z = cfg.zone("mRegion");
        c1.addView(Ui.text(this, z == null ? "Не задано" : "Область: " + Math.round(z.x1 * 100) + "–" + Math.round(z.x2 * 100) + "% × " +
            Math.round(z.y1 * 100) + "–" + Math.round(z.y2 * 100) + "%, сетка " + cfg.i("mCols") + " × " + cfg.i("mRows"), 15.5f, Ui.TEXT, false));
        c1.addView(Ui.button(this, "Обвести поле на экране игры", Ui.BLUE, new View.OnClickListener() {
            @Override public void onClick(View v) { pickField(false); }
        }));
        if (z != null) c1.addView(Ui.button(this, "📐  Подправить поле стрелками, по пикселям", Ui.BLUE, new View.OnClickListener() {
            @Override public void onClick(View v) { pickField(true); }
        }));
        LinearLayout row = Ui.pair(this);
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
        c1.addView(Ui.text(this, "Рамка — только сетка с ячейками, без очереди, кнопок и обводки. Ячейки должны лечь ровно по клеткам игры: в режиме «Подправить» двигайте всю рамку или любой её край на 1, 5 или 20 пикселей, число строк и столбцов меняется там же.", 12.5f, Ui.SUB, false));
        col.addView(c1);

        // 2. предметы
        List<Merge.MItem> items = Merge.load(cfg);
        List<Merge.Cat> cats = Merge.loadCats(cfg);
        int n = 0, sm = 0;
        for (Merge.MItem it : items) { if (it.empty()) continue; n++; if (Merge.canMerge(it, cats)) sm++; }
        LinearLayout c2 = Ui.card(this);
        c2.addView(Ui.head(this, "2. Предметы"));
        c2.addView(Ui.text(this, n == 0 ? "Пока нет ни одного. Нажмите «Снять поле» — бот найдёт все виды предметов на экране." :
            "Видов: " + n + ", соединяются: " + sm + ", категорий: " + cats.size() + ". Порядок — приоритет: категории сверху вниз, внутри категории — по списку.", 14, Ui.TEXT, false));
        c2.addView(Ui.button(this, "📷  Снять поле и найти предметы", Ui.GREEN, new View.OnClickListener() {
            @Override public void onClick(View v) { Engine en = Engine.get(); if (en != null) en.target = null; snapField(); }
        }));
        c2.addView(Ui.button(this, "🏷  Снять и назвать автоматически (по карточкам)", Ui.GRAY, new View.OnClickListener() {
            @Override public void onClick(View v) { Engine en = Engine.get(); if (en != null) en.target = null; autoName(); }
        }));
        c2.addView(Ui.button(this, "🔎  Проба: прочитать карточку выбранного предмета", Ui.GRAY, new View.OnClickListener() {
            @Override public void onClick(View v) { probeCard(); }
        }));
        c2.addView(Ui.text(this, "Автоназвание: бот нажимает по разу на каждый неопознанный вид, читает «НАЗВАНИЕ [уровень]» внизу экрана и сам создаёт категории (по названию), предметы и цепочки по уровням. Сначала нажмите «Проба» и убедитесь, что текст карточки читается.", 12.5f, Ui.SUB, false));
        LinearLayout row2 = Ui.pair(this);
        row2.addView(half("🗂 Категории", new View.OnClickListener() {
            @Override public void onClick(View v) { categoriesDialog(); }
        }));
        row2.addView(half("🔗 Цепочки", new View.OnClickListener() {
            @Override public void onClick(View v) { chainsDialog(); }
        }));
        c2.addView(row2);
        c2.addView(Ui.text(this, "Все виды предметов на экране сразу обычно не поместить — снимайте поле несколько раз. Каждую находку можно отнести к новому предмету, к уже добавленному (как ещё один его вид) или поставить в цепочку после другого предмета.", 12.5f, Ui.SUB, false));
        col.addView(c2);

        // найденные на поле, но ещё не названные
        List<Cand> cands = e != null ? e.cands : null;
        final Merge.MItem target = e != null && e.target != null ? find(e.target) : null;
        if (cands != null && !cands.isEmpty()) {
            LinearLayout c3 = Ui.card(this);
            c3.addView(Ui.head(this, "Найдено на поле — что это?"));
            if (target != null) {
                c3.addView(Ui.text(this, "Добавляем виды для «" + target.name + "»: «К «" + target.name + "»» добавит находку одним нажатием.", 13.5f, Ui.TEXT, true));
                c3.addView(Ui.button(this, "Закончить добавление видов", Ui.GRAY, new View.OnClickListener() {
                    @Override public void onClick(View v) { Engine en = Engine.get(); if (en != null) en.target = null; render(); }
                }));
            } else {
                c3.addView(Ui.text(this, "Одинаковые ячейки собраны вместе. Нажмите «Назвать»: новый предмет, пустая клетка, ещё один вид уже добавленного или место в цепочке.", 12.5f, Ui.SUB, false));
            }
            for (final Cand k : new ArrayList<>(cands)) c3.addView(candRow(k, target));
            c3.addView(Ui.button(this, "Все найденные — как новые «соединять»", Ui.GRAY, new View.OnClickListener() {
                @Override public void onClick(View v) { addAll(); }
            }));
            col.addView(c3);
        } else if (target != null) {
            LinearLayout c3 = Ui.card(this);
            c3.addView(Ui.text(this, "Добавляем виды для «" + target.name + "»", 13.5f, Ui.TEXT, true));
            c3.addView(Ui.text(this, "Новых неопознанных предметов на поле нет. Покажите на поле нужный вид и снимите ещё раз.", 12.5f, Ui.SUB, false));
            c3.addView(Ui.button(this, "Закончить", Ui.GRAY, new View.OnClickListener() {
                @Override public void onClick(View v) { Engine en = Engine.get(); if (en != null) en.target = null; render(); }
            }));
            col.addView(c3);
        }

        if (!items.isEmpty()) {
            LinearLayout c4 = Ui.card(this);
            c4.addView(Ui.head(this, "Список предметов"));
            c4.addView(Ui.text(this, "Нажмите на «соединять / не трогать», чтобы переключить. Предметы с таймером (сундук) — «не трогать»; а как он выглядит без таймера, добавьте отдельным предметом «открывать нажатием»: бот сам нажмёт на него, когда таймер выйдет. ↑↓ меняют приоритет внутри категории, ✎ — все настройки предмета.", 12.5f, Ui.SUB, false));
            List<Merge.MItem> sorted = Merge.sorted(items, cats);
            int i = 0;
            while (i < sorted.size()) {
                String key = catKey(sorted.get(i), cats);
                int j = i;
                while (j < sorted.size() && same(catKey(sorted.get(j), cats), key)) j++;
                if (key != null || !cats.isEmpty()) c4.addView(catHeader(key, cats));
                for (int k = i; k < j; k++) {
                    if (k > i) {
                        View dv = Ui.divider(this);
                        dv.setLayoutParams(Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT, 1, 0, 0, 0, 0));
                        c4.addView(dv);
                    }
                    c4.addView(itemRow(sorted.get(k), k > i, k < j - 1, cats));
                }
                i = j;
            }
            col.addView(c4);
        }

        // 3. проверка и запуск
        LinearLayout c5 = Ui.card(this);
        c5.addView(Ui.head(this, "3. Проверка и запуск"));
        c5.addView(Ui.button(this, "🔍  Что видит бот сейчас", Ui.GRAY, new View.OnClickListener() {
            @Override public void onClick(View v) { checkField(); }
        }));
        c5.addView(Ui.button(this, "🧩  Запустить мердж", Ui.GREEN, new View.OnClickListener() {
            @Override public void onClick(View v) { startMode(Bot.MERGE); }
        }));
        c5.addView(Ui.button(this, "🎁  Только открывать (без соединений)", Ui.GREEN, new View.OnClickListener() {
            @Override public void onClick(View v) { startMode(Bot.OPEN); }
        }));
        c5.addView(Ui.button(this, "🧹  Упорядочить поле", Ui.GREEN, new View.OnClickListener() {
            @Override public void onClick(View v) { startMode(Bot.SORT); }
        }));
        c5.addView(Ui.text(this, "«Упорядочить» переставляет предметы: сначала те, что «не трогать», потом соединяемые — по категориям и от старших уровней цепочки к младшим; одинаковые окажутся рядом. Скорость, пачки жестов, закрытие окон наград и условия остановки — в «Настройки» → «Мердж». Для работы нужен захват экрана (главный экран) либо Android 11+.", 12.5f, Ui.SUB, false));
        col.addView(c5);
    }

    private static boolean same(String a, String b) { return a == null ? b == null : a.equals(b); }

    /** Категория предмета, если она ещё существует; иначе null (без категории). */
    private static String catKey(Merge.MItem it, List<Merge.Cat> cats) {
        if (it.cat != null) for (Merge.Cat c : cats) if (c.id.equals(it.cat)) return c.id;
        return null;
    }

    private static Merge.Cat findCat(List<Merge.Cat> cats, String id) {
        if (id != null) for (Merge.Cat c : cats) if (c.id.equals(id)) return c;
        return null;
    }

    private TextView half(String t, View.OnClickListener l) {
        return Ui.half(this, t, Ui.GRAY, l);
    }

    private TextView small(String t, int bg, View.OnClickListener l) {
        return Ui.mini(this, t, bg, l);
    }

    // ---------- списки с миниатюрами ----------
    /** Строка списка: текст и миниатюры предметов (одна — слева от текста, несколько — полосой над текстом). */
    private static final class Entry {
        final String text;
        final List<Bitmap> thumbs = new ArrayList<>();
        Entry(String text) { this.text = text; }
        Entry add(Bitmap b) { if (b != null) thumbs.add(b); return this; }
    }

    private interface Pick { void pick(int which); }

    private Entry entry(Merge.MItem it) { return new Entry(it.name).add(loadThumb(it)); }

    private Entry chainEntry(List<Merge.MItem> ch) {
        Entry e = new Entry(chainText(ch));
        for (Merge.MItem it : ch) e.add(loadThumb(it));
        return e;
    }

    private ImageView miniThumb(Bitmap b, int dp) {
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setBackground(Ui.round(Ui.BG, Ui.dp(this, Math.max(6, dp / 5))));
        iv.setClipToOutline(true);
        iv.setImageBitmap(b);
        iv.setLayoutParams(Ui.lp(this, Ui.dp(this, dp), Ui.dp(this, dp), 0, 0, 4, 0));
        return iv;
    }

    private View entryView(Entry e, View convert) {
        LinearLayout box = new LinearLayout(this);
        box.setPadding(Ui.dp(this, 16), Ui.dp(this, 6), Ui.dp(this, 16), Ui.dp(this, 6));
        TextView tv = (TextView) getLayoutInflater().inflate(android.R.layout.simple_list_item_1, null);
        tv.setText(e.text);
        tv.setPadding(0, 0, 0, 0);
        tv.setMinHeight(0);
        tv.setMinimumHeight(Ui.dp(this, 36));
        tv.setGravity(Gravity.CENTER_VERTICAL);
        if (e.thumbs.size() == 1) {
            box.setOrientation(LinearLayout.HORIZONTAL);
            box.setGravity(Gravity.CENTER_VERTICAL);
            box.addView(miniThumb(e.thumbs.get(0), 44));
            box.addView(tv);
        } else if (e.thumbs.size() > 1) {
            box.setOrientation(LinearLayout.VERTICAL);
            LinearLayout strip = new LinearLayout(this);
            strip.setOrientation(LinearLayout.HORIZONTAL);
            for (Bitmap b : e.thumbs) strip.addView(miniThumb(b, 34));
            android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            hs.addView(strip);
            box.addView(hs);
            box.addView(tv);
        } else {
            box.setOrientation(LinearLayout.VERTICAL);
            box.addView(tv);
        }
        return box;
    }

    /** Заголовок диалога с миниатюрами предметов. */
    private View titleRow(String text, List<Bitmap> thumbs) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 20), Ui.dp(this, 14), Ui.dp(this, 20), Ui.dp(this, 6));
        if (thumbs != null && !thumbs.isEmpty()) {
            LinearLayout strip = new LinearLayout(this);
            strip.setOrientation(LinearLayout.HORIZONTAL);
            for (Bitmap b : thumbs) strip.addView(miniThumb(b, thumbs.size() == 1 ? 56 : 38));
            android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            hs.addView(strip);
            box.addView(hs);
        }
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(18);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, Ui.dp(this, 6), 0, 0);
        box.addView(t);
        return box;
    }

    private List<Bitmap> thumbsOf(Merge.MItem it) {
        List<Bitmap> l = new ArrayList<>();
        Bitmap b = loadThumb(it);
        if (b != null) l.add(b);
        return l;
    }

    /** Список выбора с миниатюрами. title — обычный заголовок или customTitle (если не null). neg — подпись кнопки «назад». */
    private void pickDialog(String title, View customTitle, final List<Entry> es, final Pick pick, String neg, DialogInterface.OnClickListener negAction) {
        AlertDialog.Builder b = new AlertDialog.Builder(this);
        if (customTitle != null) b.setCustomTitle(customTitle); else b.setTitle(title);
        final List<Entry> list = es;
        b.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return list.size(); }
            @Override public Object getItem(int i) { return list.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View convert, ViewGroup parent) { return entryView(list.get(i), convert); }
        }, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int which) { pick.pick(which); }
        });
        if (neg != null) b.setNegativeButton(neg, negAction);
        b.show();
    }

    private ImageView thumbView(Bitmap bmp) {
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setBackground(Ui.round(Ui.BG, Ui.dp(this, 12)));
        iv.setClipToOutline(true);
        if (bmp != null) iv.setImageBitmap(bmp);
        iv.setLayoutParams(Ui.lp(this, Ui.dp(this, 56), Ui.dp(this, 56), 0, 0, 12, 0));
        return iv;
    }

    private View candRow(final Cand k, final Merge.MItem target) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        r.addView(thumbView(k.thumb));
        TextView t = Ui.text(this, "× " + k.count + " на поле", 15.5f, Ui.TEXT, false);
        r.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (target != null) {
            r.addView(small("К «" + shorten(target.name) + "»", Ui.GREEN, new View.OnClickListener() {
                @Override public void onClick(View v) { addVariant(k, target.id); }
            }));
        }
        r.addView(small("Назвать", Ui.BLUE, new View.OnClickListener() {
            @Override public void onClick(View v) { nameCand(k); }
        }));
        return r;
    }

    private static String shorten(String s) { return s.length() > 12 ? s.substring(0, 11) + "…" : s; }

    private View catHeader(final String key, List<Merge.Cat> cats) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        Merge.Cat c = findCat(cats, key);
        boolean off = c != null && !c.merge;
        r.setBackground(Ui.round(c == null ? Ui.BAND_GRAY : off ? Ui.BAND_RED : Ui.BAND_BLUE, Ui.dp(this, 12)));
        r.setPadding(Ui.dp(this, 12), Ui.dp(this, 4), Ui.dp(this, 6), Ui.dp(this, 4));
        r.setLayoutParams(Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 12, 0, 4));
        String name = c == null ? "Без категории" : c.name + (c.merge ? "" : " — не соединять");
        TextView t = Ui.text(this, name, 14.5f, c == null ? Ui.SUB : off ? Ui.RED_TX : Ui.BLUE, true);
        r.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (c != null) {
            r.addView(small("↑", Ui.GRAY, new View.OnClickListener() {
                @Override public void onClick(View v) { Merge.moveCat(cfg, key, -1); render(); }
            }));
            r.addView(small("↓", Ui.GRAY, new View.OnClickListener() {
                @Override public void onClick(View v) { Merge.moveCat(cfg, key, 1); render(); }
            }));
            r.addView(small("✎", Ui.BLUE, new View.OnClickListener() {
                @Override public void onClick(View v) { categoryMenu(key, false); }
            }));
        }
        return r;
    }

    private View itemRow(final Merge.MItem it, boolean canUp, boolean canDown, List<Merge.Cat> cats) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        r.addView(thumbView(loadThumb(it)));
        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.addView(Ui.text(this, it.name, 15.5f, Ui.TEXT, true));
        Merge.Cat c = findCat(cats, it.cat);
        TextView mode;
        if (it.empty()) {
            mode = Ui.text(this, "пустая клетка", 13.5f, Ui.SUB, true);
        } else {
            boolean on = it.merges();
            String label = it.opens() ? "● открывать нажатием" : on ? (c != null && !c.merge ? "● соединять (но категория выключена)" : "● соединять") : "○ не трогать";
            mode = Ui.text(this, label, 13.5f, it.opens() || (on && (c == null || c.merge)) ? Ui.GREEN_TX : Ui.SUB, true);
            mode.setPadding(0, Ui.dp(this, 3), Ui.dp(this, 12), Ui.dp(this, 3));
            mode.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    modify(it.id, new Edit() { @Override public void apply(Merge.MItem x) { x.mode = x.merges() ? Merge.SKIP : Merge.MERGE; } });
                }
            });
        }
        mid.addView(mode);
        StringBuilder sub = new StringBuilder();
        sub.append("видов: ").append(it.sigs.size());
        if (it.next != null) { Merge.MItem nx = find(it.next); if (nx != null) sub.append(" · → ").append(nx.name); }
        if (it.stopAt > 0) sub.append(" · стоп при ≥ ").append(it.stopAt);
        if (it.tol > 0) sub.append(" · допуск ").append(it.tol);
        mid.addView(Ui.text(this, sub.toString(), 12.5f, Ui.SUB, false));
        r.addView(mid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (canUp) r.addView(small("↑", Ui.GRAY, new View.OnClickListener() {
            @Override public void onClick(View v) { Merge.move(cfg, it.id, -1); render(); }
        }));
        if (canDown) r.addView(small("↓", Ui.GRAY, new View.OnClickListener() {
            @Override public void onClick(View v) { Merge.move(cfg, it.id, 1); render(); }
        }));
        r.addView(small("✎", Ui.BLUE, new View.OnClickListener() {
            @Override public void onClick(View v) { itemMenu(it.id); }
        }));
        return r;
    }

    // ---------- миниатюры ----------
    private File thumbDir() { return thumbDir(this); }

    static File thumbDir(android.content.Context c) {
        File d = new File(c.getFilesDir(), "mthumb");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private File thumbFile(String id) { return new File(thumbDir(), id + ".png"); }

    /** Картинка каждого вида (образца) хранится по отпечатку образца: так у предмета может быть сколько угодно видов. */
    private File sampleFile(int[] sig) { return sampleFile(this, sig); }

    static File sampleFile(android.content.Context c, int[] sig) { return new File(thumbDir(c), "s" + Integer.toHexString(Arrays.hashCode(sig)) + ".png"); }

    private Bitmap decode(File f) {
        try {
            return f.exists() ? BitmapFactory.decodeFile(f.getAbsolutePath()) : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private Bitmap loadThumb(Merge.MItem it) {
        Bitmap b = it.sigs.isEmpty() ? null : decode(sampleFile(it.sigs.get(0)));
        return b != null ? b : decode(thumbFile(it.id));
    }

    static void savePng(File f, Bitmap b) {
        if (b == null) return;
        try {
            FileOutputStream o = new FileOutputStream(f);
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

    private void pickField(boolean adjust) {
        final Engine e = Engine.get();
        if (e == null) { Ui.info(this, "Служба выключена", "Включите службу «Duck Auto» на главном экране."); return; }
        Zone z = cfg.zone("mRegion");
        if (adjust && z == null) { Ui.info(this, "Поле не задано", "Сначала обведите поле."); return; }
        moveTaskToBack(true);
        e.picker.zone("Рамка — всё игровое поле: только сетка с ячейками, без очереди и кнопок.",
            adjust ? new double[]{z.x1, z.y1, z.x2, z.y2} : null,
            new int[]{Math.max(1, cfg.i("mRows")), Math.max(1, cfg.i("mCols"))}, new Picker.Result() {
            @Override public void done(double[] v) {
                if (v != null) {
                    cfg.setZone("mRegion", v[0], v[1], v[2], v[3]);
                    if (v.length >= 6) { cfg.set("mRows", Double.valueOf(v[4])); cfg.set("mCols", Double.valueOf(v[5])); }
                }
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

    /** Неопознанные ячейки поля по кадру: группы одинаковых, с миниатюрами. Общее для кнопки в приложении и на панели. */
    static Cand toCand(Frame f, Merge.Cand c) {
        Cand k = new Cand();
        k.sig = c.sig;
        k.count = c.count;
        Frame.Crop cr = f.crop(c.x1, c.y1, c.x2, c.y2);
        int[] px = new int[cr.px.length];
        for (int i = 0; i < px.length; i++) px[i] = 0xFF000000 | cr.px[i];
        k.thumb = Bitmap.createBitmap(px, cr.w, cr.h, Bitmap.Config.ARGB_8888);
        return k;
    }

    static List<Cand> candsFrom(Engine e, Frame f) {
        List<Cand> out = new ArrayList<>();
        for (Merge.Cand c : e.bot.merge.collect(f)) out.add(toCand(f, c));
        return out;
    }

    /** Пробная кнопка: что бот читает в зоне карточки, когда в игре выбран предмет. */
    private void probeCard() {
        withFrame("Нажмите в игре на любой предмет на поле — внизу появится его карточка («ЯЙЦО ЛЮБВИ [6]…»). Потом нажмите «Прочитать».", "🔎 Прочитать", new FrameJob() {
            @Override public void run(Engine e, Frame f) {
                Merge.Card c = e.bot.merge.readCard();
                StringBuilder b = new StringBuilder("🔎 Карточка предмета\n");
                if (c.texts.isEmpty()) b.append("В зоне карточки нет ни одной надписи. Либо предмет не выбран, либо игра не отдаёт текст карточки боту, либо зона карточки лежит не там (Настройки → Мердж → «Зона карточки предмета»).\n");
                else {
                    b.append("Надписи в зоне (").append(c.texts.size()).append("):\n");
                    for (String t : c.texts) b.append("• ").append(t).append('\n');
                }
                if (c.ok()) b.append("\nРазобрано: категория «").append(c.category).append("», уровень ").append(c.level)
                    .append(".\nИмя предмета будет «").append(c.category).append(" [").append(c.level).append("]».");
                else b.append("\nНе разобрано: нужна надпись вида «НАЗВАНИЕ [число]».");
                e.report = b.toString();
                Logger.log("merge", b.toString().replace('\n', '|'));
            }
        });
    }

    /** Нажимает по разу на каждый неопознанный вид, читает названия и добавляет предметы с категориями и цепочками по уровням. */
    private void autoName() {
        withFrame("Откройте экран мерджа. Бот нажмёт по разу на ячейку каждого неопознанного вида (кнопок карточки не трогает) и прочитает названия. Пустые клетки, замки и сундуки с таймером лучше добавить заранее. Нажмите «Начать».", "🏷 Начать", new FrameJob() {
            @Override public void run(Engine e, Frame f) { autoNameRun(e, f); }
        });
    }

    /** Нажимает по разу на каждый неопознанный вид по кадру f, читает названия и добавляет предметы. Общее для приложения и панели. */
    static void autoNameRun(Engine e, Frame f) {
        List<Merge.Cand> found = e.bot.merge.collect(f);
        if (found.isEmpty()) { e.dev.toast("Новых предметов не найдено — всё на поле уже известно"); return; }
        e.dev.toast("Читаю названия, видов: " + found.size());
        List<Merge.Named> named = e.bot.merge.readNames(f, found);
        int added = 0, variants = 0, unread = 0;
        List<Cand> rest = new ArrayList<>();
        java.util.Set<String> before = new java.util.HashSet<>();
        for (Merge.MItem it : Merge.load(e.cfg)) before.add(it.id);
        for (Merge.Named n : named) {
            Cand k = toCand(f, n.cand);
            if (n.card != null && n.card.ok() && !n.stale) {
                Merge.MItem it = Merge.addNamed(e.cfg, n.card.category, n.card.level, k.sig);
                savePng(sampleFile(e.svc, k.sig), k.thumb);
                if (before.add(it.id)) added++; else variants++;
            } else { unread++; rest.add(k); }
        }
        int links = Merge.linkByLevel(e.cfg);
        e.cands = rest;
        String msg = "Новых предметов: " + added + ", видов к уже добавленным: " + variants + ", связей в цепочках: " + links
            + (unread > 0 ? ". Не прочитано: " + unread + " — назовите вручную (пустые клетки тоже здесь)" : "");
        e.dev.toast(msg);
        e.report = "🏷 " + msg;
        Logger.log("merge", msg);
    }

    private void snapField() {
        withFrame("Откройте экран мерджа так, чтобы на поле были предметы всех видов (и пустые клетки), и нажмите «Снять».", "📷 Снять", new FrameJob() {
            @Override public void run(Engine e, Frame f) {
                List<Cand> out = candsFrom(e, f);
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

    // ---------- что это за предмет ----------
    /** Куда поставить новый предмет в цепочке: после или перед rel. */
    private static final class Link {
        final boolean after;
        final String rel;
        Link(boolean after, String rel) { this.after = after; this.rel = rel; }
    }

    private void nameCand(final Cand k) {
        final List<Merge.MItem> items = Merge.load(cfg);
        new AlertDialog.Builder(this)
            .setTitle("Что это?")
            .setItems(new String[]{
                "Новый предмет — соединять",
                "Новый предмет — не трогать",
                "Новый предмет — открывать нажатием (готовый сундук)",
                "Пустая клетка",
                "Ещё один вид уже добавленного предмета…",
                "Новый предмет — следующий в цепочке после…",
                "Новый предмет — предыдущий перед…"}, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int which) {
                    if (which == 0) askName(k, Merge.MERGE, null);
                    else if (which == 1) askName(k, Merge.SKIP, null);
                    else if (which == 2) askName(k, Merge.OPEN, null);
                    else if (which == 3) addEmpty(k);
                    else if (which == 4) variantOf(k, items);
                    else pickRelative(k, items, which == 5);
                }
            })
            .setNegativeButton("Отмена", null)
            .show();
    }

    private void pickRelative(final Cand k, List<Merge.MItem> items, final boolean after) {
        final List<Merge.MItem> list = new ArrayList<>();
        for (Merge.MItem it : items) if (!it.empty()) list.add(it);
        if (list.isEmpty()) { Toast.makeText(this, "Пока нет добавленных предметов", Toast.LENGTH_SHORT).show(); return; }
        List<Entry> es = new ArrayList<>();
        for (Merge.MItem it : list) es.add(entry(it));
        pickDialog(after ? "Следующий после какого предмета?" : "Предыдущий перед каким предметом?", null, es, new Pick() {
            @Override public void pick(int which) { askName(k, Merge.MERGE, new Link(after, list.get(which).id)); }
        }, "Отмена", null);
    }

    private void fillCats(Spinner sp, String select) {
        List<Merge.Cat> cats = Merge.loadCats(cfg);
        List<String> names = new ArrayList<>();
        names.add("— без категории —");
        int sel = 0;
        for (int i = 0; i < cats.size(); i++) { names.add(cats.get(i).name); if (cats.get(i).id.equals(select)) sel = i + 1; }
        names.add("＋ Новая категория…");
        ArrayAdapter<String> ad = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, names);
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        sp.setAdapter(ad);
        sp.setSelection(sel);
    }

    /** Категория, выбранная в списке: id, null — без категории. */
    private String catOf(Spinner sp) {
        List<Merge.Cat> cats = Merge.loadCats(cfg);
        int i = sp.getSelectedItemPosition();
        return i >= 1 && i <= cats.size() ? cats.get(i - 1).id : null;
    }

    private Spinner catSpinner(String select) {
        final Spinner sp = new Spinner(this);
        fillCats(sp, select);
        sp.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (pos == p.getCount() - 1) {
                    Ui.inputText(MergeActivity.this, "Новая категория", "Например: «Яйца», «Инструменты», «Украшения»", "", false, new Ui.TextResult() {
                        @Override public void done(String name) { Merge.Cat c = Merge.addCat(cfg, name); fillCats(sp, c.id); }
                    });
                    sp.setSelection(0);
                }
            }
            @Override public void onNothingSelected(AdapterView<?> p) { }
        });
        return sp;
    }

    private void askName(final Cand k, final String mode, final Link link) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 20), Ui.dp(this, 8), Ui.dp(this, 20), 0);
        final EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_TEXT);
        e.setText("Предмет " + (Merge.load(cfg).size() + 1));
        e.setSelectAllOnFocus(true);
        box.addView(e);
        final Spinner sp = catSpinner(lastCat);
        box.addView(Ui.text(this, "Категория", 12.5f, Ui.SUB, false));
        box.addView(sp);
        Merge.MItem rel = link == null ? null : find(link.rel);
        if (rel != null) {
            box.addView(Ui.text(this, link.after ? "Встанет в цепочке после «" + rel.name + "»" : "Встанет в цепочке перед «" + rel.name + "»", 12.5f, Ui.SUB, false));
        }
        new AlertDialog.Builder(this)
            .setTitle("Новый предмет")
            .setView(box)
            .setPositiveButton("Готово", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    String name = e.getText().toString().trim();
                    String cat = catOf(sp);
                    lastCat = cat;
                    // предмет с таким названием уже есть (в любой категории) — это ещё один его вид, а не копия
                    Merge.MItem same = Merge.findByName(Merge.load(cfg), name);
                    if (same != null) {
                        Merge.addSample(cfg, same.id, k.sig);
                        savePng(sampleFile(k.sig), k.thumb);
                        dropCand(k);
                        Toast.makeText(MergeActivity.this, "«" + same.name + "» уже есть — добавлено как ещё один вид", Toast.LENGTH_LONG).show();
                        render();
                        return;
                    }
                    Merge.MItem it = addNew(k, name.length() == 0 ? "Предмет" : name, mode, cat);
                    if (link != null) chainInsert(it.id, link);
                    render();
                }
            })
            .setNegativeButton("Отмена", null)
            .show();
    }

    /** Ставит предмет в цепочку рядом с rel: A → rel  становится  A → новый → rel (перед) или  rel → новый → B (после). */
    private void chainInsert(String id, Link link) {
        Merge.MItem rel = find(link.rel);
        if (rel == null) return;
        if (link.after) {
            String old = rel.next;
            Merge.setNext(cfg, rel.id, id);
            if (old != null) Merge.setNext(cfg, id, old);
        } else {
            for (Merge.MItem p : Merge.load(cfg)) {
                if (link.rel.equals(p.next)) { Merge.setNext(cfg, p.id, id); break; }
            }
            Merge.setNext(cfg, id, rel.id);
        }
    }

    private Merge.MItem addNew(Cand k, String name, String mode, String cat) {
        Merge.MItem it = Merge.addItem(cfg, name, mode, k.sig, cat);
        savePng(thumbFile(it.id), k.thumb);
        savePng(sampleFile(k.sig), k.thumb);
        dropCand(k);
        return it;
    }

    private void addEmpty(Cand k) {
        for (Merge.MItem it : Merge.load(cfg)) {
            if (it.empty()) { Merge.addSample(cfg, it.id, k.sig); dropCand(k); render(); return; }
        }
        addNew(k, "Пустая клетка", Merge.EMPTY, null);
        render();
    }

    private void variantOf(final Cand k, final List<Merge.MItem> items) {
        final List<Merge.MItem> list = new ArrayList<>();
        for (Merge.MItem it : items) if (!it.empty()) list.add(it);
        if (list.isEmpty()) { Toast.makeText(this, "Пока нет добавленных предметов", Toast.LENGTH_SHORT).show(); return; }
        List<Entry> es = new ArrayList<>();
        for (Merge.MItem it : list) es.add(entry(it));
        List<Bitmap> found = new ArrayList<>();
        if (k.thumb != null) found.add(k.thumb);
        pickDialog(null, titleRow("Чей это вид?", found), es, new Pick() {
            @Override public void pick(int which) { addVariant(k, list.get(which).id); }
        }, "Отмена", null);
    }

    private void addVariant(Cand k, String id) {
        if (Merge.addSample(cfg, id, k.sig)) {
            savePng(sampleFile(k.sig), k.thumb);
            Merge.MItem it = find(id);
            Toast.makeText(this, "Вид добавлен" + (it != null ? " к «" + it.name + "» (видов: " + it.sigs.size() + ")" : ""), Toast.LENGTH_SHORT).show();
        }
        dropCand(k);
        render();
    }

    private void addAll() {
        Engine e = Engine.get();
        if (e == null || e.cands == null) return;
        int n = Merge.load(cfg).size();
        for (Cand k : new ArrayList<>(e.cands)) addNew(k, "Предмет " + (++n), Merge.MERGE, lastCat);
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
        if (id == null) return null;
        for (Merge.MItem it : Merge.load(cfg)) if (it.id.equals(id)) return it;
        return null;
    }

    private void itemMenu(final String id) {
        final Merge.MItem it = find(id);
        if (it == null) return;
        String[] a = {"Переименовать", "Режим: соединять / не трогать / открывать / пустая клетка", "Категория…",
            "Виды предмета (" + it.sigs.size() + ")…", "Что получается после соединения…",
            "Остановить мердж, когда на поле ≥ N таких", "Допуск узнавания" + (it.tol > 0 ? ": " + it.tol : " (общий)") + "…", "Удалить"};
        new AlertDialog.Builder(this)
            .setCustomTitle(titleRow(it.name, thumbsOf(it)))
            .setItems(a, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int which) {
                    if (which == 0) rename(id, it.name);
                    else if (which == 1) pickMode(id);
                    else if (which == 2) pickCat(id);
                    else if (which == 3) variantsDialog(id);
                    else if (which == 4) pickNext(id);
                    else if (which == 5) stopAt(id, it.stopAt);
                    else if (which == 6) tolOf(id, it.tol);
                    else confirmDelete(it);
                }
            })
            .setNegativeButton("Закрыть", null)
            .show();
    }

    private void rename(final String id, String cur) {
        Ui.inputText(this, "Название", null, cur, false, new Ui.TextResult() {
            @Override public void done(final String n) {
                modify(id, new Edit() { @Override public void apply(Merge.MItem it) { it.name = n; } });
            }
        });
    }

    private void pickMode(final String id) {
        final String[] modes = {Merge.MERGE, Merge.SKIP, Merge.OPEN, Merge.EMPTY};
        new AlertDialog.Builder(this)
            .setTitle("Как поступать с этим предметом")
            .setItems(new String[]{"Соединять", "Не трогать (максимальный уровень, украшение, сундук с таймером)", "Открывать нажатием (сундук, у которого вышел таймер)", "Это пустая клетка"}, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, final int which) {
                    modify(id, new Edit() { @Override public void apply(Merge.MItem it) { it.mode = modes[which]; } });
                }
            })
            .show();
    }

    private void pickCat(final String id) {
        final List<Merge.Cat> cats = Merge.loadCats(cfg);
        String[] names = new String[cats.size() + 2];
        names[0] = "— без категории —";
        for (int i = 0; i < cats.size(); i++) names[i + 1] = cats.get(i).name + (cats.get(i).merge ? "" : " (не соединять)");
        names[names.length - 1] = "＋ Новая категория…";
        new AlertDialog.Builder(this)
            .setTitle("Категория предмета")
            .setItems(names, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int which) {
                    if (which == 0) { Merge.setCat(cfg, id, null); render(); }
                    else if (which == cats.size() + 1) {
                        Ui.inputText(MergeActivity.this, "Новая категория", null, "", false, new Ui.TextResult() {
                            @Override public void done(String name) { Merge.setCat(cfg, id, Merge.addCat(cfg, name).id); render(); }
                        });
                    } else { Merge.setCat(cfg, id, cats.get(which - 1).id); render(); }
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

    private void tolOf(final String id, int cur) {
        Ui.inputNumber(this, "Допуск узнавания предмета",
            "Насколько может отличаться картинка, чтобы бот всё ещё считал её этим предметом (разница цвета, от 1 до 60). Меньше — строже: поможет, если предмет путается с похожим. Больше — терпимее к анимации и бликам. 0 — как у всех (сейчас общий: " + Ui.trim(cfg.d("mTol")) + ")",
            cur, 0, 60, true, new Ui.NumberResult() {
                @Override public void done(final double v) {
                    modify(id, new Edit() { @Override public void apply(Merge.MItem it) { it.tol = (int) v; } });
                }
            });
    }

    private void pickNext(final String id) {
        final List<Merge.MItem> list = new ArrayList<>();
        for (Merge.MItem it : Merge.load(cfg)) if (!it.empty() && !it.id.equals(id)) list.add(it);
        List<Entry> es = new ArrayList<>();
        es.add(new Entry("Не задано (бот выучит сам)"));
        for (Merge.MItem it : list) es.add(entry(it));
        Merge.MItem cur = find(id);
        pickDialog(null, titleRow("Что получается после соединения", cur != null ? thumbsOf(cur) : null), es, new Pick() {
            @Override public void pick(int which) {
                boolean ok = Merge.setNext(cfg, id, which == 0 ? null : list.get(which - 1).id);
                if (!ok) Toast.makeText(MergeActivity.this, "Так нельзя: цепочка замкнулась бы в кольцо", Toast.LENGTH_LONG).show();
                render();
            }
        }, null, null);
    }

    private void confirmDelete(final Merge.MItem it) {
        new AlertDialog.Builder(this)
            .setTitle("Удалить «" + it.name + "»?")
            .setPositiveButton("Удалить", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    for (int[] s : it.sigs) sampleFile(s).delete();
                    Merge.remove(cfg, it.id);
                    thumbFile(it.id).delete();
                    render();
                }
            })
            .setNegativeButton("Отмена", null)
            .show();
    }

    // ---------- виды предмета ----------
    private void variantsDialog(final String id) {
        final Merge.MItem it = find(id);
        if (it == null) return;
        ScrollView sv = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 8));
        sv.addView(box);
        box.addView(Ui.text(this, "Один предмет может выглядеть по-разному: другая рамка, цвет, подсветка. Бот узнаёт предмет по любому из его видов.", 13, Ui.SUB, false));
        for (int i = 0; i < it.sigs.size(); i++) {
            final int idx = i;
            final int[] sig = it.sigs.get(i);
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
            r.addView(thumbView(decode(sampleFile(sig))));
            r.addView(Ui.text(this, "Вид " + (i + 1), 15.5f, Ui.TEXT, false), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            if (it.sigs.size() > 1) r.addView(small("✕", Ui.RED, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (Merge.removeSample(cfg, id, idx)) sampleFile(sig).delete();
                    render();
                    variantsDialog(id);
                }
            }));
            box.addView(r);
        }
        new AlertDialog.Builder(this)
            .setTitle("Виды: " + it.name)
            .setView(sv)
            .setPositiveButton("＋ Добавить вид", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    Engine e = Engine.get();
                    if (e != null) e.target = id;
                    snapField();
                }
            })
            .setNegativeButton("Закрыть", null)
            .show();
    }

    // ---------- категории ----------
    private void categoriesDialog() {
        final List<Merge.Cat> cats = Merge.loadCats(cfg);
        List<Merge.MItem> items = Merge.load(cfg);
        List<Entry> names = new ArrayList<>();
        for (int i = 0; i < cats.size(); i++) {
            int n = 0;
            Entry en = null;
            List<Merge.MItem> inCat = new ArrayList<>();
            for (Merge.MItem it : items) if (cats.get(i).id.equals(it.cat)) { n++; inCat.add(it); }
            en = new Entry((i + 1) + ". " + cats.get(i).name + " — " + (cats.get(i).merge ? "соединять" : "не соединять") + " (предметов: " + n + ")");
            for (int j = 0; j < inCat.size() && j < 8; j++) en.add(loadThumb(inCat.get(j)));
            names.add(en);
        }
        names.add(new Entry("＋ Новая категория"));
        pickDialog("Категории и приоритет", null, names, new Pick() {
            @Override public void pick(int which) {
                if (which == cats.size()) {
                    Ui.inputText(MergeActivity.this, "Новая категория", "Порядок категорий — приоритет: верхние соединяются первыми.", "", false, new Ui.TextResult() {
                        @Override public void done(String name) { Merge.addCat(cfg, name); render(); categoriesDialog(); }
                    });
                } else categoryMenu(cats.get(which).id, true);
            }
        }, "Закрыть", null);
    }

    private void categoryMenu(final String id, final boolean reopen) {
        final List<Merge.Cat> cats = Merge.loadCats(cfg);
        final Merge.Cat c = findCat(cats, id);
        if (c == null) return;
        new AlertDialog.Builder(this)
            .setTitle(c.name)
            .setItems(new String[]{"Переименовать", c.merge ? "Не соединять предметы этой категории" : "Соединять предметы этой категории",
                "Выше (приоритет)", "Ниже (приоритет)", "Удалить категорию (предметы останутся)"}, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int which) {
                    if (which == 0) {
                        Ui.inputText(MergeActivity.this, "Название категории", null, c.name, false, new Ui.TextResult() {
                            @Override public void done(String n) {
                                List<Merge.Cat> l = Merge.loadCats(cfg);
                                for (Merge.Cat x : l) if (x.id.equals(id)) x.name = n;
                                Merge.saveCats(cfg, l);
                                render();
                                if (reopen) categoriesDialog();
                            }
                        });
                        return;
                    }
                    if (which == 1) {
                        List<Merge.Cat> l = Merge.loadCats(cfg);
                        for (Merge.Cat x : l) if (x.id.equals(id)) x.merge = !x.merge;
                        Merge.saveCats(cfg, l);
                    } else if (which == 2) Merge.moveCat(cfg, id, -1);
                    else if (which == 3) Merge.moveCat(cfg, id, 1);
                    else Merge.removeCat(cfg, id);
                    render();
                    if (reopen) categoriesDialog();
                }
            })
            .setNegativeButton("Назад", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) { if (reopen) categoriesDialog(); }
            })
            .show();
    }

    // ---------- цепочки ----------
    private String chainText(List<Merge.MItem> ch) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < ch.size(); i++) { if (i > 0) b.append(" → "); b.append(ch.get(i).name); }
        return b.toString();
    }

    private void chainsDialog() {
        List<Merge.MItem> real = new ArrayList<>();
        for (Merge.MItem it : Merge.load(cfg)) if (!it.empty()) real.add(it);
        if (real.isEmpty()) { Ui.info(this, "Нет предметов", "Сначала добавьте предметы."); return; }
        final List<List<Merge.MItem>> chains = new ArrayList<>(), singles = new ArrayList<>();
        for (List<Merge.MItem> ch : Merge.chains(real)) (ch.size() > 1 ? chains : singles).add(ch);
        final List<Entry> labels = new ArrayList<>();
        for (List<Merge.MItem> ch : chains) labels.add(chainEntry(ch));
        labels.add(new Entry("＋ Собрать цепочку по шагам…"));
        if (!singles.isEmpty()) {
            StringBuilder b = new StringBuilder();
            Entry se = null;
            for (List<Merge.MItem> s : singles) { if (b.length() > 0) b.append(", "); b.append(s.get(0).name); }
            se = new Entry("Без связей (" + singles.size() + "): " + b);
            for (List<Merge.MItem> s : singles) se.add(loadThumb(s.get(0)));
            labels.add(se);
        }
        pickDialog("Цепочки: что получается при соединении", null, labels, new Pick() {
            @Override public void pick(int which) {
                if (which < chains.size()) chainMenu(chains.get(which));
                else if (which == chains.size()) chainStart();
                else chainSingles(singles);
            }
        }, "Закрыть", null);
    }

    private void chainMenu(final List<Merge.MItem> ch) {
        List<Bitmap> strip = new ArrayList<>();
        for (Merge.MItem it : ch) { Bitmap tb = loadThumb(it); if (tb != null) strip.add(tb); }
        new AlertDialog.Builder(this)
            .setCustomTitle(titleRow(chainText(ch), strip))
            .setItems(new String[]{"Достроить: что после «" + ch.get(ch.size() - 1).name + "»…", "Править по шагам с начала", "Разорвать все связи этой цепочки"},
                new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int which) {
                    if (which == 0) chainStep(ch.get(ch.size() - 1).id);
                    else if (which == 1) chainStep(ch.get(0).id);
                    else {
                        for (Merge.MItem it : ch) Merge.setNext(cfg, it.id, null);
                        render();
                        chainsDialog();
                    }
                }
            })
            .setNegativeButton("Назад", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) { chainsDialog(); }
            })
            .show();
    }

    private void chainSingles(final List<List<Merge.MItem>> singles) {
        List<Entry> es = new ArrayList<>();
        for (List<Merge.MItem> s : singles) es.add(entry(s.get(0)));
        pickDialog("С какого предмета начать цепочку?", null, es, new Pick() {
            @Override public void pick(int which) { chainStep(singles.get(which).get(0).id); }
        }, "Назад", new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int w) { chainsDialog(); }
        });
    }

    private void chainStart() {
        final List<Merge.MItem> list = new ArrayList<>();
        for (Merge.MItem it : Merge.load(cfg)) if (!it.empty()) list.add(it);
        List<Entry> es = new ArrayList<>();
        for (Merge.MItem it : list) es.add(entry(it));
        pickDialog("Первый предмет цепочки (самый младший)", null, es, new Pick() {
            @Override public void pick(int which) { chainStep(list.get(which).id); }
        }, "Назад", new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int w) { chainsDialog(); }
        });
    }

    /** Один шаг мастера: что получается после prev. Выбранный предмет становится новым prev. */
    private void chainStep(final String prev) {
        final Merge.MItem from = find(prev);
        if (from == null) return;
        // кандидаты: предметы, которые ещё ничьи «следующие» (или уже следующие у этого), и не из этой же цепочки
        List<Merge.MItem> all = new ArrayList<>();
        for (Merge.MItem it : Merge.load(cfg)) if (!it.empty()) all.add(it);
        java.util.Set<String> used = new java.util.HashSet<>(), pointed = new java.util.HashSet<>();
        for (List<Merge.MItem> ch : Merge.chains(all)) {
            for (Merge.MItem it : ch) if (it.id.equals(prev)) for (Merge.MItem x : ch) used.add(x.id);
        }
        for (Merge.MItem it : all) if (it.next != null) pointed.add(it.next);
        final List<Merge.MItem> list = new ArrayList<>();
        for (Merge.MItem it : all) if (!used.contains(it.id) && !pointed.contains(it.id)) list.add(it);
        final List<Entry> names = new ArrayList<>();
        names.add(new Entry("✔ Готово — на этом цепочка закончена"));
        names.add(new Entry("✂ Убрать связь после «" + from.name + "»"));
        for (Merge.MItem it : list) names.add(entry(it));
        Merge.MItem curNext = from.next != null ? find(from.next) : null;
        List<Bitmap> head = thumbsOf(from);
        if (curNext != null) head.addAll(thumbsOf(curNext));
        pickDialog(null, titleRow("После «" + from.name + "» получается:" + (curNext != null ? " (сейчас: " + curNext.name + ")" : ""), head), names, new Pick() {
            @Override public void pick(int which) {
                if (which == 0) { render(); chainsDialog(); }
                else if (which == 1) { Merge.setNext(cfg, prev, null); render(); chainsDialog(); }
                else {
                    Merge.MItem to = list.get(which - 2);
                    if (Merge.setNext(cfg, prev, to.id)) { render(); chainStep(to.id); }
                    else Toast.makeText(MergeActivity.this, "Так нельзя: цепочка замкнулась бы в кольцо", Toast.LENGTH_LONG).show();
                }
            }
        }, "Назад", new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int w) { chainsDialog(); }
        });
    }

    // ---------- запуск ----------
    private void startMode(final String mode) {
        final Engine e = Engine.get();
        if (e == null) { Ui.info(this, "Служба выключена", "Сначала включите службу «Duck Auto» в спецвозможностях (главный экран)."); return; }
        String p = e.problem(mode);
        if (p != null) { Ui.info(this, "Нужна настройка", p); return; }
        cfg.set("mode", Bot.SORT.equals(mode) ? Bot.MERGE : mode);   // «Упорядочить» — разовое действие, не режим
        String pkg = cfg.s("gamePkg");
        Intent launch = pkg == null ? null : getPackageManager().getLaunchIntentForPackage(pkg);
        Toast.makeText(this, "Откройте экран мерджа — бот начнёт через пару секунд.", Toast.LENGTH_LONG).show();
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            startActivity(launch);
        } else moveTaskToBack(true);
        h.postDelayed(new Runnable() {
            @Override public void run() {
                String err = e.start(mode);
                if (err != null) Toast.makeText(MergeActivity.this, err, Toast.LENGTH_LONG).show();
            }
        }, 3000);
    }
}
