package com.pccare;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Раздел «Куки браузера»: просмотр cookies всех браузеров, медиа-поиск, проверка и удаление. */
@SuppressWarnings("serial")
public final class CookiesPanel extends Page implements Screen {
    private static final int MAX_VISIBLE = 200;
    private final Theme.RoundedPanel listCard = Theme.listCard();
    private final JTextField searchField = new JTextField();
    private final JComboBox<String> filterBox = new JComboBox<>(new String[]{
            "Все куки", "Медиа: история и куки", "Видео", "Аудио", "Фото", "Подозрительные",
            "Без зашифрованных", "Только зашифрованные", "Только нерасшифрованные"});
    private final JLabel status = Theme.plain("", 12.5f, Theme.MUTED);
    private final JLabel selectedLabel = Theme.plain("", 12.5f, Theme.MUTED);
    private final JProgressBar scanBar = new JProgressBar(0, 100);
    private BrowserHistoryPanel fullHistoryPanel;
    private final JTextArea out = Theme.outputArea(7);
    private final Theme.PillButton refreshBtn = new Theme.PillButton("Обновить", Theme.ACCENT_DARK, Color.WHITE, new Theme.EmojiIcon("🔄", 14));
    private final Theme.PillButton showAllBtn = new Theme.PillButton("Показать все", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.PillButton mediaBtn = new Theme.PillButton("Медиа-галерея", new Color(0x4C1D95), Color.WHITE, new Theme.EmojiIcon("🖼", 14));
    private final Theme.PillButton avBtn = new Theme.PillButton("Проверить антивирусом", new Color(0x2A3A57), Theme.TEXT, new Theme.EmojiIcon("🛡", 14));
    private final Theme.PillButton removeBtn = new Theme.PillButton("Удалить выбранные", Theme.DANGER_DARK, Color.WHITE);
    private final Theme.PillButton removeAllBtn = new Theme.PillButton("Удалить все куки", Theme.DANGER_DARK, Color.WHITE);

    private final List<BrowserCookies.Cookie> cookies = new ArrayList<>();
    private final List<BrowserCookies.HistoryItem> history = new ArrayList<>();
    private final Map<BrowserCookies.Cookie, JCheckBox> checks = new LinkedHashMap<>();
    private final Set<BrowserCookies.Cookie> selected = new LinkedHashSet<>();
    private final JPanel contentHost = new JPanel(new BorderLayout());
    private final JPanel cookiesContent = new JPanel();
    private final JPanel tabsRow = new JPanel(new GridLayout(2, 3, 8, 6));
    private final Map<String, Theme.SideButton> innerTabs = new LinkedHashMap<>();
    private String currentTab = "cookies";
    private boolean loaded = false, busy = false;

    public CookiesPanel() {
        addL(Theme.screenHeader("🍪", "Куки браузера",
                "Просмотр cookies и локальной истории Chrome, Edge, Яндекс Браузера, Opera, Brave, Vivaldi, Chromium и Firefox. "
                        + "Поиск медиа (аудио/фото/видео) идёт только по локальным историям и cookies — без разбора и проверки ссылок. "
                        + "Проверка антивирусом, удаление отдельных или всех cookies."));
        gap(16);
        addL(Theme.tip("Куки могут содержать данные входа на сайты — не копируйте их посторонним. "
                + "Медиа-поиск читает только локальные базы истории и cookies: ссылки не извлекаются из cookies, не открываются и не проверяются в интернете. "
                        + "Расшифровка работает для Chromium v10/v11 (DPAPI + AES-GCM); cookies v20 (App-Bound) защищены системной службой браузера и сторонними программами не расшифровываются — показываются как защищённые (без обхода защиты браузера). "
                        + "Базы читаются напрямую в режиме только чтения, без копирования в temp. "
                        + "Перед удалением закройте браузер — PC Care сделает резервную копию cookie-базы в data\\backups."));
        gap(14);

        tabsRow.setOpaque(false);
        tabsRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        addInnerTab("cookies", "🍪", "Куки");
        addInnerTab("photo", "🖼", "Фото");
        addInnerTab("audio", "🎵", "Аудио");
        addInnerTab("video", "🎬", "Видео");
        addInnerTab("downloads", "📥", "История загрузок");
        addInnerTab("history", "🕘", "Вся история");
        tabsRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, tabsRow.getPreferredSize().height));
        addL(tabsRow);
        gap(10);

        Theme.RoundedPanel settingsCard = new Theme.RoundedPanel(14, Theme.CARD);
        settingsCard.setLayout(new BoxLayout(settingsCard, BoxLayout.Y_AXIS));
        settingsCard.setBorder(new EmptyBorder(14, 16, 14, 16));
        settingsCard.setAlignmentX(Component.LEFT_ALIGNMENT);

