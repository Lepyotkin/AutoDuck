package ru.duckauto.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.text.InputType;

import java.util.List;

import ru.duckauto.core.Cfg;

/** Таблицы «редкость → уровень → число»: клики и предельные цены. Нажмите значение, чтобы изменить. */
public final class TableActivity extends Activity {
    static final String EXTRA_TABLE = "table";
    private Cfg cfg;
    private String table;
    private LinearLayout col;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        cfg = App.cfg(this);
        table = getIntent().getStringExtra(EXTRA_TABLE);
        if (!"clicks".equals(table) && !"maxPrice".equals(table)) table = "clicks";
        boolean clicks = "clicks".equals(table);
        col = Ui.screen(this, clicks ? "Клики по уткам" : "Предельные цены",
            clicks ? "Сколько раз нажать, чтобы накормить утку. «Остальные» — для уровней, которых нет в списке."
                   : "Если цена кормления выше — утку пропускаем. 0 — без предела. «Остальные» — для уровней, которых нет в списке.");
    }

    @Override protected void onResume() {
        super.onResume();
        render();
    }

    private static String rarityName(String r) {
        if ("?".equals(r)) return "Редкость не распознана";
        return r.charAt(0) + r.substring(1).toLowerCase();
    }

    private void render() {
        while (col.getChildCount() > 2) col.removeViewAt(2);
        for (final String rarity : Cfg.RARITIES) {
            LinearLayout card = Ui.card(this);
            card.addView(Ui.text(this, rarityName(rarity), 16.5f, Ui.TEXT, true));
            List<String> keys = cfg.tableLevels(table, rarity);
            for (final String k : keys) {
                final boolean def = "default".equals(k);
                final double v = cfg.tableValue(table, rarity, def ? null : Integer.valueOf(k), 0);
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
                row.addView(Ui.text(this, def ? "Остальные уровни" : "Уровень " + k, 15, Ui.TEXT, false),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                row.addView(Ui.pill(this, Ui.trim(v), Ui.TINT_BLUE, Ui.BLUE, 15));
                row.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View x) { edit(rarity, k, v, def); }
                });
                if (!def) {
                    row.setOnLongClickListener(new View.OnLongClickListener() {
                        @Override public boolean onLongClick(View x) { confirmRemove(rarity, k); return true; }
                    });
                }
                card.addView(Ui.divider(this));
                row.setBackground(Ui.ripple(Ui.round(0x00000000, Ui.dp(this, 10)), Ui.dp(this, 10), Ui.PRESS));
                card.addView(row);
            }
            card.addView(Ui.divider(this));
            card.addView(Ui.text(this, "Удерживайте строку уровня, чтобы удалить его", 12, Ui.SUB, false));
            card.addView(Ui.button(this, "+ Добавить уровень", Ui.GRAY, new View.OnClickListener() {
                @Override public void onClick(View x) { addLevel(rarity); }
            }));
            col.addView(card);
        }
    }

    private void edit(final String rarity, final String key, double cur, boolean def) {
        Ui.inputNumber(this, rarityName(rarity) + (def ? ": остальные уровни" : ": уровень " + key),
            "Значение", cur, 0, 1_000_000, true, new Ui.NumberResult() {
                @Override public void done(double v) {
                    cfg.setTable(table, rarity, key, v);
                    render();
                }
            });
    }

    private void addLevel(final String rarity) {
        final EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setHint("Номер уровня, например 6");
        new AlertDialog.Builder(this)
            .setTitle(rarityName(rarity) + ": новый уровень")
            .setView(e)
            .setPositiveButton("Добавить", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    try {
                        int lvl = Integer.parseInt(e.getText().toString().trim());
                        if (lvl < 1 || lvl > 99) return;
                        double base = cfg.tableValue(table, rarity, null, 0);
                        cfg.setTable(table, rarity, String.valueOf(lvl), base);
                        render();
                        edit(rarity, String.valueOf(lvl), base, false);
                    } catch (NumberFormatException ex) { /* пусто */ }
                }
            })
            .setNegativeButton("Отмена", null)
            .show();
    }

    private void confirmRemove(final String rarity, final String key) {
        new AlertDialog.Builder(this)
            .setTitle("Удалить уровень " + key + "?")
            .setMessage(rarityName(rarity) + ": для этого уровня будет действовать значение «Остальные уровни».")
            .setPositiveButton("Удалить", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) { cfg.removeTableLevel(table, rarity, key); render(); }
            })
            .setNegativeButton("Отмена", null)
            .show();
    }
}
