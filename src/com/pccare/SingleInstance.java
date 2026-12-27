package com.pccare;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Защита от одновременного запуска двух копий PC Care.
 * Блокировка держится на файле data\pc-care.lock, пока работает процесс;
 * после выхода программы Windows снимает её автоматически.
 */
final class SingleInstance {
    private static FileChannel channel;
    private static FileLock lock;

    private SingleInstance() {}

    /** Пытается занять место единственной копии. false — PC Care уже запущена. */
    static synchronized boolean acquire() {
        if (lock != null && lock.isValid()) return true;
        try {
            Path file = AppData.dataDir().resolve("pc-care.lock");
            FileChannel ch = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            FileLock l;
            try {
                l = ch.tryLock();
            } catch (OverlappingFileLockException e) {
                l = null;
            }
            if (l == null) {
                try { ch.close(); } catch (IOException ignored) {}
                return false;
            }
            channel = ch;
            lock = l;
            return true;
        } catch (IOException | SecurityException e) {
            // если файл блокировки недоступен, не мешаем запуску программы
            return true;
        }
    }
}
