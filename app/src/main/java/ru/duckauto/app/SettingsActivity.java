package ru.duckauto.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

import ru.duckauto.core.Ads;
import ru.duckauto.core.Cfg;
import ru.duckauto.core.Reader;
import ru.duckauto.core.Types.Zone;

/** Все настройки на одном экране, по разделам. Строки собираются заново после каждого изменения — подписи всегда актуальны. */
public final class SettingsActivity extends Activity {
    private Cfg cfg;
    private LinearLayout col;
    private EditText search;
    private final java.util.Set<String> open = new java.util.HashSet<>();
    /** Переключатели, которые прячут или показывают другие строки. */
    private static final java.util.Set<String> GATES = new java.util.HashSet<>(java.util.Arrays.asList(
        "priceCheck", "recheck", "mChestTap", "adsCloseReal", "mTourHunt"));
    private final List<Sec> secs = new java.util.ArrayList<>();
    private Sec cur;

    /** Раздел настроек: заголовок, карточка и его строки (для сворачивания и поиска). */
    private static final class Sec {
        String name;
        LinearLayout card, body, bar;
        TextView head, count, chev;
        final List<Rw> rows = new java.util.ArrayList<>();
    }

    private static final class Rw {
        View view, divider;
        String hay;
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        cfg = App.cfg(this);
        col = Ui.screen(this, "Настройки", "Изменения сохраняются сразу");
        String saved = getSharedPreferences("ui", MODE_PRIVATE).getString("setOpen", "Кормление");
        for (String n : saved.split("\\|")) if (n.length() > 0) open.add(n);
        search = new EditText(this);
        search.setSingleLine(true);
        search.setHint("🔍 Найти настройку…");
        search.setTextSize(15);
        Ui.field(this, search);
        search.setLayoutParams(Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 4, 0, 6));
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence c, int a, int b2, int d) { }
            @Override public void onTextChanged(CharSequence c, int a, int b2, int d) { applyFilter(); }
            @Override public void afterTextChanged(android.text.Editable e) { }
        });
        col.addView(search);
    }

    @Override protected void onResume() {
        super.onResume();
        render();
    }

    private void render() {
        // оставляем заголовок и строку поиска (три первых элемента), остальное строим заново
        while (col.getChildCount() > 3) col.removeViewAt(3);
        secs.clear();
        cur = null;

        head("Кормление");
        tog("priceCheck", "Проверять цену кормления", "Цена выше предела для уровня и редкости — утку пропускаем");
        if (cfg.b("priceCheck")) {
            tog("recheck", "Перепроверить цену после первых кликов", "Один раз: после нескольких кликов пауза и повторное чтение цены. Цена не ниже предела — не кормим, листаем дальше");
        }
        if (cfg.b("priceCheck") && cfg.b("recheck")) {
            num("recheckAfter", "Сколько кликов до проверки цены", null, 1, 50, "кл.", true, 1, null);
            num("recheckPause", "Пауза перед проверкой цены", "Чтобы цена успела обновиться", 0, 3000, "мс", true, 1, null);
        }
        if (cfg.b("priceCheck")) {
            tog("priceUnknownSkip", "Цена не прочиталась — пропускать утку", "Если выключено — такую утку кормят как обычно");
        }
        go("Клики по уткам", "Сколько раз нажать для каждой редкости и уровня", new Runnable() { @Override public void run() { table("clicks"); } });
        if (cfg.b("priceCheck")) {
            go("Предельные цены", "Выше этой цены утку не кормим (0 — без предела)", new Runnable() { @Override public void run() { table("maxPrice"); } });
        }
        num("xlMul", "Множитель кликов для XL", "Умножает число кликов у уток с пометкой XL", 0.1, 5, "×", false, 1, null);
        num("busyClicks", "Кликов у занятой утки", "«Занята с другой уткой»", 0, 50, "кл.", true, 1, null);
        txt("busyWords", "Надписи «утка занята»", "Через «|». Пусто — занятость не определять. Если вдруг все утки стали «занятыми» — в журнале (главный экран) видно, по какой надписи; уберите её отсюда");
        num("maxDucks", "Не больше уток за проход", "Защита от бесконечного цикла", 1, 1000, "шт.", true, 1, null);
        go("Зона кликов", "Сейчас: " + zoneText("zone") + ". Сюда бот нажимает, кормя утку", new Runnable() { @Override public void run() { zoneMenu("zone", "Зона кликов", "Область, куда нажимать при кормлении (по карточке утки).", false); } });
        head("Скорость кликов");
        num("pause", "Пауза между кликами", null, 0, 1000, "мс", true, 1, null);
        num("pressMs", "Длительность нажатия", null, 1, 200, "мс", true, 1, null);
        num("jitter", "Случайная добавка к паузе", "От 0 до этого значения", 0, 500, "мс", true, 1, "нет");
        num("batch", "Кликов в одном жесте", "Больше — быстрее. Если игра пропускает клики — уменьшите", 1, 10, "кл.", true, 1, null);
        num("postClickWait", "Ждать окно «Duck ready» после кликов", null, 0, 2000, "мс", true, 1, "не ждать");
        head("Чтение экрана");
        tog("readFront", "Читать только видимые надписи", "Игнорировать надписи, скрытые за окнами и другими экранами (они остаются в дереве экрана)");
        tog("readGameOnly", "Читать текст только в окне игры", "Быстрее и надёжнее, когда сверху другие приложения");
        go("Зона чтения текста", "Сейчас: " + zoneText("readZone") + ". Чем меньше зона, тем быстрее чтение", new Runnable() { @Override public void run() { zoneMenu("readZone", "Зона чтения текста", "Область, где видны уровень, редкость и цена кормления. Бот ищет надписи карточки только в ней.", true); } });
        num("scanTimeout", "Предел времени распознавания утки", null, 300, 10000, "мс", true, 1, null);
        num("priceWait", "Сколько ждать цену после распознавания", null, 0, 3000, "мс", true, 1, null);
        tog("showTiming", "Показывать время чтения в статусе", null);
        go("Проверить чтение карточки", "Откройте утку в игре — через 8 секунд бот покажет, что он видит", new Runnable() { @Override public void run() { testReader(); } });
        head("Листание");
        opt("nextMode", "Как менять утку", "Если утка после этого не сменилась — бот её не кормит", new String[]{"swipe", "tapRight", "tapDot"}, new String[]{"свайп по зоне", "нажатие справа на экране", "нажатие по шарику внизу"});
        if ("swipe".equals(cfg.s("nextMode"))) {
            go("Зона свайпа", "Сейчас: " + zoneText("swipeZone") + ", " + ("rl".equals(cfg.s("swipeDir")) ? "справа налево" : "слева направо") + ". Палец идёт по середине зоны от края до края", new Runnable() { @Override public void run() { swipeMenu(); } });
            opt("swipeDir", "Направление свайпа", "К следующей утке", new String[]{"rl", "lr"}, new String[]{"справа налево", "слева направо"});
            num("swipeDur", "Длительность свайпа", null, 50, 2000, "мс", true, 1, null);
        }
        if ("tapRight".equals(cfg.s("nextMode"))) {
            go("Нажатие справа", "Сейчас: " + pointText("tapPt") + ". Для режима «нажатие справа»", new Runnable() { @Override public void run() { pickPoint("tapPt", "Коснитесь места справа на экране, нажатие на которое переключает на следующую утку."); } });
        }
        if ("tapDot".equals(cfg.s("nextMode"))) {
            go("Шарик внизу", "Сейчас: " + pointText("dotPt") + ". Для режима «нажатие по шарику»: шарик следующей утки", new Runnable() { @Override public void run() { pickPoint("dotPt", "Коснитесь шарика внизу, который переключает на следующую утку (справа от текущего)."); } });
        }
        go("Показать, как бот листает", "На 6 секунд нарисует на экране зону со стрелкой и точки нажатий", new Runnable() { @Override public void run() { showSwipe(); } });
        num("afterSwipe", "Максимум ожидания после смены утки", "Дольше этого карточку не ждём", 300, 5000, "мс", true, 1, null);
        num("settleMin", "Минимальная пауза после смены утки", null, 0, 2000, "мс", true, 1, null);
        num("cardTol", "Насколько должна измениться карточка", "Иначе считаем, что утка не сменилась, и не кормим", 1, 100, "", true, 1, null);
        num("cardRetry", "Повторов, если утка не сменилась", "После них бот останавливается, ничего не кормя", 0, 5, "раз", true, 1, null);
        head("Реклама");
        num("adsMax", "Сколько реклам за проход", "Проход кончается и раньше, если у карточки «Скоро»", 0, 500, "шт.", true, 1, "пока доступны");
        num("adsRepeat", "Повторять проход каждые", "Для режима «Реклама»", 0, 1440, "мин", true, 1, "один раз");
        num("adsGap", "Пауза после получения награды", null, 0, 10000, "мс", true, 1, null);
        num("adsMaxWait", "Поиск рекламы: ждать не дольше", null, 10, 300, "с", true, 1, null);
        num("adsEndWait", "Настоящая реклама: ждать конец не дольше", "Бот её не закрывает — ждёт, пока закончится, и забирает награду", 10, 600, "с", true, 1, null);
        tog("adsCloseReal", "Закрывать настоящую рекламу крестиком", "Обычно не нужно. Включите, только если реклама сама не закрывается");
        if (cfg.b("adsCloseReal")) {
            num("adsPlayWait", "Закрывать крестиком через", "Только если включено закрытие рекламы", 5, 300, "с", true, 1, null);
            go("Запасной крестик рекламы", "Сейчас: " + pointText("adsX") + ". Нужен только если включено закрытие рекламы", new Runnable() { @Override public void run() { pickPoint("adsX", "Коснитесь крестика закрытия на экране рекламы. Сначала запустите рекламу в игре."); } });
        }
        go("Запасная кнопка «ЗАКРЫТЬ»", "Сейчас: " + pointText("adsCloseAt"), new Runnable() { @Override public void run() { pickPoint("adsCloseAt", "Коснитесь жёлтой кнопки «ЗАКРЫТЬ» на экране «Сейчас рекламы нет»."); } });
        go("Проверить, что видит бот в рекламе", "Откройте «Задания» → «Реклама» — через 8 секунд бот покажет, что он видит", new Runnable() { @Override public void run() { testAds(); } });
        head("Мердж");
        go("Поле и предметы мерджа", "Область поля, сетка, предметы, проверка", new Runnable() { @Override public void run() { startActivity(new Intent(SettingsActivity.this, MergeActivity.class)); } });
        go("Зона карточки предмета", "Сейчас: " + zoneText("mCardZone") + ". Где внизу видна карточка выбранного предмета («ЯЙЦО [6]»)", new Runnable() { @Override public void run() { zoneMenu("mCardZone", "Зона карточки предмета", "Область внизу экрана, где после нажатия на предмет показано его название и уровень.", false); } });
        txt("mCardIgnore", "Надписи, которые не название", "Регулярное выражение. Бот видит и надписи, спрятанные «за» карточкой («БОНУС СТАИ», «СОЕДИНИ УР. 1-2»), — те, что подходят сюда, он пропускает. Если в названии предмета оказался лишний текст — добавьте его через «|»");
        num("mCardWait", "Ждать карточку после нажатия", "Для автоназвания предметов", 200, 3000, "мс", true, 1, null);
        opt("mStrategy", "Порядок выбора пар", "Что соединять раньше внутри одной цепочки", new String[]{"list", "high", "low"}, new String[]{"по списку (внутри категории)", "старшие уровни первыми", "младшие уровни первыми"});
        num("mMulti", "Соединений за один жест", "Бот тянет сразу несколько пар. Если игра пропускает жесты — уменьшите", 1, 8, "шт.", true, 1, null);
        opt("mDragMode", "Способ перетаскивания", "Если предметы не поднимаются: «сам подбирать» начинает с простой линии (как в скрипте), а когда жесты не проходят, пробует с удержанием и запоминает, что сработало", new String[]{"auto", "line", "hold"}, new String[]{"сам подбирать", "простая линия", "с удержанием"});
        if (!"line".equals(cfg.s("mDragMode"))) {
            num("mHold", "Удержание перед переносом", "Только для способа «с удержанием»: сколько палец стоит на предмете, прежде чем потянуть", 10, 1000, "мс", true, 1, null);
        }
        num("mDrag", "Длительность переноса", "Быстрее — меньше времени на соединение; при сбоях бот сам замедляется", 40, 1500, "мс", true, 1, null);
        num("mGap", "Пауза между перетаскиваниями в пачке", null, 0, 1000, "мс", true, 1, "нет");
        num("mDelay", "Пауза между пачками", null, 0, 2000, "мс", true, 1, "нет");
        tog("mAdapt", "Сама подбирать скорость", "После серии удачных соединений ускоряется");
        num("mBusyPause", "Пауза, если соединения не проходят", "Вместо замедления жестов: бот ждёт, пока игра пишет «Подождите, завершаем объединения» или не принимает соединения. 0 — не ждать, а замедлять жесты", 0, 30, "с", false, 1, "замедлять");
        num("mWait", "Ждать результат соединения не дольше", "Если ячейки не изменились за это время — соединение не прошло", 300, 5000, "мс", true, 1, null);
        num("mSettle", "Ячейка успокоилась, если не менялась", "Конец анимации соединения", 50, 1000, "мс", true, 1, null);
        num("mTol", "Допуск распознавания предмета", "Больше — терпимее к анимации и бликам, но легче спутать похожие предметы. Смотрите «Что видит бот». Для одного предмета допуск можно задать отдельно: «Настроить мердж» → ✎ у предмета", 3, 60, "", false, 1, null);
        num("mCellTol", "Насколько должна измениться ячейка", "Чтобы считать соединение прошедшим", 2, 60, "", false, 1, null);
        num("mInset", "Отступ внутри ячейки", "Часть ячейки по краям, которую бот не смотрит (рамка, плитка)", 0, 0.4, "%", false, 100, null);
        tog("mChestTap", "Нажимать на сундук после открытия", "После «ОТКРЫТЬ СУНДУК» бот жмёт на сундук посреди экрана, пока предметы не упадут в очередь");
        num("mChestWait", "Ждать сундук после «ОТКРЫТЬ СУНДУК»", "Сколько ждать, пока сундук появится на экране, прежде чем нажимать", 0, 10000, "мс", true, 1, "не ждать");
        if (cfg.b("mChestTap")) {
            num("mChestTaps", "Сколько раз нажать на сундук", "Нажатий в любом случае; потом бот жмёт ещё, пока поле не вернулось", 0, 20, "раз", true, 1, "только пока поля нет");
            go("Где сундук при открытии", "Сейчас: " + pointText("mChestPt") + ". Куда нажимать, пока сундук открывается", new Runnable() { @Override public void run() { pickPoint("mChestPt", "Коснитесь сундука посреди экрана, пока он открывается (после «ОТКРЫТЬ СУНДУК»)."); } });
        }
        num("mIdle", "Пауза, если соединять нечего", null, 200, 10000, "мс", true, 1, null);
        num("mOpenGap", "Пауза перед повторным нажатием на готовый предмет", "Для предметов «открывать нажатием» (сундук без таймера)", 1000, 30000, "мс", true, 1, null);
        head("Турнир");
        tog("mTourAlso", "В режиме «Мердж» тоже сдавать заказы", "Между соединениями бот нажимает «СДАТЬ», когда кнопка появилась");
        tog("mTourHunt", "Подбирать предметы под заказы", "Заказ ждёт, а кнопки «СДАТЬ» нет — бот соединяет так, чтобы на поле появились недостающие предметы. Предметы с зелёной рамкой (нужны заказу) не трогает. Нужны настроенное поле и предметы в «Мердж»; без них бот только сдаёт заказы");
        if (cfg.b("mTourHunt")) {
            num("mTourHuntAfter", "Начать подбор через", "Сколько секунд заказ ждёт без кнопки «СДАТЬ», прежде чем бот начнёт соединять", 0.5, 120, "с", false, 1, null);
            num("mTourHuntAll", "Соединять что угодно через", "Если подходящих соединений нет и заказ ждёт столько секунд — бот соединяет всё подряд, как в «Мердже»", 0, 600, "с", false, 1, "только подбор");
        }
        tog("mTourMerge", "В режиме «Турнир» соединять всё подряд", "Выключено — в «Турнире» бот соединяет только то, что нужно для подбора. Включено — между сдачами работает как «Мердж» (подбор идёт первым)");
        num("mTourPoll", "Как часто смотреть полосу заказов", "Меньше — быстрее реакция, но чаще читается экран", 150, 5000, "мс", true, 1, null);
        num("mTourWait", "Ждать подтверждение сдачи", "Сколько ждать после нажатия, пока кнопка уйдёт", 800, 10000, "мс", true, 1, null);
        num("mTourRetry", "Пауза, если «СДАТЬ» не срабатывает", "После двух неудачных нажатий подряд", 1000, 120000, "мс", true, 1, null);
        txt("mTourBtn", "Надпись кнопки сдачи", "Регулярное выражение. Английская подпись игры перед текстом («button СДАТЬ») не мешает. Если надпись другая (например, «ОТДАТЬ»): ^(СДАТЬ|ОТДАТЬ)$");
        go("Область заказов", "Сейчас: " + zoneText("mTourZone") + ". Полоса над полем: утки у стойки и кнопка «СДАТЬ»", new Runnable() { @Override public void run() { zoneMenu("mTourZone", "Область заказов", "Область над полем мерджа, где видны покупатели и кнопка «СДАТЬ».", false); } });
        go("🔎 Проверить: видит ли бот кнопку", "Откройте экран мерджа с полосой заказов — через 8 секунд бот покажет, какие надписи видит в области и найдёт ли «СДАТЬ»", new Runnable() { @Override public void run() { testTour(); } });
        head("Окна и защита");
        tog("winClose", "Закрывать окна наград", "«Ежедневная награда», «Сытые игры» и другие");
        tog("mRewardAuto", "Закрывать окна наград по виду", "Жёлтую кнопку «Забрать» и белый крестик; кнопки с надписью про покупку не нажимает. Если одно место нажато больше 4 раз подряд — пауза");
        num("mWinEvery", "Проверять окна во время мерджа и турнира раз в", "Награды по виду и по тексту: бот сам закрывает всплывшие окна, пока идут соединения", 0, 120, "с", false, 1, "не проверять");
        tog("popupWatch", "Следить за окнами во время кликов", "Окно «Duck ready» и награды останавливают клики");
        tog("breedWatch", "Останавливать клики, когда утка готова к разведению", null);
        go("Крестик окна «Duck ready»", "Сейчас: " + pointText("popupClose"), new Runnable() { @Override public void run() { pickPoint("popupClose", "Коснитесь крестика закрытия окна «Duck ready»."); } });
        tog("mGuardField", "Пауза, если поле перестало распознаваться", "Всплыло окно или поле сдвинулось");
        tog("guard", "Пауза, если игра не на экране", "Нужна выбранная игра на главном экране");
        tog("guardResume", "Продолжать само, когда игра вернулась", null);
        tog("recover", "Восстановление после сбоев", "Перезапуск при ошибке; пауза при блокировке экрана");
        head("Остановка");
        num("stopMinutes", "Остановиться через", null, 0, 1440, "мин", false, 1, "не останавливать");
        num("mStopMerges", "Остановиться после соединений", null, 0, 100000, "шт.", true, 1, "не останавливать");
        num("mStopQueue", "Остановиться, когда в очереди яиц осталось не больше", "Число из надписи «Следующее яйцо и ещё N». Проверяется раз в пару секунд", 0, 1000000, "шт.", true, 1, "не останавливать");
        num("mQueueEvery", "Сверять очередь яиц с экраном каждые", "Очередь читается при запуске, дальше бот считает сам: одно соединение — минус одно яйцо. С экраном сверяется после этого числа соединений", 1, 1000, "соед.", true, 1, null);
        num("mIdleStop", "Остановиться, если соединять нечего", null, 0, 600, "мин", false, 1, "ждать");
        num("mTourMax", "Остановиться после сдач", "Сколько заказов сдать за запуск", 0, 100000, "шт.", true, 1, "не останавливать");
        num("mTourIdle", "Остановиться, если заказов нет", "Сколько минут можно ждать нового заказа (кнопки «СДАТЬ» нет)", 0, 600, "мин.", false, 1, "ждать сколько угодно");
        num("unknownStop", "Стоп, если не распознано подряд", "0 — не останавливаться", 0, 20, "шт.", true, 1, "выкл.");
        tog("vibrate", "Вибрация при остановке", null);
        head("Панель");
        tog("panelName", "Кнопка 🏷 «Снять и назвать» на панели", "Только в режиме «Мердж»: сама читает названия с карточек предметов и добавляет их в список. Выключите, чтобы убрать кнопку");
        tog("panelSnap", "Кнопка 📷 «Снять поле» на панели", "Только в режиме «Мердж»: снимает предметы с поля и открывает список найденного. Выключите, чтобы убрать кнопку");
        tog("panelAlways", "Панель видна во всех приложениях", "Иначе — только в игре");
        num("panelAlpha", "Прозрачность панели", "100% — непрозрачная", 0.3, 1, "%", false, 100, null);
        head("Данные");
        go("Экспорт настроек", "Всё одним файлом: настройки, предметы мерджа и их картинки. Сохраните куда удобно (память, Google Drive…)", new Runnable() { @Override public void run() { exportCfg(); } });
        go("Импорт настроек", "Выберите файл, сохранённый «Экспортом» (или резервную копию скрипта Duck Auto для AutoX.js)", new Runnable() { @Override public void run() { importCfg(); } });
        go("Вернуть настройки…", "Эталонные (проверенный набор) или значения по умолчанию", new Runnable() { @Override public void run() { resetMenu(); } });
        applyFilter();
    }

    // ---------- строки ----------
    private void head(final String t) {
        cur = new Sec();
        cur.name = t;
        cur.card = Ui.card(this);
        cur.card.setPadding(Ui.dp(this, 16), Ui.dp(this, 4), Ui.dp(this, 16), Ui.dp(this, 4));
        cur.head = Ui.text(this, t, 16, Ui.TEXT, true);
        cur.count = Ui.pill(this, "", Ui.TINT_GRAY, Ui.SUB, 12);
        cur.chev = Ui.text(this, "›", 22, Ui.SUB, false);
        cur.chev.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 2), 0);
        cur.bar = new LinearLayout(this);
        cur.bar.setOrientation(LinearLayout.HORIZONTAL);
        cur.bar.setGravity(Gravity.CENTER_VERTICAL);
        cur.bar.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 12));
        cur.bar.addView(cur.head, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        cur.bar.addView(cur.count);
        cur.bar.addView(cur.chev);
        final Sec me = cur;
        cur.bar.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!open.remove(me.name)) open.add(me.name);
                StringBuilder b = new StringBuilder();
                for (String n : open) b.append(n).append('|');
                getSharedPreferences("ui", MODE_PRIVATE).edit().putString("setOpen", b.toString()).apply();
                applyFilter();
            }
        });
        cur.card.addView(cur.bar);
        cur.body = new LinearLayout(this);
        cur.body.setOrientation(LinearLayout.VERTICAL);
        cur.card.addView(cur.body);
        col.addView(cur.card);
        secs.add(cur);
    }

    /** Поиск по названиям и подсказкам; без запроса — разделы сворачиваются и разворачиваются по нажатию на заголовок. */
    private void applyFilter() {
        String q = search == null ? "" : search.getText().toString().trim().toLowerCase(java.util.Locale.ROOT);
        boolean searching = q.length() > 0;
        for (Sec sec : secs) {
            int shown = 0;
            for (Rw r : sec.rows) {
                boolean ok = !searching || r.hay.contains(q);
                r.view.setVisibility(ok ? View.VISIBLE : View.GONE);
                if (r.divider != null) r.divider.setVisibility(ok && shown > 0 ? View.VISIBLE : View.GONE);
                if (ok) shown++;
            }
            boolean expanded = searching || open.contains(sec.name);
            sec.body.setVisibility(expanded ? View.VISIBLE : View.GONE);
            sec.card.setVisibility(searching && shown == 0 ? View.GONE : View.VISIBLE);
            sec.head.setText(sec.name);
            sec.head.setTextColor(expanded ? Ui.BLUE : Ui.TEXT);
            sec.count.setText(String.valueOf(searching ? shown : sec.rows.size()));
            sec.chev.setRotation(expanded ? 90 : 0);
            sec.chev.setTextColor(expanded ? Ui.BLUE : Ui.SUB);
            sec.bar.setPadding(0, Ui.dp(this, 12), 0, expanded ? Ui.dp(this, 4) : Ui.dp(this, 12));
        }
    }

    private LinearLayout row(String title, String sub, String value, View right, View.OnClickListener l) {
        Rw rw = new Rw();
        if (cur.rows.size() > 0) {
            rw.divider = Ui.divider(this);
            rw.divider.setLayoutParams(Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT, 1, 0, 0, 0, 0));
            cur.body.addView(rw.divider);
        }
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.addView(Ui.text(this, title, 15.5f, Ui.TEXT, false));
        if (sub != null) left.addView(Ui.text(this, sub, 12.5f, Ui.SUB, false));
        r.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (value != null) {
            boolean empty = "не задано".equals(value) || "не задан".equals(value);
            TextView pill = Ui.pill(this, value, empty ? Ui.TINT_GRAY : Ui.TINT_BLUE, empty ? Ui.SUB : Ui.BLUE, 13.5f);
            pill.setSingleLine(true);
            pill.setEllipsize(android.text.TextUtils.TruncateAt.END);
            pill.setMaxWidth(Ui.dp(this, 160));
            pill.setLayoutParams(Ui.lp(this, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 12, 0, 0, 0));
            r.addView(pill);
        }
        if (right != null) {
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rp.leftMargin = Ui.dp(this, 12);
            r.addView(right, rp);
        }
        if (l != null) {
            r.setOnClickListener(l);
            r.setBackground(Ui.ripple(Ui.round(0x00000000, Ui.dp(this, 10)), Ui.dp(this, 10), Ui.PRESS));
        }
        cur.body.addView(r);
        rw.view = r;
        rw.hay = (title + " " + (sub == null ? "" : sub)).toLowerCase(java.util.Locale.ROOT);
        cur.rows.add(rw);
        return r;
    }

    private void tog(final String key, String title, String sub) {
        final Switch sw = new Switch(this);
        sw.setChecked(cfg.b(key));
        sw.setClickable(false);
        row(title, sub, null, sw, new View.OnClickListener() {
            @Override public void onClick(View v) {
                cfg.set(key, Boolean.valueOf(!cfg.b(key)));
                sw.setChecked(cfg.b(key));
                Engine en = Engine.get();
                if (en != null) en.panel.update();   // кнопки панели зависят от настроек
                if (GATES.contains(key)) render();   // от этого переключателя зависят другие строки
            }
        });
    }

    /** scale: во сколько раз показываемое значение больше хранимого (для процентов — 100). zero — подпись для нуля. */
    private void num(final String key, final String title, String sub, final double min, final double max,
                     final String unit, final boolean integer, final double scale, final String zero) {
        double v = cfg.d(key) * scale;
        String shown = (zero != null && v == 0) ? zero : (integer ? String.valueOf(Math.round(v)) : Ui.trim(Math.round(v * 100) / 100.0)) + (unit.length() > 0 ? " " + unit : "");
        final String hint = sub == null ? title : sub;
        row(title, sub, shown, null, new View.OnClickListener() {
            @Override public void onClick(View x) {
                Ui.inputNumber(SettingsActivity.this, title, hint, cfg.d(key) * scale, min * scale, max * scale, integer, new Ui.NumberResult() {
                    @Override public void done(double nv) {
                        cfg.set(key, Double.valueOf(nv / scale));
                        render();
                    }
                });
            }
        });
    }

    private void txt(final String key, final String title, final String sub) {
        String v = cfg.s(key);
        row(title, sub, v == null || v.length() == 0 ? "не задано" : v, null, new View.OnClickListener() {
            @Override public void onClick(View x) {
                Ui.inputText(SettingsActivity.this, title, sub, cfg.s(key), true, new Ui.TextResult() {
                    @Override public void done(String nv) { cfg.set(key, nv); render(); }
                });
            }
        });
    }

    private void opt(final String key, String title, String sub, final String[] values, final String[] labels) {
        String cur = cfg.s(key);
        int idx = 0;
        for (int i = 0; i < values.length; i++) if (values[i].equals(cur)) idx = i;
        row(title, sub, labels[idx], null, new View.OnClickListener() {
            @Override public void onClick(View v) {
                new AlertDialog.Builder(SettingsActivity.this).setItems(labels, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) { cfg.set(key, values[which]); render(); }
                }).show();
            }
        });
    }

    private void go(String title, String sub, final Runnable action) {
        row(title, sub, null, Ui.text(this, "›", 24, Ui.SUB, false), new View.OnClickListener() {
            @Override public void onClick(View v) { action.run(); }
        });
    }

    // ---------- тексты ----------
    private String zoneText(String key) {
        Zone z = cfg.zone(key);
        if (z == null) return "весь экран";
        return Math.round(z.x1 * 100) + "–" + Math.round(z.x2 * 100) + "% × " + Math.round(z.y1 * 100) + "–" + Math.round(z.y2 * 100) + "%";
    }

    private String pointText(String key) {
        ru.duckauto.core.Types.Pt p = cfg.pt(key);
        return p == null ? "не задан" : Math.round(p.x * 100) + "% × " + Math.round(p.y * 100) + "%";
    }

    // ---------- выбор на экране ----------
    /** adjust — открыть текущую зону для подгонки стрелками (нет зоны — рамка по умолчанию); иначе обвести заново. */
    private void pickZone(final String key, String hint, boolean adjust) {
        Engine e = Engine.get();
        if (e == null) { Ui.info(this, "Служба выключена", "Включите службу «Duck Auto» на главном экране."); return; }
        Zone z = cfg.zone(key);
        double[] init = null;
        if (adjust) init = z != null ? new double[]{z.x1, z.y1, z.x2, z.y2} : new double[]{0.1, 0.3, 0.9, 0.7};
        moveTaskToBack(true);
        e.picker.zone(hint, init, null, new Picker.Result() {
            @Override public void done(double[] v) {
                if (v != null) cfg.setZone(key, v[0], v[1], v[2], v[3]);
                comeBack(v != null);
            }
        });
    }

    private void pickPoint(final String key, String hint) {
        Engine e = Engine.get();
        if (e == null) { Ui.info(this, "Служба выключена", "Включите службу «Duck Auto» на главном экране."); return; }
        moveTaskToBack(true);
        e.picker.pickPoint(hint, new Picker.Result() {
            @Override public void done(double[] v) {
                if (v != null) cfg.setPt(key, v[0], v[1]);
                comeBack(v != null);
            }
        });
    }

    // ---------- зона свайпа ----------
    private double[] swipeZoneArr() {
        Zone z = cfg.zone("swipeZone");
        return z != null ? new double[]{z.x1, z.y1, z.x2, z.y2} : new double[]{0.20, 0.37, 0.80, 0.53};
    }

    private void swipeMenu() {
        final String[] names = {"Подправить на экране (со стрелкой, по пикселям)", "Обвести заново", "Показать на экране", "Вернуть по умолчанию"};
        new AlertDialog.Builder(this)
            .setTitle("Зона свайпа")
            .setItems(names, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int which) {
                    if (which == 0) pickSwipe(true);
                    else if (which == 1) pickSwipe(false);
                    else if (which == 2) showSwipe();
                    else { cfg.set("swipeZone", Cfg.defaults().get("swipeZone")); render(); }
                }
            })
            .setNegativeButton("Отмена", null)
            .show();
    }

    private void pickSwipe(boolean adjust) {
        Engine e = Engine.get();
        if (e == null) { Ui.info(this, "Служба выключена", "Включите службу «Duck Auto» на главном экране."); return; }
        moveTaskToBack(true);
        e.picker.swipeZone("Зона свайпа: палец касается экрана на одном краю зоны (кружок) и идёт по её середине к другому (остриё стрелки). Откройте экран с уткой.",
            adjust ? swipeZoneArr() : null, "rl".equals(cfg.s("swipeDir")), new Picker.Result() {
                @Override public void done(double[] v) {
                    if (v != null) cfg.setZone("swipeZone", v[0], v[1], v[2], v[3]);
                    comeBack(v != null);
                }
            });
    }

    private void showSwipe() {
        Engine e = Engine.get();
        if (e == null) { Ui.info(this, "Служба выключена", "Включите службу «Duck Auto» на главном экране."); return; }
        String mode = cfg.s("nextMode");
        boolean tap = "tapRight".equals(mode) || "tapDot".equals(mode);
        ru.duckauto.core.Types.Pt p = cfg.pt("tapDot".equals(mode) ? "dotPt" : "tapPt");
        if (tap && p == null) { Ui.info(this, "Точка не задана", "Сначала укажите точку нажатия ниже: «Нажатие справа» или «Шарик внизу»."); return; }
        moveTaskToBack(true);
        if (tap) e.picker.showSwipe(null, true, new double[][]{{p.x, p.y}}, new String[]{"нажатие"}, 6000);
        else e.picker.showSwipe(swipeZoneArr(), "rl".equals(cfg.s("swipeDir")), null, null, 6000);
        Toast.makeText(this, "Откройте игру — разметка видна 6 секунд", Toast.LENGTH_LONG).show();
    }

    private void comeBack(boolean saved) {
        Engine e = Engine.get();
        if (e == null) return;
        e.dev.toast(saved ? "Сохранено" : "Отменено");
        try {
            Intent i = new Intent(e.svc, SettingsActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            e.svc.startActivity(i);
        } catch (RuntimeException ex) { /* система не разрешила — пользователь вернётся сам */ }
    }

    private void zoneMenu(final String key, String title, String msg, final boolean allowFull) {
        final List<String> names = new java.util.ArrayList<>();
        names.add("Обвести заново");
        names.add("Подправить стрелками, по пикселям");
        if (allowFull) names.add("Весь экран");
        final String hint = msg;
        new AlertDialog.Builder(this)
            .setTitle(title)
            .setItems(names.toArray(new String[0]), new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int which) {
                    if (which == 0) pickZone(key, hint, false);
                    else if (which == 1) pickZone(key, hint, true);
                    else { cfg.set(key, null); render(); }
                }
            })
            .setNegativeButton("Отмена", null)
            .show();
    }

    // ---------- проверки на живом экране ----------
    private void delayed(final String intro, final java.util.concurrent.Callable<String> job) {
        final Engine e = Engine.get();
        if (e == null) { Ui.info(this, "Служба выключена", "Включите службу «Duck Auto» на главном экране."); return; }
        Toast.makeText(this, intro + " Проверка через 8 секунд.", Toast.LENGTH_LONG).show();
        moveTaskToBack(true);
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    Thread.sleep(8000);
                    String s = job.call();
                    e.dev.status(s);
                    Logger.log("check", s.replace('\n', '|'));
                } catch (Exception ex) {
                    e.dev.status("Проверка не удалась: " + ex);
                }
            }
        }, "duckauto-check").start();
    }

    private void testReader() {
        final Engine e = Engine.get();
        delayed("Откройте в игре экран кормления.", new java.util.concurrent.Callable<String>() {
            @Override public String call() {
                Reader r = e.bot.reader;
                Reader.State s = r.analyze(r.items(), null);
                if (!s.known()) return "🔍 Карточка не распознана.\nПроверьте, что открыта утка, и что служба спецвозможностей включена. Если задана зона чтения — она должна охватывать карточку.";
                StringBuilder b = new StringBuilder("🔍 Вижу: ").append(r.describe(s));
                if (s.price != null) b.append("\nЦена кормления: ").append(Ui.trim(s.price));
                double lim = r.priceLimit(s);
                b.append("\nПредел цены: ").append(lim > 0 ? Ui.trim(lim) : "нет");
                b.append("\nКликов: ").append(r.clicksFor(s));
                b.append("\nЧтение заняло ~").append(r.lastScanMs).append(" мс");
                return b.toString();
            }
        });
    }

    private void testTour() {
        final Engine e = Engine.get();
        delayed("Откройте в игре экран мерджа с полосой заказов (утки у стойки).", new java.util.concurrent.Callable<String>() {
            @Override public String call() { return e.bot.tour.describe(); }
        });
    }

    private void testAds() {
        final Engine e = Engine.get();
        delayed("Откройте в игре «Задания» → «Реклама».", new java.util.concurrent.Callable<String>() {
            @Override public String call() {
                String full = Ads.explain(e.bot.ads.read());
                StringBuilder b = new StringBuilder("🔍 Реклама:\n");
                for (String line : full.split("\n")) if (line.contains("✔") || line.startsWith("Бот сделал бы") || line.startsWith("Надписей")) b.append(line).append('\n');
                return b.toString().trim();
            }
        });
    }

    // ---------- таблицы ----------
    private void table(String name) {
        Intent i = new Intent(this, TableActivity.class);
        i.putExtra(TableActivity.EXTRA_TABLE, name);
        startActivity(i);
    }

    // ---------- данные ----------
    private static final int REQ_EXPORT = 7101, REQ_IMPORT = 7102;

    /** Экспорт одним файлом: настройки, предметы мерджа и их миниатюры (внутри файла). Куда сохранить — выбираете в системном окне. */
    private void exportCfg() {
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json")
            .putExtra(Intent.EXTRA_TITLE, "DuckAuto-settings.json");
        try { startActivityForResult(i, REQ_EXPORT); }
        catch (RuntimeException e) { Ui.info(this, "Не получилось", "На телефоне нет окна сохранения файлов: " + e.getMessage()); }
    }

    private void importCfg() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        try { startActivityForResult(i, REQ_IMPORT); }
        catch (RuntimeException e) { Ui.info(this, "Не получилось", "На телефоне нет окна выбора файлов: " + e.getMessage()); }
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        try {
            if (req == REQ_EXPORT) writeExport(data.getData());
            else if (req == REQ_IMPORT) readImport(data.getData());
        } catch (Exception ex) {
            Ui.info(this, req == REQ_EXPORT ? "Не получилось сохранить" : "Не получилось загрузить", String.valueOf(ex.getMessage() != null ? ex.getMessage() : ex));
        }
    }

    @SuppressWarnings("unchecked")
    private void writeExport(android.net.Uri uri) throws java.io.IOException {
        java.util.Map<String, Object> top = new java.util.LinkedHashMap<>();
        top.put("app", "DuckAuto");
        top.put("version", Double.valueOf(1));
        top.put("cfg", ru.duckauto.core.Json.parseObject(cfg.exportJson()));
        java.util.Map<String, Object> thumbs = new java.util.LinkedHashMap<>();
        java.io.File[] fs = MergeActivity.thumbDir(this).listFiles();
        if (fs != null) {
            for (java.io.File f : fs) {
                if (!f.getName().endsWith(".png") || f.length() > 2_000_000) continue;
                java.io.FileInputStream in = new java.io.FileInputStream(f);
                try {
                    java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                    thumbs.put(f.getName(), android.util.Base64.encodeToString(bo.toByteArray(), android.util.Base64.NO_WRAP));
                } finally { in.close(); }
            }
        }
        top.put("thumbs", thumbs);
        java.io.OutputStream out = getContentResolver().openOutputStream(uri, "wt");
        if (out == null) throw new java.io.IOException("файл недоступен для записи");
        try { out.write(ru.duckauto.core.Json.pretty(top).getBytes("UTF-8")); } finally { out.close(); }
        Toast.makeText(this, "Сохранено в файл: настройки, предметы мерджа и " + thumbs.size() + " миниатюр", Toast.LENGTH_LONG).show();
    }

    /** Подходит файл этого приложения, а также резервная копия скрипта Duck Auto для AutoX.js (там миниатюр нет). */
    @SuppressWarnings("unchecked")
    private void readImport(android.net.Uri uri) throws java.io.IOException {
        java.io.InputStream in = getContentResolver().openInputStream(uri);
        if (in == null) throw new java.io.IOException("файл недоступен для чтения");
        String text;
        try {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bo.write(buf, 0, n);
                if (bo.size() > 40_000_000) throw new java.io.IOException("файл слишком большой");
            }
            text = bo.toString("UTF-8");
        } finally { in.close(); }
        if (!text.trim().startsWith("{")) throw new java.io.IOException("это не файл настроек Duck Auto");
        int n = cfg.importJson(text);
        int th = 0;
        try {
            Object t = ru.duckauto.core.Json.parseObject(text).get("thumbs");
            if (t instanceof java.util.Map) {
                java.io.File dir = MergeActivity.thumbDir(this);
                for (java.util.Map.Entry<String, Object> e : ((java.util.Map<String, Object>) t).entrySet()) {
                    String name = e.getKey();
                    if (!name.matches("[A-Za-z0-9_.\\-]+\\.png") || !(e.getValue() instanceof String)) continue;
                    byte[] png = android.util.Base64.decode((String) e.getValue(), android.util.Base64.DEFAULT);
                    java.io.FileOutputStream o = new java.io.FileOutputStream(new java.io.File(dir, name));
                    try { o.write(png); } finally { o.close(); }
                    th++;
                }
            }
        } catch (RuntimeException ex) { /* миниатюры не критичны */ }
        Toast.makeText(this, n > 0 ? "Применено настроек: " + n + (th > 0 ? ", миниатюр: " + th : "") : "Подходящих настроек не нашлось", Toast.LENGTH_LONG).show();
        render();
    }

    private void loadEtalon() {
        new AlertDialog.Builder(this)
            .setTitle("Загрузить эталонные настройки?")
            .setMessage("Все значения станут как в эталоне (в том числе поле мерджа и способ листания). Выбранная игра, счётчики и ваши предметы мерджа останутся. Советуем сначала сделать экспорт.")
            .setPositiveButton("Загрузить", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    try {
                        java.io.InputStream in = getAssets().open("etalon.json");
                        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                        byte[] buf = new byte[4096];
                        int n;
                        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                        in.close();
                        int k = cfg.importJson(out.toString("UTF-8"), true);
                        Toast.makeText(SettingsActivity.this, "Эталон загружен, настроек: " + k, Toast.LENGTH_LONG).show();
                        render();
                    } catch (Exception ex) {
                        Ui.info(SettingsActivity.this, "Не получилось", String.valueOf(ex));
                    }
                }
            })
            .setNegativeButton("Отмена", null)
            .show();
    }

    private void resetMenu() {
        new AlertDialog.Builder(this)
            .setTitle("Вернуть настройки")
            .setItems(new String[]{"Эталонные — проверенный набор значений", "По умолчанию — как после установки"}, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int which) {
                    if (which == 0) loadEtalon(); else resetAll();
                }
            })
            .setNegativeButton("Отмена", null)
            .show();
    }

    private void resetAll() {
        new AlertDialog.Builder(this)
            .setTitle("Сбросить настройки?")
            .setMessage("Все значения вернутся к исходным. Выбранная игра и счётчики останутся.")
            .setPositiveButton("Сбросить", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) { cfg.resetAllSettings(); render(); }
            })
            .setNegativeButton("Отмена", null)
            .show();
    }
}