        JPanel filterRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        filterRow.setOpaque(false);
        filterRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        filterRow.add(Theme.plain("Поиск:", 13f, Theme.MUTED));
        makeField(searchField, 300);
        searchField.setToolTipText("Поиск по домену, имени, пути, значению cookie, браузеру или заголовку истории");
        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { renderList(); }
            @Override public void removeUpdate(DocumentEvent e) { renderList(); }
            @Override public void changedUpdate(DocumentEvent e) { renderList(); }
        });
        filterRow.add(searchField);
        filterRow.add(Theme.plain("Фильтр:", 13f, Theme.MUTED));
        styleCombo(filterBox);
        filterBox.setSelectedIndex(0);
        filterBox.addActionListener(e -> renderList());
        filterRow.add(filterBox);
        settingsCard.add(filterRow);

        settingsCard.add(Box.createVerticalStrut(10));
        refreshBtn.addActionListener(e -> refresh());
        showAllBtn.addActionListener(e -> { searchField.setText(""); filterBox.setSelectedIndex(0); renderList(); });
        mediaBtn.addActionListener(e -> openMediaGallery());
        avBtn.addActionListener(e -> runAntivirus());
        removeBtn.addActionListener(e -> removeSelected());
        removeAllBtn.addActionListener(e -> removeAllCookies());
        removeBtn.setEnabled(false);
        removeAllBtn.setEnabled(false);
        mediaBtn.setEnabled(false);
        JPanel actionRow = Theme.buttonGrid(3, refreshBtn, showAllBtn, avBtn, removeBtn, removeAllBtn);
        settingsCard.add(actionRow);

        settingsCard.add(Box.createVerticalStrut(8));
        JPanel statusRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 0));
        statusRow.setOpaque(false);
        statusRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        statusRow.add(status);
        statusRow.add(selectedLabel);
        settingsCard.add(statusRow);
        scanBar.setStringPainted(true);
        scanBar.setString("");
        scanBar.setForeground(Theme.NEON_CYAN);
        scanBar.setBackground(Theme.INPUT);
        scanBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Theme.BORDER, 1, true), new EmptyBorder(2, 4, 2, 4)));
        scanBar.setAlignmentX(Component.LEFT_ALIGNMENT);
        scanBar.setMaximumSize(new Dimension(Integer.MAX_VALUE, 20));
        scanBar.setVisible(false);
        settingsCard.add(Box.createVerticalStrut(6));
        settingsCard.add(scanBar);

        cookiesContent.setLayout(new BoxLayout(cookiesContent, BoxLayout.Y_AXIS));
        cookiesContent.setOpaque(false);
        cookiesContent.setAlignmentX(Component.LEFT_ALIGNMENT);
        settingsCard.setAlignmentX(Component.LEFT_ALIGNMENT);
        listCard.setAlignmentX(Component.LEFT_ALIGNMENT);
        cookiesContent.add(settingsCard);
        cookiesContent.add(Box.createVerticalStrut(10));
        cookiesContent.add(listCard);
        cookiesContent.add(Box.createVerticalStrut(14));
        JComponent outCard = Theme.outputCard(out, 150);
        outCard.setAlignmentX(Component.LEFT_ALIGNMENT);
        cookiesContent.add(outCard);

        contentHost.setOpaque(false);
        contentHost.setAlignmentX(Component.LEFT_ALIGNMENT);
        addL(contentHost);
        showInnerTab("cookies");
        out.setText("Нажмите «Обновить» — PC Care прочитает локальные cookie-базы, историю и кэш браузеров напрямую (read-only).\n"
                + "Вкладки: «Куки», «Фото», «Аудио», «Видео», «История загрузок». "
                + "Расшифровка cookies: Chromium v10/v11 (DPAPI + AES-GCM); v20 App-Bound — защищён браузером, показываются метаданные.");
        updateButtons();
    }

    private void addInnerTab(String key, String icon, String label) {
        Theme.SideButton b = new Theme.SideButton(icon, label);
        b.setPreferredSize(new Dimension(184, 38));
        b.setMaximumSize(new Dimension(195, 38));
        b.addActionListener(e -> showInnerTab(key));
        innerTabs.put(key, b);
        tabsRow.add(b);
    }

    private void showInnerTab(String key) {
        currentTab = key;
        for (Map.Entry<String, Theme.SideButton> e : innerTabs.entrySet()) e.getValue().setActive(e.getKey().equals(key));
        contentHost.removeAll();
        if ("cookies".equals(key)) {
            contentHost.add(cookiesContent, BorderLayout.CENTER);
            contentHost.setMaximumSize(new Dimension(Integer.MAX_VALUE, contentHost.getPreferredSize().height));
        } else if ("downloads".equals(key)) {
            JPanel p = buildDownloadsPanel();
            contentHost.add(p, BorderLayout.CENTER);
            contentHost.setMaximumSize(new Dimension(Integer.MAX_VALUE, contentHost.getPreferredSize().height));
        } else if ("history".equals(key)) {
            if (fullHistoryPanel == null) fullHistoryPanel = new BrowserHistoryPanel();
            fullHistoryPanel.setPreferredSize(new Dimension(1000, 620));
            fullHistoryPanel.setMaximumSize(new Dimension(Integer.MAX_VALUE, 640));
            contentHost.add(fullHistoryPanel, BorderLayout.CENTER);
            contentHost.setMaximumSize(new Dimension(Integer.MAX_VALUE, 660));
        } else {
            int filter = "photo".equals(key) ? 1 : "audio".equals(key) ? 3 : 2;
            MediaGalleryDialog g = new MediaGalleryDialog(history, cookies, filter, true);
            g.setPreferredSize(new Dimension(1000, 620));
            g.setMaximumSize(new Dimension(Integer.MAX_VALUE, 620));
            contentHost.add(g, BorderLayout.CENTER);
            contentHost.setMaximumSize(new Dimension(Integer.MAX_VALUE, 640));
        }
        contentHost.revalidate();
        contentHost.repaint();
        revalidate();
        repaint();
    }

    private JPanel buildDownloadsPanel() {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setOpaque(false);
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel h = Theme.h2("История загрузок");
        h.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.add(h);
        JLabel sub = Theme.plain("Все загрузки браузеров (ZIP, EXE, PDF, документы, медиа) и журнал сохранений PC Care. Клик по строке загрузки — открыть файл с диска или исходную ссылку.", 12.5f, Theme.MUTED);
        sub.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.add(sub);
        p.add(Box.createVerticalStrut(10));

        List<BrowserCookies.HistoryItem> downloads = new ArrayList<>();
        for (BrowserCookies.HistoryItem hi : history) if (hi.fromDownload) downloads.add(hi);
        if (!downloads.isEmpty()) {
            JLabel bh = Theme.plain("Загрузки из браузеров: " + downloads.size(), 13f, Theme.TEXT);
            bh.setAlignmentX(Component.LEFT_ALIGNMENT);
            p.add(bh);
            p.add(Box.createVerticalStrut(6));
            Theme.RoundedPanel bcard = Theme.listCard();
            bcard.setAlignmentX(Component.LEFT_ALIGNMENT);
            int bn = 0;
            for (BrowserCookies.HistoryItem d : downloads) {
                if (bn++ >= 400) break;
                boolean exists = false;
                long fs = d.fileSize;
                try {
                    if (d.localPath != null && !d.localPath.isBlank()) {
                        java.nio.file.Path fp = java.nio.file.Path.of(d.localPath);
                        exists = java.nio.file.Files.isRegularFile(fp);
                        if (exists && fs <= 0) fs = java.nio.file.Files.size(fp);
                    }
                } catch (Exception ignored) {}
                Theme.RowPanel row = Theme.rowPanel();
                row.setBorder(new EmptyBorder(8, 8, 8, 8));
                StringBuilder sb = new StringBuilder();
                sb.append("<b>").append(esc(shorten(d.fileName, 75))).append("</b>")
                        .append(" <span style='color:").append(exists ? "#2DFFD3" : "#FACC15").append("'>")
                        .append(exists ? "· на диске" : "· файл удалён").append("</span>")
                        .append("<br><span style='color:#8EA3C4'>").append(esc(d.browser)).append(" / ").append(esc(d.profile))
                        .append(" · ").append(esc(d.lastVisitText == null ? "" : d.lastVisitText));
                if (fs > 0) sb.append(" · ").append(Utils.bytes(fs));
                if (!d.mimeType.isEmpty()) sb.append(" · ").append(esc(d.mimeType));
                sb.append("</span><br><span style='color:#607A9E;font-family:Consolas;font-size:11px'>")
                        .append(esc(shorten(exists ? d.localPath : (d.url == null ? "" : d.url), 130))).append("</span>");
                JLabel lbl = Theme.htmlLabel(sb.toString(), 760, 12.5f, Theme.MUTED);
                row.add(lbl, BorderLayout.CENTER);
                final boolean ex = exists;
                final BrowserCookies.HistoryItem item = d;
                attachRowClick(row, () -> openDownloadItem(item, ex));
                Theme.addRow(bcard, row);
            }
            p.add(bcard);
            p.add(Box.createVerticalStrut(12));
        }

        JLabel logH = Theme.plain("Журнал PC Care (медиа: скачано / ошибки / проигрывание)", 13f, Theme.TEXT);
        logH.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.add(logH);
        p.add(Box.createVerticalStrut(6));
        List<MediaDownloadLog.Entry> entries = MediaDownloadLog.readAll();
        if (entries.isEmpty()) {
            JLabel empty = Theme.plain("Записей PC Care пока нет. Скачайте файлы во вкладках «Фото», «Аудио» или «Видео».", 13f, Theme.MUTED);
            empty.setAlignmentX(Component.LEFT_ALIGNMENT);
            empty.setBorder(new EmptyBorder(6, 0, 10, 0));
            p.add(empty);
        } else {
            Theme.RoundedPanel card = Theme.listCard();
            card.setAlignmentX(Component.LEFT_ALIGNMENT);
            int n = 0;
            for (MediaDownloadLog.Entry e : entries) {
                if (n++ >= 200) break;
                Theme.RowPanel row = Theme.rowPanel();
                row.setBorder(new EmptyBorder(8, 0, 8, 0));
                String color = "Ошибка".equals(e.status) ? "#FF4D6D" : "Скачано".equals(e.status) ? "#2DFFD3"
                        : "Пропуск".equals(e.status) ? "#FACC15" : "#22D3EE";
                StringBuilder sb = new StringBuilder();
                sb.append("<b style='color:").append(color).append("'>").append(esc(e.status)).append("</b> · ")
                        .append(esc(shorten(e.fileName, 70)))
                        .append(" <span style='color:#8EA3C4'>· ").append(esc(e.format)).append("</span>");
                try { long sz = Long.parseLong(e.size); if (sz > 0) sb.append(" · ").append(Utils.bytes(sz)); } catch (Exception ignored) {}
                sb.append("<br><span style='color:#8EA3C4'>").append(esc(e.time)).append(" · ")
                        .append(esc(e.domain)).append(" · ").append(esc(e.browser)).append(" / ").append(esc(e.profile))
                        .append(" · ").append(esc(e.source)).append("</span>");
                if (e.message != null && !e.message.isEmpty()) {
                    sb.append("<br><span style='color:#FF4D6D'>Примечание/ошибка: ").append(esc(e.message)).append("</span>");
                }
                row.add(Theme.htmlLabel(sb.toString(), 760, 12.5f, Theme.MUTED), BorderLayout.CENTER);
                Theme.addRow(card, row);
            }
            p.add(card);
        }
        p.add(Box.createVerticalStrut(12));
        return p;
    }

    private static void attachRowClick(Component c, Runnable r) {
        c.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        c.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e)) r.run();
            }
        });
        if (c instanceof Container ct) for (Component ch : ct.getComponents()) attachRowClick(ch, r);
    }

    private void openDownloadItem(BrowserCookies.HistoryItem item, boolean existsOnDisk) {
        try {
            if (existsOnDisk && item.localPath != null && !item.localPath.isBlank()) {
                java.nio.file.Path fp = java.nio.file.Path.of(item.localPath);
                if (java.nio.file.Files.isRegularFile(fp)) {
                    if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                        Desktop.getDesktop().open(fp.toFile());
                    } else {
                        new ProcessBuilder("explorer.exe", "/select," + fp).start();
                    }
                    return;
                }
            }
            if (item.url != null && !item.url.isBlank() && Desktop.isDesktopSupported()
                    && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(java.net.URI.create(item.url));
                return;
            }
            Theme.info(this, "Загрузка", "Файл удалён с диска, а исходная ссылка недоступна.\n" + item.localPath);
        } catch (Exception e) {
            Theme.info(this, "Загрузка", "Не удалось открыть: " + e.getMessage());
        }
    }

    private static void makeField(JTextField f, int width) {
        f.setBackground(Theme.INPUT);
        f.setForeground(Theme.TEXT);
        f.setCaretColor(Theme.TEXT);
        f.setFont(Theme.font(Font.PLAIN, 13.5f));
        f.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Theme.BORDER, 1, true),
                new EmptyBorder(8, 12, 8, 12)));
        f.setPreferredSize(new Dimension(width, 36));
    }

    private static void styleCombo(JComboBox<String> cb) {
        cb.setUI(new javax.swing.plaf.basic.BasicComboBoxUI() {
            @Override protected JButton createArrowButton() {
                JButton b = new JButton("▾") {
                    @Override protected void paintComponent(Graphics g) {
                        Graphics2D g2 = (Graphics2D) g.create();
                        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                        g2.setColor(Theme.INPUT);
                        g2.fillRect(0, 0, getWidth(), getHeight());
                        g2.setColor(getModel().isRollover() ? Theme.ACCENT : Theme.NEON_CYAN);
                        g2.setFont(Theme.font(Font.BOLD, 13f));
                        FontMetrics fm = g2.getFontMetrics();
                        String s = "▾";
                        g2.drawString(s, Math.max(2, (getWidth() - fm.stringWidth(s)) / 2), (getHeight() - fm.getHeight()) / 2 + fm.getAscent());
                        g2.dispose();
                    }
                };
                b.setUI(new javax.swing.plaf.basic.BasicButtonUI());
                b.setFont(Theme.font(Font.BOLD, 13f));
                b.setForeground(Theme.NEON_CYAN);
                b.setBackground(Theme.INPUT);
                b.setOpaque(false);
                b.setContentAreaFilled(false);
                b.setFocusPainted(false);
                b.setBorder(new EmptyBorder(0, 8, 0, 8));
                b.setPreferredSize(new Dimension(30, 24));
                return b;
            }
            @Override public void paintCurrentValueBackground(Graphics g, Rectangle bounds, boolean hasFocus) {
                g.setColor(Theme.INPUT);
                g.fillRect(bounds.x, bounds.y, bounds.width, bounds.height);
            }
        });
        cb.setOpaque(true);
        cb.setBackground(Theme.INPUT);
        cb.setForeground(Theme.TEXT);
        cb.setFont(Theme.font(Font.PLAIN, 13f));
        cb.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Theme.BORDER, 1, true),
                new EmptyBorder(0, 4, 0, 0)));
        cb.setPreferredSize(new Dimension(270, 36));
        cb.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
                JLabel l = (JLabel) super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                l.setBackground(isSelected ? new Color(0x17324A) : Theme.INPUT);
                l.setForeground(Theme.TEXT);
                l.setFont(Theme.font(Font.PLAIN, 13f));
                l.setBorder(new EmptyBorder(5, 8, 5, 8));
                return l;
            }
        });
    }

    @Override
    public void onShown() {
        if (!loaded && !busy) refresh();
    }

    private void setBusy(boolean b) {
        busy = b;
        refreshBtn.setEnabled(!b);
        mediaBtn.setEnabled(!b && (!cookies.isEmpty() || !history.isEmpty()));
        avBtn.setEnabled(!b && !cookies.isEmpty());
        if (b) { removeBtn.setEnabled(false); removeAllBtn.setEnabled(false); }
        else updateButtons();
    }

    private void openMediaGallery() {
        if (busy) return;
        if (cookies.isEmpty() && history.isEmpty()) { refresh(); return; }
        MediaGalleryDialog.open(SwingUtilities.getWindowAncestor(this), history, cookies);
    }

    private void refresh() {
        if (busy) return;
        BrowserProcessControl.CloseResult closed = BrowserProcessControl.promptCloseIfRunning(this);
        final boolean closedAny = closed.closed > 0;
        final String closedMsg = closed.message;
        setBusy(true);
        scanBar.setVisible(true);
        scanBar.setIndeterminate(true);
        scanBar.setValue(0);
        status.setText("Поиск: чтение cookies и истории браузеров…");
        BrowserCookies.Progress progress = (text, pct) -> SwingUtilities.invokeLater(() -> {
            status.setText(text);
            if (pct >= 0) { scanBar.setIndeterminate(false); scanBar.setValue(Math.max(0, Math.min(100, pct))); }
            else scanBar.setIndeterminate(true);
        });
        Theme.async(() -> {
            List<String> notes = new ArrayList<>();
            if (closedAny) notes.add(closedMsg);
            else if (closed.remaining > 0) notes.add(closedMsg);
            progress.status("Поиск: чтение cookies браузеров…", 0);
            List<BrowserCookies.Cookie> list = BrowserCookies.loadAll(notes, progress);
            progress.status("Поиск: чтение истории, загрузок и кэша браузеров…", 0);
            List<BrowserCookies.HistoryItem> hist = BrowserCookies.loadHistory(notes, progress);
            SwingUtilities.invokeLater(() -> {
                cookies.clear();
                cookies.addAll(list);
                history.clear();
                history.addAll(hist);
                sortCookiesByHistory();
                selected.clear();
                checks.clear();
                loaded = true;
                renderList();
                setBusy(false);
                scanBar.setVisible(false);
                if (!"cookies".equals(currentTab)) showInnerTab(currentTab);
                int media = 0, susp = 0, dec = 0, enc = 0;
                for (BrowserCookies.Cookie c : cookies) {
                    if (!c.mediaKinds.isEmpty()) media++;
                    if (!c.suspicious.isEmpty()) susp++;
                    if (c.decrypted && c.encrypted) dec++;
                    if (c.encrypted && !c.decrypted) enc++;
                }
                StringBuilder sb = new StringBuilder();
                sb.append("Прочитано cookies: ").append(cookies.size())
                        .append(" · медиа в cookies: ").append(media)
                        .append(" · записей истории/загрузок/кэша: ").append(history.size())
                        .append(" · подозрительных: ").append(susp)
                        .append(" · расшифровано: ").append(dec)
                        .append(" · защищено без расшифровки: ").append(enc).append("\n");
                sb.append("Поиск медиа: локальные история, cookies, кэш и файлы профилей браузеров; базы читаются напрямую read-only, без копий в temp.\n");
                for (String n : notes) sb.append("• ").append(n).append("\n");
                out.setText(sb.toString());
            });
        }, () -> setBusy(false));
    }

    /** Сначала cookies, связанные с историей/медиа, затем остальные. */
    private void sortCookiesByHistory() {
        Set<String> hosts = new LinkedHashSet<>();
        for (BrowserCookies.HistoryItem h : history) {
            if (h.host != null && !h.host.isBlank()) hosts.add(h.host.toLowerCase(Locale.ROOT));
        }
        cookies.sort((a, b) -> Integer.compare(cookieRank(a, hosts), cookieRank(b, hosts)));
    }

    private static int cookieRank(BrowserCookies.Cookie c, Set<String> hosts) {
        String h = c.host == null ? "" : c.host.toLowerCase(Locale.ROOT);
        if (h.startsWith(".")) h = h.substring(1);
        if (!h.isEmpty()) {
            for (String hh : hosts) {
                if (hh.equals(h) || hh.endsWith("." + h) || h.endsWith("." + hh)) return 0;
            }
        }
        return c.mediaKinds.isEmpty() ? 2 : 1;
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String shorten(String s, int max) {
        if (s == null) return "";
        String t = s.replace("\r", " ").replace("\n", " ");
        return t.length() > max ? t.substring(0, max - 1) + "…" : t;
    }

    private boolean matches(BrowserCookies.Cookie c, String q, int filter) {
        if (filter == 1 && c.mediaKinds.isEmpty()) return false;
        if (filter == 2 && !c.mediaKinds.contains("Видео")) return false;
        if (filter == 3 && !c.mediaKinds.contains("Аудио")) return false;
        if (filter == 4 && !c.mediaKinds.contains("Фото")) return false;
        if (filter == 5 && c.suspicious.isEmpty()) return false;
        if (filter == 6 && c.encrypted && !c.decrypted) return false; // без нерасшифрованных
        if (filter == 7 && !c.encrypted) return false;                 // только зашифрованные
        if (filter == 8 && (!c.encrypted || c.decrypted)) return false; // только нерасшифрованные
        if (q.isEmpty()) return true;
        String hay = (c.browser + " " + c.profile + " " + c.host + " " + c.name + " " + c.path + " " + c.value + " "
                + String.join(" ", c.mediaKinds)).toLowerCase(Locale.ROOT);
        return hay.contains(q);
    }

    private boolean matchesHistory(BrowserCookies.HistoryItem h, String q, int filter) {
        if (filter < 1 || filter > 4) return false;
        if (filter == 2 && !h.mediaKinds.contains("Видео")) return false;
        if (filter == 3 && !h.mediaKinds.contains("Аудио")) return false;
        if (filter == 4 && !h.mediaKinds.contains("Фото")) return false;
        if (q.isEmpty()) return true;
        String hay = (h.browser + " " + h.profile + " " + h.host + " " + h.title + " " + String.join(" ", h.mediaKinds)).toLowerCase(Locale.ROOT);
        return hay.contains(q);
    }

    private void renderList() {
        listCard.removeAll();
        checks.clear();
        String q = searchField.getText() == null ? "" : searchField.getText().trim().toLowerCase(Locale.ROOT);
        int filter = filterBox.getSelectedIndex();
        int shown = 0, matched = 0;
        for (BrowserCookies.Cookie c : cookies) {
            if (!matches(c, q, filter)) continue;
            matched++;
            if (shown >= MAX_VISIBLE) continue;
            shown++;
            Theme.RowPanel row = Theme.rowPanel();
            row.setBorder(new EmptyBorder(10, 0, 10, 0));
            JCheckBox cb = Theme.check("", selected.contains(c));
            checks.put(c, cb);
            cb.addItemListener(ev -> {
                if (cb.isSelected()) selected.add(c); else selected.remove(c);
                updateButtons();
            });
            JPanel left = new JPanel(new BorderLayout());
            left.setOpaque(false);
            left.add(cb, BorderLayout.WEST);
            row.add(left, BorderLayout.WEST);

            StringBuilder sub = new StringBuilder();
            sub.append("<b style='color:#F4F8FF;font-size:13.5px'>").append(esc(c.host)).append("</b>");
            sub.append(" <span style='color:#8EA3C4'>· ").append(esc(c.name)).append("</span>");
            sub.append("<br><span style='color:#22D3EE'>").append(esc(c.browser)).append("</span>")
                    .append("<span style='color:#8EA3C4'> / ").append(esc(c.profile)).append(" · ").append(esc(c.path)).append("</span>");
            if (!c.mediaKinds.isEmpty()) {
                sub.append(" <span style='color:#E879F9'>· ").append(esc(BrowserCookies.mediaSummary(c))).append("</span>");
            }
            if (!c.suspicious.isEmpty()) {
                sub.append(" <span style='color:#FF4D6D'>· ").append(esc(shorten(BrowserCookies.suspiciousSummary(c), 120))).append("</span>");
            }
            if (c.lastAccessText != null && !c.lastAccessText.isEmpty()) {
                sub.append(" <span style='color:#6F86A8'>· доступ: ").append(esc(c.lastAccessText)).append("</span>");
            }
            sub.append("<br>");
            if (c.encrypted && !c.decrypted) {
                sub.append("<span style='color:#FACC15'>🔒 ").append(esc(c.protection)).append("</span>");
            } else {
                String val = c.value == null || c.value.isEmpty() ? "(пусто)" : c.value;
                sub.append("<span style='font-family:Consolas;font-size:11.5px;color:#CBD5E1'>")
                        .append(esc(shorten(val, 140))).append("</span>");
                if (c.encrypted) sub.append(" <span style='color:#2DFFD3'>· ").append(esc(c.protection)).append("</span>");
            }
            row.add(Theme.htmlLabel(sub.toString(), 760, 12.5f, Theme.MUTED), BorderLayout.CENTER);
            Theme.bindRow(row, cb);
            Theme.onRightClick(row, me -> showMenu(c, me));
            Theme.addRow(listCard, row);
        }
        if (filter >= 1 && filter <= 4) {
            for (BrowserCookies.HistoryItem h : history) {
                if (!matchesHistory(h, q, filter)) continue;
                matched++;
                if (shown >= MAX_VISIBLE) continue;
                shown++;
                Theme.RowPanel row = Theme.rowPanel();
                row.setBorder(new EmptyBorder(10, 0, 10, 0));
                JPanel left = new JPanel(new BorderLayout());
                left.setOpaque(false);
                JLabel mark = new JLabel(new Theme.EmojiIcon("🕘", 16));
                mark.setBorder(new EmptyBorder(0, 4, 0, 8));
                left.add(mark, BorderLayout.WEST);
                row.add(left, BorderLayout.WEST);
                StringBuilder hs = new StringBuilder();
                hs.append("<b style='color:#F4F8FF;font-size:13.5px'>").append(esc(shorten(h.title, 140))).append("</b>");
                hs.append(" <span style='color:#8EA3C4'>· История</span><br>");
                hs.append("<span style='color:#22D3EE'>").append(esc(h.browser)).append("</span>")
                        .append("<span style='color:#8EA3C4'> / ").append(esc(h.profile)).append("</span>");
                if (h.host != null && !h.host.isBlank()) hs.append("<span style='color:#8EA3C4'> · домен ").append(esc(h.host)).append("</span>");
                hs.append("<span style='color:#8EA3C4'> · посещений: ").append(h.visits).append("</span>");
                if (h.lastVisitText != null && !h.lastVisitText.isEmpty()) {
                    hs.append("<span style='color:#6F86A8'> · дата: ").append(esc(h.lastVisitText)).append("</span>");
                }
                hs.append(" <span style='color:#E879F9'>· ").append(esc(BrowserCookies.mediaSummary(h))).append("</span>");
                row.add(Theme.htmlLabel(hs.toString(), 760, 12.5f, Theme.MUTED), BorderLayout.CENTER);
                Theme.onRightClick(row, me -> showHistoryMenu(h, me));
                Theme.addRow(listCard, row);
            }
        }
        if (shown == 0) {
            JLabel l = Theme.plain(cookies.isEmpty() && history.isEmpty() ? "Нажмите «Обновить», чтобы прочитать cookies и историю браузеров."
                    : "По фильтру ничего не найдено.", 14f, Theme.MUTED);
            l.setAlignmentX(Component.LEFT_ALIGNMENT);
            l.setBorder(new EmptyBorder(14, 0, 14, 0));
            listCard.add(l);
        } else if (matched > shown) {
            JLabel more = Theme.plain("Показаны первые " + shown + " из " + matched + " совпадений — уточните поиск или фильтр.", 12.5f, Theme.MUTED);
            more.setAlignmentX(Component.LEFT_ALIGNMENT);
            more.setBorder(new EmptyBorder(10, 0, 6, 0));
            listCard.add(more);
        }
        listCard.revalidate();
        listCard.repaint();
        revalidate();
        repaint();
        status.setText(cookies.isEmpty() && history.isEmpty() ? "Данные не загружены"
                : "Cookies: " + cookies.size() + " · медиа истории: " + history.size() + " · показано: " + shown + " из " + matched);
        updateButtons();
    }

    private void updateButtons() {
        if (busy) { removeBtn.setEnabled(false); removeAllBtn.setEnabled(false); selectedLabel.setText(""); return; }
        removeBtn.setEnabled(!selected.isEmpty());
        removeBtn.setText(selected.isEmpty() ? "Удалить выбранные" : "Удалить выбранные (" + selected.size() + ")");
        removeAllBtn.setEnabled(!cookies.isEmpty());
        avBtn.setEnabled(!cookies.isEmpty());
        mediaBtn.setEnabled(!cookies.isEmpty() || !history.isEmpty());
        selectedLabel.setText("выбрано: " + selected.size());
    }

    private List<BrowserCookies.Cookie> chosen() {
        List<BrowserCookies.Cookie> res = new ArrayList<>();
        for (BrowserCookies.Cookie c : cookies) if (selected.contains(c)) res.add(c);
        return res;
    }

    private void showMenu(BrowserCookies.Cookie c, MouseEvent e) {
        JPopupMenu pm = Theme.popup();
        pm.add(Theme.item("Подробнее о куке", () -> showDetails(c)));
        pm.add(Theme.item("Удалить эту куку…", () -> deleteOne(c), !busy));
        pm.add(Theme.menuSeparator());
        pm.add(Theme.item("Копировать домен", () -> Theme.copyText(c.host)));
        if (!c.value.isEmpty()) pm.add(Theme.item("Копировать значение", () -> Theme.copyText(c.value)));
        pm.show(Theme.invokerOf(e, this), e.getX(), e.getY());
    }

    private void showHistoryMenu(BrowserCookies.HistoryItem h, MouseEvent e) {
        JPopupMenu pm = Theme.popup();
        pm.add(Theme.item("Подробнее о записи истории", () -> showHistoryDetails(h)));
        pm.add(Theme.item("Копировать заголовок", () -> Theme.copyText(h.title)));
        pm.add(Theme.item("Копировать домен", () -> Theme.copyText(h.host)));
        pm.show(Theme.invokerOf(e, this), e.getX(), e.getY());
    }

    private void showHistoryDetails(BrowserCookies.HistoryItem h) {
        StringBuilder b = new StringBuilder();
        b.append("<b style='font-size:14px'>").append(esc(h.title)).append("</b><br><br>");
        b.append("<b>Источник:</b> локальная история браузера<br>");
        b.append("<b>Браузер:</b> ").append(esc(h.browser)).append(" (").append(esc(h.profile)).append(")<br>");
        if (h.host != null && !h.host.isBlank()) b.append("<b>Домен:</b> ").append(esc(h.host)).append("<br>");
        b.append("<b>Посещений:</b> ").append(h.visits).append("<br>");
        if (h.lastVisitText != null && !h.lastVisitText.isEmpty()) b.append("<b>Посещено:</b> ").append(esc(h.lastVisitText)).append("<br>");
        b.append("<b>Медиа:</b> ").append(esc(BrowserCookies.mediaSummary(h))).append("<br><br>");
        b.append("Запись найдена по локальной истории браузера; ссылки не открывались и не проверялись.");
        Theme.info(this, "История — подробности", b.toString());
    }

    private void showDetails(BrowserCookies.Cookie c) {
        StringBuilder b = new StringBuilder();
        b.append("<b style='font-size:14px'>").append(esc(c.host)).append("</b><br><br>");
        b.append("<b>Имя:</b> ").append(esc(c.name)).append("<br>");
        b.append("<b>Браузер:</b> ").append(esc(c.browser)).append(" (").append(esc(c.profile)).append(")<br>");
        b.append("<b>Путь:</b> ").append(esc(c.path)).append("<br>");
        b.append("<b>Защита:</b> ").append(esc(c.protection)).append("<br>");
        if (c.lastAccessText != null && !c.lastAccessText.isEmpty()) b.append("<b>Последний доступ:</b> ").append(esc(c.lastAccessText)).append("<br>");
        if (c.createdText != null && !c.createdText.isEmpty()) b.append("<b>Создана:</b> ").append(esc(c.createdText)).append("<br>");
        b.append("<b>Secure / HttpOnly:</b> ").append(Theme.yesNo(c.secure)).append(" / ").append(Theme.yesNo(c.httpOnly)).append("<br>");
        if (!c.mediaKinds.isEmpty()) b.append("<b>Медиа:</b> ").append(esc(BrowserCookies.mediaSummary(c))).append("<br>");
        if (!c.suspicious.isEmpty()) b.append("<b>Проверка:</b> <span style='color:#FF4D6D'>").append(esc(BrowserCookies.suspiciousSummary(c))).append("</span><br>");
        b.append("<b>База:</b> <span style='font-family:Consolas;font-size:11px'>").append(esc(c.dbPath)).append("</span><br><br>");
        b.append("<b>Значение:</b><br><span style='font-family:Consolas;font-size:11.5px'>")
                .append(esc(shorten(c.value, 4000).isEmpty() ? "(пусто или не расшифровано)" : shorten(c.value, 4000))).append("</span>");
        Theme.info(this, "Кука — подробности", b.toString());
    }

    private void runAntivirus() {
        if (busy || cookies.isEmpty()) return;
        setBusy(true);
        status.setText("Проверка cookies антивирусом и эвристиками…");
        out.setText("Запущена проверка cookies: эвристики + ClamAV…\n");
        Theme.async(() -> {
            List<String> notes = new ArrayList<>();
            int susp = 0;
            for (BrowserCookies.Cookie c : cookies) if (!c.suspicious.isEmpty()) susp++;
            String report;
            if (susp > 0) {
                StringBuilder sb = new StringBuilder("Эвристики: подозрительных cookies — " + susp + "\n");
                int n = 0;
                for (BrowserCookies.Cookie c : cookies) {
                    if (!c.suspicious.isEmpty() && n++ < 30) sb.append("• ").append(c.host).append(" / ").append(c.name).append(" — ").append(BrowserCookies.suspiciousSummary(c)).append("\n");
                }
                report = sb.toString();
            } else {
                report = "Эвристики: подозрительных cookies не найдено.\n";
            }
            String clam = BrowserCookies.scanClamAv(cookies);
            String full = report + "\n" + clam;
            SwingUtilities.invokeLater(() -> {
                out.setText(full + "\n");
                setBusy(false);
                status.setText("Проверка антивирусом завершена");
            });
        }, () -> setBusy(false));
    }

    private void deleteOne(BrowserCookies.Cookie c) {
        if (busy) return;
        String msg = "Удалить cookie <b>" + esc(c.host) + "</b> / <b>" + esc(c.name) + "</b>?"
                + "<br><br>Перед удалением закройте " + esc(c.browser) + " — база будет сохранена в data\\backups.";
        if (!Theme.confirm(this, "Удалить cookie", msg, "Удалить", true)) return;
        runDelete(List.of(c));
    }

    private void removeSelected() {
        if (busy) return;
        List<BrowserCookies.Cookie> chosen = chosen();
        if (chosen.isEmpty()) return;
        String msg = "Удалить выбранные cookies: <b>" + chosen.size() + "</b>?"
                + "<br><br>Перед удалением закройте браузеры. Будет создана резервная копия cookie-баз в data\\backups.";
        if (!Theme.confirm(this, "Удаление cookies", msg, "Удалить", true)) return;
        runDelete(chosen);
    }

    private void removeAllCookies() {
        if (busy || cookies.isEmpty()) return;
        String msg = "Удалить <b>все cookies</b> всех найденных браузеров: <b>" + cookies.size() + "</b> шт.?"
                + "<br><br>Вы выйдете из аккаунтов во всех браузерах. Перед удалением закройте браузеры. "
                + "Будет создана резервная копия баз в data\\backups.";
        if (!Theme.confirm(this, "Удалить все cookies", msg, "Удалить все", true)) return;
        runDelete(new ArrayList<>(cookies));
    }

    private void runDelete(List<BrowserCookies.Cookie> chosen) {
        setBusy(true);
        status.setText("Удаление cookies: " + chosen.size() + "…");
        out.setText("Удаление cookies: " + chosen.size() + "…\n");
        Theme.async(() -> {
            List<String> notes = new ArrayList<>();
            String report = BrowserCookies.deleteCookies(chosen, notes);
            StringBuilder sb = new StringBuilder(report);
            for (String n : notes) sb.append("• ").append(n).append("\n");
            String finalText = sb.toString();
            SwingUtilities.invokeLater(() -> {
                out.setText(finalText + "\n");
                selected.clear();
                setBusy(false);
                loaded = false;
                refresh();
            });
        }, () -> setBusy(false));
    }
}
