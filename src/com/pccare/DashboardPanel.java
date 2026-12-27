package com.pccare;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Главная страница: ОЗУ, диски, краткие сведения и быстрые действия. */
@SuppressWarnings("serial")
public final class DashboardPanel extends Page implements Screen {
    private record DiskInfo(String name, long total, long free) {}
    private record Info(long ramTotal, long ramFree, List<DiskInfo> disks, String os, String arch,
                        int cores, String uptime, String javaVer) {}

    private final Consumer<String> navigator;
    private final JPanel topRow = new JPanel(new GridLayout(1, 2, 16, 0));
    private final Theme.RoundedPanel ramCard = Theme.listCard();
    private final Theme.RoundedPanel diskCard = Theme.listCard();
    private final JPanel statsRow = new JPanel(new GridLayout(1, 4, 16, 0));
    private final JLabel status = Theme.plain("", 12.5f, Theme.MUTED);
    private boolean loaded = false, busy = false;
    private long lastRefresh = 0;

    public DashboardPanel(Consumer<String> navigator) {
        this.navigator = navigator;

        addL(Theme.screenHeader("🏠", "Главная",
                "Состояние компьютера и быстрые действия. Программа ничего не удаляет без вашего подтверждения."));
        gap(16);
        addL(Theme.tip("Начните с «Очистки мусора»: там сразу видно, сколько места можно освободить, и ничего не удаляется до нажатия кнопки. Остальные разделы — в меню слева."));
        gap(16);

        topRow.setOpaque(false);
        topRow.add(ramCard);
        topRow.add(diskCard);
        addL(topRow);
        gap(16);

        statsRow.setOpaque(false);
        addL(statsRow);
        gap(16);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        actions.setOpaque(false);
        Theme.PillButton b1 = new Theme.PillButton("Очистить мусор", Theme.ACCENT_DARK, Color.WHITE, new Theme.EmojiIcon("🧹", 15));
        b1.addActionListener(e -> navigator.accept("junk"));
        Theme.PillButton b2 = new Theme.PillButton("Процессы", new Color(0x2A3A57), Theme.TEXT, new Theme.EmojiIcon("📊", 14));
        b2.addActionListener(e -> navigator.accept("processes"));
        Theme.PillButton b3 = new Theme.PillButton("Программы", new Color(0x2A3A57), Theme.TEXT, new Theme.EmojiIcon("🧰", 14));
        b3.addActionListener(e -> navigator.accept("programs"));
        Theme.PillButton b4 = new Theme.PillButton("Обслуживание", new Color(0x2A3A57), Theme.TEXT, new Theme.EmojiIcon("🛠", 14));
        b4.addActionListener(e -> navigator.accept("maint"));
        actions.add(b1);
        actions.add(b2);
        actions.add(b3);
        actions.add(b4);
        addL(actions);
        gap(14);

        addL(status);
        gap(6);
        if (Utils.isAdmin()) {
            addL(Theme.safe("Программа запущена от имени администратора — доступны все функции: системные папки, файл hosts, реестр и обслуживание."));
        } else {
            addL(Theme.tip("Программа запущена без прав администратора. Системные папки, файл hosts, реестр HKLM и обслуживание могут быть недоступны. Для полного доступа закройте программу и запустите run.bat (от имени администратора)."));
        }

        buildEmpty();
    }

    private void buildEmpty() {
        fillRam(null);
        fillDisks(null);
        fillStats(null);
    }

    @Override
    public void onShown() {
        if (!busy && (!loaded || System.currentTimeMillis() - lastRefresh > 20000)) refresh();
    }

    private void refresh() {
        if (busy) return;
        busy = true;
        status.setText("Обновление данных…");
        Theme.async(() -> {
            Info info = collect();
            SwingUtilities.invokeLater(() -> {
                fillRam(info);
                fillDisks(info);
                fillStats(info);
                String time = Utils.stamp().substring(11);
                status.setText("Данные обновлены в " + time + ". Обновится при следующем открытии вкладки.");
                busy = false;
                loaded = true;
                lastRefresh = System.currentTimeMillis();
                revalidate();
                repaint();
            });
        }, () -> busy = false);
    }

    private Info collect() {
        long total = 0, free = 0;
        try {
            com.sun.management.OperatingSystemMXBean os =
                    ManagementFactory.getPlatformMXBean(com.sun.management.OperatingSystemMXBean.class);
            if (os != null) {
                total = os.getTotalMemorySize();
                free = os.getFreeMemorySize();
            }
        } catch (Throwable ignored) {}
        // если com.sun.management недоступен (урезанная среда) — честно покажем «нет данных», а не размер кучи JVM
        List<DiskInfo> disks = new ArrayList<>();
        File[] roots = File.listRoots();
        if (roots != null) {
            for (File r : roots) {
                try {
                    long t = r.getTotalSpace();
                    if (t <= 0) continue;
                    disks.add(new DiskInfo(r.getPath(), t, r.getUsableSpace()));
                } catch (Exception ignored) {}
            }
        }
        String uptime = "";
        try { uptime = Windows.uptime(); } catch (Exception ignored) {}
        return new Info(total, free, disks,
                System.getProperty("os.name", "Windows") + " " + System.getProperty("os.version", ""),
                System.getProperty("os.arch", ""), Runtime.getRuntime().availableProcessors(), uptime,
                System.getProperty("java.version", ""));
    }

    private static Color barColor(double pct) {
        return pct > 0.9 ? Theme.DANGER : pct > 0.75 ? Theme.WARN : Theme.ACCENT;
    }

