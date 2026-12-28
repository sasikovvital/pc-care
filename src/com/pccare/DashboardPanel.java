package com.pccare;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.geom.Arc2D;
import java.io.File;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/** Главная страница: состояние памяти и дисков, краткие сведения и быстрые действия. */
@SuppressWarnings("serial")
public final class DashboardPanel extends Page implements Screen {
    private static final int CARD_RADIUS = 18;

    private record DiskInfo(String name, long total, long free) {}
    private record Info(long ramTotal, long ramFree, List<DiskInfo> disks, String os, String arch,
                        int cores, String uptime, String javaVer) {}

    private final Consumer<String> navigator;
    private final Consumer<File> installerChecker;
    private final RamCard ramCard = new RamCard();
    private final DisksCard diskCard = new DisksCard();
    private final JPanel topRow = new JPanel(new GridLayout(1, 2, 18, 0));
    private final JPanel statsRow = new JPanel(new GridLayout(1, 4, 18, 0));
    private final StatCard statSystem = new StatCard("Система", "monitor", Theme.CYAN);
    private final StatCard statCpu = new StatCard("Процессор", "cpu", Theme.NEON_MAGENTA);
    private final StatCard statUptime = new StatCard("Время работы", "clock", Theme.SUCCESS);
    private final StatCard statJava = new StatCard("Java", "terminal", Theme.WARN);
    private final JLabel status = Theme.plain("", 12.5f, Theme.MUTED);
    private final Theme.PillButton refreshBtn;
    private boolean loaded = false, busy = false;
    private long lastRefresh = 0;

    public DashboardPanel(Consumer<String> navigator, Consumer<File> installerChecker) {
        this.navigator = navigator;
        this.installerChecker = installerChecker;
        setTransferHandler(new InstallerDropHandler());

        boolean admin = Utils.isAdmin();
        addL(Theme.screenHeader("🏠", "Главная",
                "Состояние компьютера и быстрые действия. Программа ничего не удаляет без вашего подтверждения.",
                admin ? "Программа запущена от имени администратора — доступны все функции: системные папки, файл hosts, реестр и обслуживание."
                        : "Программа запущена без прав администратора. Системные папки, файл hosts, реестр HKLM и обслуживание могут быть недоступны. Для полного доступа закройте программу и запустите run.bat (от имени администратора)."));
        gap(18);

        topRow.setOpaque(false);
        topRow.add(ramCard);
        topRow.add(diskCard);
        addL(topRow);
        gap(18);

        statsRow.setOpaque(false);
        statsRow.add(statSystem);
        statsRow.add(statCpu);
        statsRow.add(statUptime);
        statsRow.add(statJava);
        addL(statsRow);
        gap(24);

        JPanel actionsHead = new JPanel(new BorderLayout());
        actionsHead.setOpaque(false);
        actionsHead.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel qaTitle = Theme.h2("Быстрые действия");
        qaTitle.setFont(Theme.font(Font.BOLD, 16f));
        JLabel qaSub = Theme.plain("Частые задачи в один клик", 12f, Theme.MUTED);
        actionsHead.add(qaTitle, BorderLayout.WEST);
        actionsHead.add(qaSub, BorderLayout.EAST);
        addL(actionsHead);
        gap(10);

        JPanel actions = new JPanel(new GridLayout(1, 5, 14, 0));
        actions.setOpaque(false);
        actions.add(new ActionTile("Очистить мусор", "Освободить диск", "sparkles", Theme.ACCENT, "junk", navigator));
        actions.add(new ActionTile("Процессы", "Что сейчас запущено", "activity", Theme.CYAN, "processes", navigator));
        actions.add(new ActionTile("Программы", "Установка и удаление", "box", Theme.NEON_MAGENTA, "programs", navigator));
        actions.add(new ActionTile("Проверить установщик", "Перетащите .exe или .msi сюда", "shield", Theme.SUCCESS, this::pickInstaller));
        actions.add(new ActionTile("Обслуживание", "SFC, DISM и сеть", "wrench", Theme.WARN, "maint", navigator));
        addL(actions);
        gap(10);
        JLabel dropHint = Theme.plain("Подсказка: перетащите файл установщика (.exe или .msi) на окно «Главной» — откроется мастер проверки: подпись, Защитник Windows, ClamAV, VirusTotal и вердикт перед запуском.", 12f, Theme.MUTED);
        dropHint.setAlignmentX(Component.LEFT_ALIGNMENT);
        addL(dropHint);
        gap(14);

        JPanel statusRow = new JPanel(new BorderLayout(12, 0));
        statusRow.setOpaque(false);
        statusRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        statusRow.add(status, BorderLayout.WEST);
        refreshBtn = new Theme.PillButton("Обновить", new Color(0x2A3A57), Theme.TEXT, new Theme.EmojiIcon("🔄", 13));
        refreshBtn.small();
        refreshBtn.setToolTipText("Обновить сведения о памяти, дисках и системе");
        refreshBtn.addActionListener(e -> refresh());
        statusRow.add(refreshBtn, BorderLayout.EAST);
        addL(statusRow);
        gap(12);

        buildEmpty();
        installInstallerDrop(this);
    }

