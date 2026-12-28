package com.pccare;

import javax.swing.SwingUtilities;
import javax.swing.UIManager;

public final class Main {
    private Main() {}

    public static void main(String[] args) {
        // системное сглаживание шрифтов: чёткие подписи без «мыла» на Windows
        System.setProperty("awt.useSystemAAFontSettings", "on");
        System.setProperty("swing.aatext", "true");
        // Портативный режим: все данные (бэкапы, журнал, временные файлы) — в папке data рядом с программой
        AppData.init();
        // одна копия PC Care: вторая показывает сообщение и закрывается
        if (!SingleInstance.acquire()) {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {}
            try { Theme.installDefaults(); } catch (Throwable ignored) {}
            SwingUtilities.invokeLater(() -> Theme.info(null, "PC Care",
                    "PC Care уже запущена. Одновременно может работать только одна копия программы."));
            return;
        }
        // доделываем удаление объектов, которые не удалось удалить в прошлый раз (например, после перезагрузки Windows)
        try { UnlockDelete.retryPendingAsync(); } catch (Throwable ignored) {}
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {}
        try { Theme.installDefaults(); } catch (Throwable ignored) {}
        // встроенная антивирусная проверка: определить Защитник Windows и при необходимости обновить подписи
        // (работает только пока запущена программа, поток демон)
        try { Antivirus.startupInit(); } catch (Throwable ignored) {}
        // автоперехват установки: пока программа открыта, новые установщики отслеживаются в фоне
        try { InstallWatcher.start(); } catch (Throwable ignored) {}
        // фоновый PUA-монитор: новые нежелательные программы, автозагрузка и установщики
        try { GuardMonitor.start(); } catch (Throwable ignored) {}
        // наблюдение за «Загрузками» и рабочим столом: новый установщик — карточка с предложением проверить
        try { InstallerFolderWatch.start(); } catch (Throwable ignored) {}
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