    private void fillRam(Info info) {
        ramCard.removeAll();
        JLabel title = Theme.h2("Оперативная память");
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        ramCard.add(title);
        ramCard.add(Box.createVerticalStrut(14));
        if (info == null) {
            JLabel wait = Theme.plain("Загрузка данных…", 22f, Theme.MUTED);
            wait.setAlignmentX(Component.LEFT_ALIGNMENT);
            ramCard.add(wait);
        } else if (info.ramTotal <= 0) {
            JLabel na = Theme.htmlLabel("Не удалось получить данные о памяти в этой среде выполнения.", 420, 14f, Theme.MUTED);
            na.setAlignmentX(Component.LEFT_ALIGNMENT);
            ramCard.add(na);
        } else {
            long used = Math.max(0, info.ramTotal - info.ramFree);
            double pct = (double) used / info.ramTotal;
            JLabel big = new JLabel("<html>" + Utils.bytes(used)
                    + " <span style='font-size:13px;font-weight:normal;color:#92A4BF'>из " + Utils.bytes(info.ramTotal) + "</span></html>");
            big.setFont(Theme.font(Font.BOLD, 24f));
            big.setForeground(Theme.TEXT);
            big.setAlignmentX(Component.LEFT_ALIGNMENT);
            ramCard.add(big);
            ramCard.add(Box.createVerticalStrut(10));
            Theme.Bar bar = new Theme.Bar(pct, barColor(pct));
            bar.setAlignmentX(Component.LEFT_ALIGNMENT);
            ramCard.add(bar);
            ramCard.add(Box.createVerticalStrut(10));
            JLabel sub = Theme.plain("Занято " + Math.round(pct * 100) + "% · свободно " + Utils.bytes(info.ramFree), 12.5f, Theme.MUTED);
            sub.setAlignmentX(Component.LEFT_ALIGNMENT);
            ramCard.add(sub);
        }
        lockCard(ramCard);
    }

    private void fillDisks(Info info) {
        diskCard.removeAll();
        JLabel title = Theme.h2("Диски");
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        diskCard.add(title);
        diskCard.add(Box.createVerticalStrut(12));
        if (info == null) {
            JLabel wait = Theme.plain("Загрузка данных…", 14f, Theme.MUTED);
            wait.setAlignmentX(Component.LEFT_ALIGNMENT);
            diskCard.add(wait);
        } else {
            for (DiskInfo d : info.disks) {
                double pct = d.total <= 0 ? 0 : (double) (d.total - d.free) / d.total;
                JPanel line = new JPanel(new BorderLayout());
                line.setOpaque(false);
                line.setAlignmentX(Component.LEFT_ALIGNMENT);
                JLabel nm = Theme.plain(d.name, 14f, Theme.TEXT);
                nm.setFont(Theme.font(Font.BOLD, 14f));
                JLabel fr = Theme.plain("свободно " + Utils.bytes(d.free) + " из " + Utils.bytes(d.total), 12.5f, Theme.MUTED);
                line.add(nm, BorderLayout.WEST);
                line.add(fr, BorderLayout.EAST);
                Theme.lockHeight(line);
                diskCard.add(line);
                diskCard.add(Box.createVerticalStrut(5));
                Theme.Bar bar = new Theme.Bar(pct, barColor(pct));
                bar.setAlignmentX(Component.LEFT_ALIGNMENT);
                diskCard.add(bar);
                diskCard.add(Box.createVerticalStrut(11));
            }
            diskCard.add(Box.createVerticalStrut(0));
        }
        lockCard(diskCard);
    }

    private void fillStats(Info info) {
        statsRow.removeAll();
        if (info == null) {
            Theme.RoundedPanel c = statCard("Загрузка", "…", "");
            statsRow.add(c);
        } else {
            statsRow.add(statCard("Система", info.os, "разрядность: " + info.arch));
            statsRow.add(statCard("Процессор", info.cores + " ядер/потоков", "архитектура " + info.arch));
            statsRow.add(statCard("Время работы", info.uptime.isEmpty() ? "—" : info.uptime, "с момента включения"));
            statsRow.add(statCard("Java", info.javaVer, "среда выполнения"));
        }
        lockCard(statsRow);
        if (topRow.getParent() != null) {
            topRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, topRow.getPreferredSize().height));
        }
    }

    private Theme.RoundedPanel statCard(String title, String value, String hint) {
        Theme.RoundedPanel c = new Theme.RoundedPanel(14, Theme.CARD);
        c.setLayout(new BoxLayout(c, BoxLayout.Y_AXIS));
        c.setBorder(new javax.swing.border.EmptyBorder(14, 16, 14, 16));
        JLabel t = Theme.plain(title, 12f, Theme.MUTED);
        t.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel v = new JLabel("<html><body style='width:190px'>" + value + "</body></html>");
        v.setFont(Theme.font(Font.BOLD, 17f));
        v.setForeground(Theme.TEXT);
        v.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel h = Theme.plain(hint, 11.5f, Theme.MUTED);
        h.setAlignmentX(Component.LEFT_ALIGNMENT);
        c.add(t);
        c.add(Box.createVerticalStrut(6));
        c.add(v);
        if (!hint.isEmpty()) {
            c.add(Box.createVerticalStrut(4));
            c.add(h);
        }
        return c;
    }

    private static void lockCard(JComponent c) {
        Dimension d = c.getPreferredSize();
        c.setMaximumSize(new Dimension(Integer.MAX_VALUE, d.height));
        c.setMinimumSize(new Dimension(0, d.height));
        c.revalidate();
    }
}
