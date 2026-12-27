package com.pccare;

import javax.swing.SwingUtilities;
import javax.swing.UIManager;

public final class Main {
    private Main() {}

    public static void main(String[] args) {
        // Портативный режим: все данные (бэкапы, журнал, временные файлы) — в папке data рядом с программой
        AppData.init();
        // доделываем удаление объектов, которые не удалось удалить в прошлый раз (например, после перезагрузки Windows)
        try { UnlockDelete.retryPendingAsync(); } catch (Throwable ignored) {}
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {}
        // встроенная антивирусная проверка: определить Защитник Windows и при необходимости обновить подписи
        // (работает только пока запущена программа, поток демон)
        try { Antivirus.startupInit(); } catch (Throwable ignored) {}
        // автоперехват установки: пока программа открыта, новые установщики отслеживаются в фоне
        try { InstallWatcher.start(); } catch (Throwable ignored) {}
        // фоновый PUA-монитор: новые нежелательные программы, автозагрузка и установщики
        try { GuardMonitor.start(); } catch (Throwable ignored) {}
        boolean background = false;
        if (args != null) {
            for (String a : args) {
                if ("--background".equalsIgnoreCase(a) || "--minimized".equalsIgnoreCase(a)) background = true;
            }
        }
        final boolean wantHidden = background;
        SwingUtilities.invokeLater(() -> {
            MainFrame frame = new MainFrame();
            boolean hidden = wantHidden && TraySupport.isInstalled();
            frame.setVisible(!hidden);
            if (hidden) {
                Toasts.muted("PC Care работает в фоне",
                        "Фоновый PUA-монитор запущен. Значок PC Care — в трее; щёлкните по нему, чтобы открыть окно.");
            }
        });
    }
}
