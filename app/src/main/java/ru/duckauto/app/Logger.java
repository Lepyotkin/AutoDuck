package ru.duckauto.app;

import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Журнал в файле (до ~256 КБ, старое отбрасывается). Показывается в приложении, чтобы ошибки можно было прислать. */
final class Logger {
    private static File file;
    private static final long MAX = 256 * 1024;
    private static final SimpleDateFormat FMT = new SimpleDateFormat("dd.MM HH:mm:ss", Locale.US);

    static synchronized void init(File dir) { file = new File(dir, "duckauto.log"); }

    static synchronized void log(String tag, String msg) {
        Log.i("DuckAuto", tag + ": " + msg);
        if (file == null) return;
        try {
            if (file.length() > MAX) trim();
            FileOutputStream o = new FileOutputStream(file, true);
            try { o.write((FMT.format(new Date()) + " [" + tag + "] " + msg + "\n").getBytes("UTF-8")); } finally { o.close(); }
        } catch (IOException e) { /* журнал не должен ничего ломать */ }
    }

    private static void trim() throws IOException {
        RandomAccessFile f = new RandomAccessFile(file, "r");
        byte[] tail;
        try {
            long keep = MAX / 2;
            tail = new byte[(int) Math.min(keep, f.length())];
            f.seek(f.length() - tail.length);
            f.readFully(tail);
        } finally { f.close(); }
        FileOutputStream o = new FileOutputStream(file, false);
        try { o.write(tail); } finally { o.close(); }
    }

    static synchronized String read() {
        if (file == null || !file.exists()) return "";
        try {
            RandomAccessFile f = new RandomAccessFile(file, "r");
            try {
                byte[] b = new byte[(int) Math.min(64 * 1024, f.length())];
                f.seek(f.length() - b.length);
                f.readFully(b);
                return new String(b, "UTF-8");
            } finally { f.close(); }
        } catch (IOException e) { return "(журнал не прочитан: " + e + ")"; }
    }

    static synchronized void clear() { if (file != null) { //noinspection ResultOfMethodCallIgnored
        file.delete(); } }
}
