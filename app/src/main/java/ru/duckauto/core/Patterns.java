package ru.duckauto.core;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Тексты игры: признаки состояний утки, окна наград, ключевые слова для быстрого поиска. */
public final class Patterns {
    private Patterns() {}

    /** Длиннее — это не надпись карточки, а скрытый длинный текст WebView. */
    public static final int MAX_TXT = 400;

    // Признаки проверяются на тексте в ВЕРХНЕМ регистре (как в скрипте)
    public static final Pattern LEVEL = Pattern.compile("LVL\\s*(\\d+)\\s*(XL)?");
    public static final Pattern RARITY = Pattern.compile("\\b(UNCOMMON|COMMON|RARE|EPIC|LEGENDARY|MYTHIC)\\b");
    // «#UCK» не признак окна: оно есть и в «BORN TO #UCK» у утки, готовой к разведению
    public static final Pattern POPUP = Pattern.compile("DUCK\\s*READY|READY TO #UCK|АНОНИМНЫЕ СВЯЗИ|ПОДЕЛИСЬ ССЫЛКОЙ");
    public static final Pattern BREED = Pattern.compile("ГОТОВА К РАЗВЕДЕНИ|НАЧАТЬ РАЗВЕДЕНИЕ|BORN TO #UCK");
    public static final Pattern BUSY = Pattern.compile("ЗАНЯТА С ДРУГОЙ|НЕ БЕСПОКОИТЬ");
    public static final Pattern SALE = Pattern.compile("НА ПРОДАЖЕ|В ОЧЕРЕДИ НА РЫНКЕ|ПЕРЕЙТИ НА РЫНОК|ПРОДА[ЕЁ]ТСЯ");
    public static final Pattern LOCKED = Pattern.compile("НОВАЯ УТКА|КУПИ СЛОТ|НЕТ СВОБОДНОГО СЛОТА|ПОЛУЧИТЬ НОВЫЙ СЛОТ");
    public static final Pattern FEED = Pattern.compile("ЖМИ И КОРМИ");
    public static final Pattern CORN = Pattern.compile("CORN\\s*\\d", Pattern.CASE_INSENSITIVE);
    public static final Pattern PRICE = Pattern.compile("CORN\\s*(\\d[\\d\\s .,]*)\\s*([KMКМ])?", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    /** Окно игры, перекрывающее утку. act: "claim" — нажать «ЗАБРАТЬ», "close" — крестик в углу. */
    public static final class Win {
        public final String id, name, act;
        public final double fx, fy;       // запасные координаты кнопки «ЗАБРАТЬ» (доли экрана)
        public final Pattern re;          // признак окна в верхнем регистре
        public final String[] kw;         // те же слова для быстрого поиска
        Win(String id, String name, String act, double fx, double fy, String re, String... kw) {
            this.id = id; this.name = name; this.act = act; this.fx = fx; this.fy = fy;
            this.re = Pattern.compile(re);
            this.kw = kw;
        }
    }

    public static final Win[] WINS = {
        // Признак — только «…место в сытых играх»: «Сытые игры» и «Барабан удачи» бывают и кнопками на обычных экранах
        new Win("games", "Сытые игры", "claim", 0.30, 0.871, "МЕСТО В СЫТЫХ ИГРАХ", "место в сытых играх"),
        new Win("daily", "Ежедневная награда", "claim", 0.50, 0.865, "ЕЖЕДНЕВНАЯ НАГРАДА", "ежедневная награда"),
        new Win("born", "Награда за разведение", "claim", 0.50, 0.874, "РАЗВ[ЕЁ]Л УТОК|ПОЛУЧИЛ КОМИССИЮ",
                "развел уток", "развёл уток", "получил комиссию"),
        new Win("stage", "Выгнали со сцены", "close", 0, 0, "ВЫГНАЛИ СО СЦЕНЫ|ПОЛУЧИЛИ ФАНАТОВ|КИДАЛИ ПОМИДОРЫ",
                "выгнали со сцены", "получили фанатов", "кидали помидоры"),
        // «Скупщик»: большое окно обмена с крестиком в правом верхнем углу (верхняя кнопка «Закрыть» левее — это Telegram, её не трогаем)
        new Win("buyer", "Скупщик", "close", 0, 0, "ПОЛУЧИ ОТ СКУПЩИКА|ОБМЕНЯЙ НЕНУЖНОЕ НА НУЖНОЕ",
                "получи от скупщика", "обменяй ненужное")
    };

    public static Win win(String id) {
        for (Win w : WINS) if (w.id.equals(id)) return w;
        return null;
    }

    /** «Содержит любое из слов», без учёта регистра. */
    public static Pattern kw(String... words) {
        StringBuilder b = new StringBuilder();
        for (String w : words) {
            if (b.length() > 0) b.append('|');
            b.append(Pattern.quote(w));
        }
        return Pattern.compile(b.toString(), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    private static String[] concat(String[] a, String[] b) {
        String[] r = new String[a.length + b.length];
        System.arraycopy(a, 0, r, 0, a.length);
        System.arraycopy(b, 0, r, a.length, b.length);
        return r;
    }

    private static String[] winWords() {
        List<String> l = new ArrayList<>();
        for (Win w : WINS) for (String k : w.kw) l.add(k);
        return l.toArray(new String[0]);
    }

    /** Все слова карточки утки и окон — один проход по дереву экрана. */
    public static final Pattern KW_ALL = kw(concat(new String[]{
        "lvl", "common", "rare", "epic", "legendary", "mythic",
        "занята с другой", "не беспокоить", "продаж", "очереди на рынке", "перейти на рынок",
        "новая утка", "купи слот", "свободного слота", "новый слот", "жми и корми", "dmd corn",
        "готова к разведени", "начать разведение", "born to #uck",
        "duck ready", "ready to #uck", "анонимные связи", "поделись ссылкой"}, winWords()));

    /** Фоновое наблюдение во время кликов: окна, «Duck ready», «готова к разведению». */
    public static final Pattern KW_WATCH = kw(concat(new String[]{
        "duck ready", "ready to #uck", "анонимные связи", "поделись ссылкой",
        "готова к разведени", "начать разведение", "born to #uck"}, winWords()));

    public static final Pattern KW_POPUP = kw("duck ready", "ready to #uck", "анонимные связи", "поделись ссылкой");
    public static final Pattern KW_CLAIM = kw("забрать");
}