    /** Перетаскивание установщика принимает вся «Главная»: панель и все её дочерние элементы. */
    private void installInstallerDrop(Component c) {
        if (c instanceof JComponent jc && jc.getTransferHandler() == null) {
            jc.setTransferHandler(new InstallerDropHandler());
        }
        if (c instanceof Container ct) {
            for (Component ch : ct.getComponents()) installInstallerDrop(ch);
        }
    }

    private void buildEmpty() {
        ramCard.reset();
        diskCard.reset();
        lockRow(topRow);
        statSystem.set("Загрузка…", "");
        statCpu.set("Загрузка…", "");
        statUptime.set("Загрузка…", "");
        statJava.set("Загрузка…", "");
        lockRow(statsRow);
    }

    @Override
    public void onShown() {
        if (!busy && (!loaded || System.currentTimeMillis() - lastRefresh > 20000)) refresh();
    }

    private void refresh() {
        if (busy) return;
        busy = true;
        refreshBtn.setEnabled(false);
        status.setText("Обновление данных…");
        Theme.async(() -> {
            Info info = collect();
            SwingUtilities.invokeLater(() -> applyInfo(info));
        }, () -> {
            if (busy) {
                busy = false;
                refreshBtn.setEnabled(true);
            }
        });
    }

    private void applyInfo(Info info) {
        ramCard.setInfo(info);
        diskCard.setInfo(info);
        statSystem.set(info.os, "разрядность: " + info.arch);
        statCpu.set(info.cores + " ядер/потоков", "архитектура " + info.arch);
        statUptime.set(info.uptime.isEmpty() ? "—" : info.uptime, "с момента включения");
        statJava.set(info.javaVer, "среда выполнения");
        lockRow(topRow);
        lockRow(statsRow);
        String time = Utils.stamp().substring(11).replace('-', ':');
        status.setText("Данные обновлены в " + time + " · обновятся при следующем открытии вкладки");
        busy = false;
        refreshBtn.setEnabled(true);
        loaded = true;
        lastRefresh = System.currentTimeMillis();
        revalidate();
        repaint();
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

    private static void lockRow(JPanel row) {
        int ph = row.getPreferredSize().height;
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, ph));
        row.setMinimumSize(new Dimension(0, ph));
        row.revalidate();
    }

    private static Color barColor(double pct) {
        return pct > 0.9 ? Theme.DANGER : pct > 0.75 ? Theme.WARN : Theme.ACCENT;
    }

    // ---------------------------------------------------------------- проверка установщика

    /** Диалог выбора установщика и открытие мастера проверки. */
    private void pickInstaller() {
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("Проверить установщик (.exe или .msi)");
        fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Установщики (*.exe, *.msi)", "exe", "msi"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File f = fc.getSelectedFile();
        if (f != null && f.isFile()) checkInstaller(f);
    }

    private void checkInstaller(File f) {
        if (f == null || !f.isFile()) return;
        if (installerChecker != null) installerChecker.accept(f);
    }

    private static boolean isInstallerName(String name) {
        if (name == null) return false;
        String low = name.toLowerCase(Locale.ROOT);
        return low.endsWith(".exe") || low.endsWith(".msi");
    }

    /** Перетаскивание файла установщика на «Главную»: открывает мастер проверки. */
    private final class InstallerDropHandler extends TransferHandler {
        @Override public boolean canImport(TransferSupport s) {
            return s.isDataFlavorSupported(DataFlavor.javaFileListFlavor);
        }

        @Override public boolean importData(TransferSupport s) {
            if (!canImport(s)) return false;
            try {
                Transferable t = s.getTransferable();
                @SuppressWarnings("unchecked")
                List<File> files = (List<File>) t.getTransferData(DataFlavor.javaFileListFlavor);
                if (files != null) {
                    for (File f : files) {
                        if (f != null && f.isFile() && isInstallerName(f.getName())) {
                            checkInstaller(f);
                            return true;
                        }
                    }
                }
                Theme.info(DashboardPanel.this, "Проверить установщик",
                        "Перетащите на «Главную» файл установщика с расширением <b>.exe</b> или <b>.msi</b>.");
            } catch (Exception ex) {
                Theme.info(DashboardPanel.this, "Проверить установщик", "Не удалось принять файл: " + ex.getMessage());
            }
            return false;
        }
    }

    // ---------------------------------------------------------------- painting helpers

    private static void paintCardBg(Graphics2D g, int w, int h, int radius, boolean hover, Color accent) {
        Color top = Theme.lighten(Theme.CARD, 0.022);
        Color bottom = Theme.darken(Theme.CARD, 0.08);
        if (hover && accent != null) {
            top = Theme.mix(top, accent, 0.10);
            bottom = Theme.mix(bottom, accent, 0.04);
        }
        Theme.gradientRound(g, 0, 0, w, h, radius, top, bottom, false);
        Color border = (hover && accent != null) ? Theme.alpha(accent, 140) : Theme.BORDER;
        Theme.drawRound(g, 0.5, 0.5, w - 1, h - 1, radius - 0.5, border, hover ? 1.25f : 1f);
        g.setPaint(new GradientPaint(radius, 1.2f, Theme.alpha(Color.WHITE, 24), w * 0.62f, 1.2f, Theme.alpha(Color.WHITE, 0)));
        g.fillRect(radius, 1, Math.max(0, w - radius * 2), 1);
    }

    private static void paintChip(Graphics2D g, int rightX, int centerY, String text, Color accent) {
        Font f = Theme.font(Font.BOLD, 11.5f);
        g.setFont(f);
        FontMetrics fm = g.getFontMetrics();
        int tw = fm.stringWidth(text);
        int w = tw + 30, h = 24;
        int x = rightX - w, y = centerY - h / 2;
        Theme.fillRound(g, x, y, w, h, 12, Theme.alpha(accent, 28));
        Theme.drawRound(g, x + 0.5, y + 0.5, w - 1, h - 1, 11.5, Theme.alpha(accent, 95), 1f);
        Theme.fillRound(g, x + 10, centerY - 3, 6, 6, 3, Theme.lighten(accent, 0.15));
        g.setColor(Theme.lighten(accent, 0.35));
        int ty = (int) Math.round(centerY + (fm.getAscent() - fm.getDescent()) / 2.0);
        g.drawString(text, x + 21, ty);
    }

    private static void drawLegendRow(Graphics2D g, int x, int y, String label, String value, Color dot, Color valueColor) {
        Font lf = Theme.font(Font.PLAIN, 12f);
        Font vf = Theme.font(Font.BOLD, 12.5f);
        g.setFont(lf);
        FontMetrics lfm = g.getFontMetrics();
        Theme.fillRound(g, x, y + 3, 7, 7, 3.5, dot);
        g.setColor(Theme.MUTED);
        g.drawString(label, x + 13, y + lfm.getAscent());
        g.setFont(vf);
        FontMetrics vfm = g.getFontMetrics();
        g.setColor(valueColor);
        g.drawString(value, x + 13 + lfm.stringWidth(label) + 8, y + vfm.getAscent() - 1);
    }

    private static String ellipsize(String s, FontMetrics fm, int maxW) {
        if (s == null) return "";
        if (maxW <= 0) return "";
        if (fm.stringWidth(s) <= maxW) return s;
        int ew = fm.stringWidth("…");
        if (ew > maxW) return "";
        StringBuilder sb = new StringBuilder();
        int w = 0;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            int cw = fm.charWidth(ch);
            if (w + cw + ew > maxW) break;
            sb.append(ch);
            w += cw;
        }
        return sb + "…";
    }

    private static String pluralDisks(int n) {
        int m10 = n % 10, m100 = n % 100;
        if (m10 == 1 && m100 != 11) return "диск";
        if (m10 >= 2 && m10 <= 4 && (m100 < 12 || m100 > 14)) return "диска";
        return "дисков";
    }

    // ---------------------------------------------------------------- RAM card

    private static final class RamCard extends JComponent {
        private Info info;
        private boolean ready;

        RamCard() {
            setOpaque(false);
        }

        void setInfo(Info info) {
            this.info = info;
            this.ready = true;
            revalidate();
            repaint();
        }

        void reset() {
            this.info = null;
            this.ready = false;
            revalidate();
            repaint();
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(480, 244);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.prep(g0);
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) { g.dispose(); return; }
            paintCardBg(g, w, h, CARD_RADIUS, false, Theme.ACCENT);
            int pad = 22;

            Font titleFont = Theme.font(Font.BOLD, 15.5f);
            g.setFont(titleFont);
            FontMetrics tfm = g.getFontMetrics();
            int headerCy = pad + 9;
            g.setColor(Theme.TEXT);
            g.drawString("Оперативная память", pad, (int) Math.round(headerCy + (tfm.getAscent() - tfm.getDescent()) / 2.0));

            long total = info == null || info.ramTotal <= 0 ? 0 : info.ramTotal;
            long free = info == null ? 0 : Math.max(0, Math.min(total, info.ramFree));
            boolean hasData = ready && info != null && total > 0;
            double pct = hasData ? Math.min(1, Math.max(0, (double) (total - free) / total)) : 0;
            Color bar = barColor(pct);

            String chipText;
            Color chipColor;
            if (!ready) { chipText = "Загрузка…"; chipColor = Theme.MUTED; }
            else if (!hasData) { chipText = "Нет данных"; chipColor = Theme.MUTED; }
            else if (pct > 0.90) { chipText = "Критично"; chipColor = Theme.DANGER; }
            else if (pct > 0.75) { chipText = "Высокая нагрузка"; chipColor = Theme.WARN; }
            else { chipText = "В норме"; chipColor = Theme.SUCCESS; }
            paintChip(g, w - pad, headerCy, chipText, chipColor);

            int contentTop = pad + 30;
            int contentH = h - contentTop - pad + 6;
            int d = 128;
            int ringX = pad;
            int ringY = contentTop + Math.max(0, (contentH - d) / 2);
            int th = 13;
            Graphics2D ring = (Graphics2D) g.create();
            ring.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            ring.setStroke(new BasicStroke(th, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            ring.setColor(new Color(0x222941));
            ring.draw(new Arc2D.Double(ringX + th / 2.0, ringY + th / 2.0, d - th, d - th, 0, 360, Arc2D.OPEN));
            if (hasData) {
                if (pct > 0.001) {
                    ring.setStroke(new BasicStroke(th + 6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    ring.setColor(Theme.alpha(bar, 26));
                    ring.draw(new Arc2D.Double(ringX + th / 2.0, ringY + th / 2.0, d - th, d - th, 90, -360 * pct, Arc2D.OPEN));
                    ring.setStroke(new BasicStroke(th, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    ring.setPaint(new GradientPaint(ringX, ringY, bar, ringX + d, ringY + d, Theme.lighten(bar, 0.28)));
                    ring.draw(new Arc2D.Double(ringX + th / 2.0, ringY + th / 2.0, d - th, d - th, 90, -360 * pct, Arc2D.OPEN));
                }
            }
            ring.dispose();

            int cx = ringX + d / 2;
            int cy = ringY + d / 2;
            if (hasData) {
                Font pf = Theme.font(Font.BOLD, 27f);
                g.setFont(pf);
                FontMetrics pfm = g.getFontMetrics();
                String ps = Math.round(pct * 100) + "%";
                g.setColor(Theme.TEXT);
                g.drawString(ps, cx - pfm.stringWidth(ps) / 2, cy + (int) Math.round((pfm.getAscent() - pfm.getDescent()) / 2.0) - 4);
                Font sf = Theme.font(Font.PLAIN, 11.5f);
                g.setFont(sf);
                FontMetrics sfm = g.getFontMetrics();
                String lbl = "занято";
                g.setColor(Theme.MUTED);
                g.drawString(lbl, cx - sfm.stringWidth(lbl) / 2, cy + 22);
            } else {
                Font mf = Theme.font(Font.BOLD, 16f);
                g.setFont(mf);
                FontMetrics mfm = g.getFontMetrics();
                String msg = ready ? "—" : "…";
                g.setColor(Theme.FAINT);
                g.drawString(msg, cx - mfm.stringWidth(msg) / 2, cy + (int) Math.round((mfm.getAscent() - mfm.getDescent()) / 2.0));
            }

            int bx = ringX + d + 24;
            int bw = w - pad - bx;
            if (bw > 40) {
                if (hasData) {
                    long used = Math.max(0, total - free);
                    Font bigF = Theme.font(Font.BOLD, 25f);
                    Font smF = Theme.font(Font.PLAIN, 13f);
                    g.setFont(bigF);
                    FontMetrics bfm = g.getFontMetrics();
                    String usedS = Utils.bytes(used);
                    String ofS = "из " + Utils.bytes(total);
                    int blockH = 106;
                    int top = ringY + Math.max(0, (d - blockH) / 2);
                    g.setColor(Theme.TEXT);
                    g.drawString(usedS, bx, top + bfm.getAscent());
                    int uw = bfm.stringWidth(usedS) + 8;
                    g.setFont(smF);
                    FontMetrics ofm = g.getFontMetrics();
                    if (uw + ofm.stringWidth(ofS) <= bw) {
                        g.setColor(Theme.MUTED);
                        g.drawString(ofS, bx + uw, top + bfm.getAscent() - 2);
                    }
                    int by = top + 44;
                    int bh = 8;
                    Theme.fillRound(g, bx, by, bw, bh, bh / 2.0, new Color(0x222941));
                    int fw = (int) Math.round(bw * pct);
                    if (fw > 0) {
                        Theme.gradientRound(g, bx, by, Math.min(bw, Math.max(fw, bh)), bh, bh / 2.0, bar, Theme.lighten(bar, 0.28), true);
                    }
                    int ly = by + bh + 16;
                    drawLegendRow(g, bx, ly, "Занято", usedS, bar, Theme.TEXT);
                    drawLegendRow(g, bx, ly + 21, "Свободно", Utils.bytes(free), Theme.SUCCESS, Theme.SAFE_TEXT);
                } else {
                    Font mf = Theme.font(Font.BOLD, 16f);
                    g.setFont(mf);
                    g.setColor(Theme.MUTED);
                    String msg = ready ? "Нет данных о памяти" : "Загрузка данных…";
                    g.drawString(ellipsize(msg, g.getFontMetrics(), bw), bx, ringY + d / 2 + 5);
                }
            }
            g.dispose();
        }
    }

    // ---------------------------------------------------------------- disks card

    private static final class DisksCard extends JComponent {
        private List<DiskInfo> disks = new ArrayList<>();
        private boolean ready;

        DisksCard() {
            setOpaque(false);
        }

        void setInfo(Info info) {
            disks = info == null || info.disks == null ? new ArrayList<>() : new ArrayList<>(info.disks);
            ready = true;
            revalidate();
            repaint();
        }

        void reset() {
            disks = new ArrayList<>();
            ready = false;
            revalidate();
            repaint();
        }

        @Override
        public Dimension getPreferredSize() {
            int rows = Math.max(1, disks.size());
            int h = 56 + rows * 42 + 10;
            return new Dimension(480, Math.max(244, h));
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.prep(g0);
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) { g.dispose(); return; }
            paintCardBg(g, w, h, CARD_RADIUS, false, Theme.CYAN);
            int pad = 22;

            Font tf = Theme.font(Font.BOLD, 15.5f);
            g.setFont(tf);
            FontMetrics tfm = g.getFontMetrics();
            int headerCy = pad + 9;
            g.setColor(Theme.TEXT);
            g.drawString("Накопители", pad, (int) Math.round(headerCy + (tfm.getAscent() - tfm.getDescent()) / 2.0));
            String chip = !ready ? "Загрузка…" : disks.size() + " " + pluralDisks(disks.size());
            paintChip(g, w - pad, headerCy, chip, ready ? Theme.CYAN : Theme.MUTED);

            int rowsTop = pad + 34;
            if (disks.isEmpty()) {
                g.setFont(Theme.font(Font.BOLD, 16f));
                g.setColor(Theme.MUTED);
                g.drawString(ready ? "Диски не найдены" : "Загрузка данных…", pad, rowsTop + 34);
                g.dispose();
                return;
            }
            int n = disks.size();
            int avail = h - rowsTop - pad + 2;
            int rowH = Math.max(34, Math.min(46, avail / n));
            int totalH = rowH * n;
            int startY = rowsTop + Math.max(0, (avail - totalH) / 2);
            Font nf = Theme.font(Font.BOLD, 13.5f);
            Font pf = Theme.font(Font.BOLD, 12.5f);
            Font sf = Theme.font(Font.PLAIN, 12f);
            for (int i = 0; i < n; i++) {
                DiskInfo d = disks.get(i);
                int y = startY + i * rowH;
                double pct = d.total <= 0 ? 0 : Math.min(1, Math.max(0, (double) (d.total - d.free) / d.total));
                Color bar = barColor(pct);

                g.setFont(nf);
                FontMetrics nfm = g.getFontMetrics();
                g.setColor(Theme.TEXT);
                g.drawString(d.name, pad, y + nfm.getAscent() + 1);
                int nx = pad + nfm.stringWidth(d.name) + 10;

                g.setFont(pf);
                FontMetrics pfm = g.getFontMetrics();
                String ps = Math.round(pct * 100) + "%";
                g.setColor(Theme.lighten(bar, 0.20));
                g.drawString(ps, w - pad - pfm.stringWidth(ps), y + pfm.getAscent() + 1);

                g.setFont(sf);
                FontMetrics sfm = g.getFontMetrics();
                g.setColor(Theme.MUTED);
                String sub = "свободно " + Utils.bytes(d.free) + " из " + Utils.bytes(d.total);
                int swMax = w - pad - 54 - nx;
                g.drawString(ellipsize(sub, sfm, swMax), nx, y + sfm.getAscent() + 2);

                int by = y + 22;
                int bh = 7;
                int full = w - 2 * pad;
                Theme.fillRound(g, pad, by, full, bh, bh / 2.0, new Color(0x222941));
                int fw = (int) Math.round(full * pct);
                if (fw > 0) {
                    Theme.gradientRound(g, pad, by, Math.min(full, Math.max(fw, bh)), bh, bh / 2.0, bar, Theme.lighten(bar, 0.28), true);
                }
            }
            g.dispose();
        }
    }

    // ---------------------------------------------------------------- stat card

    private static final class StatCard extends JComponent {
        private final String title;
        private final String iconName;
        private final Color accent;
        private String value = "…";
        private String hint = "";

        StatCard(String title, String iconName, Color accent) {
            this.title = title;
            this.iconName = iconName;
            this.accent = accent;
            setOpaque(false);
        }

        void set(String value, String hint) {
            this.value = value == null || value.isBlank() ? "—" : value;
            this.hint = hint == null ? "" : hint;
            repaint();
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(200, 92);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.prep(g0);
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) { g.dispose(); return; }
            paintCardBg(g, w, h, 16, false, accent);
            int pad = 16;
            int ts = 36;
            int ty = (h - ts) / 2;
            Theme.gradientRound(g, pad, ty, ts, ts, 11,
                    Theme.mix(Theme.SURFACE_2, accent, 0.26), Theme.mix(Theme.SURFACE, accent, 0.10), false);
            Theme.drawRound(g, pad + 0.5, ty + 0.5, ts - 1, ts - 1, 10.5, Theme.alpha(accent, 90), 1f);
            Icons.paint(g, iconName, pad + (ts - 18) / 2.0, ty + (ts - 18) / 2.0, 18, Theme.lighten(accent, 0.30));

            int tx = pad + ts + 12;
            int tw = w - tx - 12;
            Font tF = Theme.font(Font.PLAIN, 11.5f);
            Font vF = Theme.font(Font.BOLD, 15f);
            Font hF = Theme.font(Font.PLAIN, 11.5f);
            FontMetrics tfm = g.getFontMetrics(tF), vfm = g.getFontMetrics(vF), hfm = g.getFontMetrics(hF);
            int blockH = tfm.getHeight() + 2 + vfm.getHeight() + (hint.isEmpty() ? 0 : 1 + hfm.getHeight());
            int y = (h - blockH) / 2;
            g.setFont(tF);
            g.setColor(Theme.MUTED);
            g.drawString(ellipsize(title, tfm, tw), tx, y + tfm.getAscent());
            y += tfm.getHeight() + 2;
            g.setFont(vF);
            g.setColor(Theme.TEXT);
            g.drawString(ellipsize(value, vfm, tw), tx, y + vfm.getAscent());
            y += vfm.getHeight() + 1;
            if (!hint.isEmpty()) {
                g.setFont(hF);
                g.setColor(Theme.FAINT);
                g.drawString(ellipsize(hint, hfm, tw), tx, y + hfm.getAscent());
            }
            g.dispose();
        }
    }

    // ---------------------------------------------------------------- quick action tile

    private static final class ActionTile extends JComponent {
        private final String title, subtitle, iconName, navKey;
        private final Color accent;
        private final Consumer<String> navigator;
        private final Runnable action;
        private boolean hover, press;

        ActionTile(String title, String subtitle, String iconName, Color accent, String navKey, Consumer<String> navigator) {
            this(title, subtitle, iconName, accent, navKey, navigator, null);
        }

        ActionTile(String title, String subtitle, String iconName, Color accent, Runnable action) {
            this(title, subtitle, iconName, accent, null, null, action);
        }

        private ActionTile(String title, String subtitle, String iconName, Color accent,
                           String navKey, Consumer<String> navigator, Runnable action) {
            this.title = title;
            this.subtitle = subtitle;
            this.iconName = iconName;
            this.accent = accent;
            this.navKey = navKey;
            this.navigator = navigator;
            this.action = action;
            setOpaque(false);
            setFocusable(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setToolTipText(title + " — " + subtitle);
            addMouseListener(new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
                @Override public void mouseExited(MouseEvent e) { hover = false; press = false; repaint(); }
                @Override public void mousePressed(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e)) { press = true; repaint(); }
                }
                @Override public void mouseReleased(MouseEvent e) { press = false; repaint(); }
                @Override public void mouseClicked(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e)) invoke();
                }
            });
            addFocusListener(new FocusAdapter() {
                @Override public void focusGained(FocusEvent e) { repaint(); }
                @Override public void focusLost(FocusEvent e) { repaint(); }
            });
            getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "pc-care-open");
            getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0), "pc-care-open");
            getActionMap().put("pc-care-open", new AbstractAction() {
                @Override public void actionPerformed(ActionEvent e) { invoke(); }
            });
        }

        private void invoke() {
            if (action != null) action.run();
            else if (navigator != null && navKey != null) navigator.accept(navKey);
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(220, 90);
        }

        @Override
        public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, 90);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.prep(g0);
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) { g.dispose(); return; }
            Color top = Theme.mix(Theme.lighten(Theme.CARD, 0.02), accent, hover ? 0.16 : 0.085);
            Color bottom = Theme.mix(Theme.darken(Theme.CARD, 0.06), accent, hover ? 0.06 : 0.015);
            if (press) {
                top = Theme.darken(top, 0.06);
                bottom = Theme.darken(bottom, 0.06);
            }
            Theme.gradientRound(g, 0, 0, w, h, 16, top, bottom, false);
            Theme.drawRound(g, 0.5, 0.5, w - 1, h - 1, 15.5, hover ? Theme.alpha(accent, 150) : Theme.BORDER, hover ? 1.3f : 1f);
            g.setPaint(new GradientPaint(16, 1.2f, Theme.alpha(Color.WHITE, hover ? 34 : 20), w * 0.62f, 1.2f, Theme.alpha(Color.WHITE, 0)));
            g.fillRect(16, 1, Math.max(0, w - 32), 1);

            int pad = 14;
            int ts = 36;
            int ty = (h - ts) / 2;
            Theme.gradientRound(g, pad, ty, ts, ts, 11,
                    Theme.mix(Theme.SURFACE_2, accent, hover ? 0.38 : 0.26), Theme.mix(Theme.SURFACE, accent, 0.10), false);
            Theme.drawRound(g, pad + 0.5, ty + 0.5, ts - 1, ts - 1, 10.5, Theme.alpha(accent, hover ? 140 : 85), 1f);
            Icons.paint(g, iconName, pad + (ts - 18) / 2.0, ty + (ts - 18) / 2.0, 18, Theme.lighten(accent, 0.34));

            int arrowSize = 14;
            int arrowX = w - pad - arrowSize + (hover ? 2 : 0);
            Icons.paint(g, "chevronRight", arrowX, (h - arrowSize) / 2.0, arrowSize, hover ? Theme.lighten(accent, 0.32) : Theme.FAINT);

            int tx = pad + ts + 11;
            int tw = arrowX - tx - 6;
            Font f1 = Theme.font(Font.BOLD, 13.5f);
            Font f2 = Theme.font(Font.PLAIN, 11.5f);
            FontMetrics m1 = g.getFontMetrics(f1), m2 = g.getFontMetrics(f2);
            int blockH = m1.getHeight() + 2 + m2.getHeight();
            int y = (h - blockH) / 2;
            g.setFont(f1);
            g.setColor(Theme.TEXT);
            g.drawString(ellipsize(title, m1, tw), tx, y + m1.getAscent());
            g.setFont(f2);
            g.setColor(hover ? Theme.TEXT_2 : Theme.MUTED);
            g.drawString(ellipsize(subtitle, m2, Math.max(10, tw)), tx, y + m1.getHeight() + 2 + m2.getAscent());
            if (isFocusOwner()) Theme.drawRound(g, 2, 2, w - 4, h - 4, 14, Theme.alpha(accent, 150), 1.3f);
            g.dispose();
        }
    }
}
