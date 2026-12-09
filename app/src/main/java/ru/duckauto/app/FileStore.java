package ru.duckauto.app;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

import ru.duckauto.core.Cfg;

/** Хранение настроек в файле. Запись безопасная: сначала во временный файл, потом замена; прошлая версия остаётся в .bak. */
final class FileStore implements Cfg.Store {
    private final File file, tmp, bak;

    FileStore(File dir) {
        file = new File(dir, "config.json");
        tmp = new File(dir, "config.json.tmp");
        bak = new File(dir, "config.json.bak");
    }

    @Override public String load() {
        String s = read(file);
        if (s == null || s.trim().length() < 2) s = read(bak);   // основной файл повреждён — берём копию
        return s;
    }

    @Override public synchronized void save(String json) {
        try {
            FileOutputStream o = new FileOutputStream(tmp);
            try { o.write(json.getBytes("UTF-8")); o.getFD().sync(); } finally { o.close(); }
            if (file.exists()) {
                // копия прошлой версии: если запись оборвётся, настройки не пропадут
                //noinspection ResultOfMethodCallIgnored
                bak.delete();
                //noinspection ResultOfMethodCallIgnored
                file.renameTo(bak);
            }
            if (!tmp.renameTo(file)) throw new IOException("не удалось заменить файл настроек");
        } catch (IOException e) {
            Logger.log("config", "не удалось сохранить настройки: " + e);
        }
    }

    private static String read(File f) {
        if (!f.exists()) return null;
        try {
            InputStream in = new FileInputStream(f);
            try {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
                return b.toString("UTF-8");
            } finally { in.close(); }
        } catch (IOException e) {
            return null;
        }
    }
}
