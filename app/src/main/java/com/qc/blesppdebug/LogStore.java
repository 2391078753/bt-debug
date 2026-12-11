package com.qc.blesppdebug;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 内存日志缓存（BLE / SPP 共享），点击保存时再写入用户指定位置与文件名
 */
public class LogStore {
    private static final int MAX_CACHE_CHARS = 2_000_000;
    private final StringBuilder cache = new StringBuilder(16 * 1024);
    private int entryCount = 0;

    public static String makeFileName() {
        return "log_" + new SimpleDateFormat("yyyy-MM-dd-HH-mm-ss", Locale.US).format(new Date()) + ".txt";
    }

    public synchronized void append(String text) {
        if (cache.length() + text.length() > MAX_CACHE_CHARS) {
            cache.delete(0, cache.length() / 2);
        }
        cache.append(text);
        entryCount++;
    }

    public synchronized void clear() {
        cache.setLength(0);
        entryCount = 0;
    }

    public synchronized int getEntryCount() {
        return entryCount;
    }

    public synchronized int getByteSize() {
        return cache.toString().getBytes(StandardCharsets.UTF_8).length;
    }

    public synchronized boolean isEmpty() {
        return cache.length() == 0;
    }

    /** 将全部缓存日志写入用户选定的目标流 */
    public synchronized long writeTo(OutputStream out) throws Exception {
        byte[] bytes = cache.toString().getBytes(StandardCharsets.UTF_8);
        out.write(bytes);
        out.flush();
        return bytes.length;
    }
}
