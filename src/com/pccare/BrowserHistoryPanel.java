package com.pccare;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Полная история посещений всех браузеров: поиск, даты, переход по ссылке. */
@SuppressWarnings("serial")
public final class BrowserHistoryPanel extends JPanel {
    private static final int PAGE = 300;
    private final JTextField search = new JTextField();
    private final JLabel info = Theme.plain("", 12.5f, Theme.MUTED);
    private final JProgressBar bar = new JProgressBar(0, 100);
    private final JPanel list = new ScrollableList();
    private final JScrollPane scroll = new JScrollPane(list);

    /** Список истории: тянется по ширине вьюпорта и прокручивается по вертикали. */
    private static final class ScrollableList extends JPanel implements Scrollable {
        ScrollableList() {
            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
            setOpaque(false);
        }
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 22; }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return 220; }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }
    private final Theme.PillButton more = new Theme.PillButton("Показать ещё", new Color(0x2A3A57), Theme.TEXT);
    private final List<BrowserCookies.HistoryItem> all = new ArrayList<>();
    private boolean busy, loaded;
    private int limit = PAGE;

    public BrowserHistoryPanel() {
        setLayout(new BorderLayout(0, 10));
        setOpaque(true);
        setBackground(Theme.BG);
        setBorder(new EmptyBorder(10, 0, 6, 0));
        setPreferredSize(new Dimension(1000, 620));
        setMinimumSize(new Dimension(200, 420));
        JPanel top = new JPanel();
        top.setOpaque(false);
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        JLabel h = Theme.h2("Полная история браузеров");
        h.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(h);
        JLabel sub = Theme.plain("Все посещённые страницы Chrome, Edge, Яндекс Браузера, Opera, Brave, Vivaldi, Chromium и Firefox. Клик по строке — открыть ссылку в браузере.", 12.5f, Theme.MUTED);
        sub.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(sub);
        top.add(Box.createVerticalStrut(8));
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        row.setOpaque(false);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        search.setBackground(Theme.INPUT); search.setForeground(Theme.TEXT); search.setCaretColor(Theme.TEXT);
        search.setFont(Theme.font(Font.PLAIN, 13.5f));
        search.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Theme.BORDER, 1, true), new EmptyBorder(8, 10, 8, 10)));
        search.setPreferredSize(new Dimension(360, 36));
        search.setToolTipText("Поиск по заголовку, адресу, домену или браузеру");
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { render(); }
            @Override public void removeUpdate(DocumentEvent e) { render(); }
            @Override public void changedUpdate(DocumentEvent e) { render(); }
        });
        row.add(search);
        row.add(info);
        top.add(row);
        top.add(Box.createVerticalStrut(6));
        bar.setStringPainted(true); bar.setString("");
        bar.setForeground(Theme.NEON_CYAN); bar.setBackground(Theme.INPUT);
        bar.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(Theme.BORDER, 1, true), new EmptyBorder(2, 4, 2, 4)));
        bar.setAlignmentX(Component.LEFT_ALIGNMENT);
        bar.setMaximumSize(new Dimension(Integer.MAX_VALUE, 20));
        bar.setVisible(false);
        top.add(bar);
        add(top, BorderLayout.NORTH);

        scroll.setBorder(null); scroll.setOpaque(false); scroll.getViewport().setOpaque(false);
        scroll.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_ALWAYS);
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setWheelScrollingEnabled(true);
        scroll.setPreferredSize(new Dimension(900, 480));
        scroll.setMinimumSize(new Dimension(200, 300));
        scroll.getVerticalScrollBar().setUnitIncrement(24);
        add(scroll, BorderLayout.CENTER);

        JPanel bottom = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 0));
        bottom.setOpaque(false);
        more.addActionListener(e -> { limit += PAGE; render(); });
        more.setVisible(false);
        bottom.add(more);
        add(bottom, BorderLayout.SOUTH);
        load();
    }

    private void load() {
        if (busy) return;
        busy = true;
        bar.setVisible(true); bar.setIndeterminate(true); bar.setValue(0);
        info.setText("Поиск: чтение полной истории браузеров…");
        BrowserCookies.Progress p = (text, pct) -> SwingUtilities.invokeLater(() -> {
            info.setText(text);
            if (pct >= 0) { bar.setIndeterminate(false); bar.setValue(Math.max(0, Math.min(100, pct))); }
            else bar.setIndeterminate(true);
        });
        Theme.async(() -> {
            List<String> notes = new ArrayList<>();
            List<BrowserCookies.HistoryItem> items = BrowserCookies.loadFullHistory(notes, p);
            SwingUtilities.invokeLater(() -> {
                all.clear(); all.addAll(items);
                loaded = true; busy = false; limit = PAGE;
                bar.setVisible(false);
                render();
                StringBuilder sb = new StringBuilder("Всего записей: " + all.size());
                for (String n : notes) sb.append(" · ").append(n);
                info.setText(sb.toString());
            });
        }, () -> { busy = false; SwingUtilities.invokeLater(() -> bar.setVisible(false)); });
    }

    private void render() {
        if (!loaded) return;
        String q = search.getText() == null ? "" : search.getText().trim().toLowerCase(Locale.ROOT);
        List<BrowserCookies.HistoryItem> matched = new ArrayList<>();
        for (BrowserCookies.HistoryItem h : all) {
            if (q.isEmpty()) { matched.add(h); continue; }
            String hay = (h.title + " " + h.url + " " + h.browser + " " + h.profile + " " + h.host).toLowerCase(Locale.ROOT);
            if (hay.contains(q)) matched.add(h);
        }
        list.removeAll();
        Theme.RoundedPanel card = Theme.listCard();
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        int shown = 0;
        for (BrowserCookies.HistoryItem h : matched) {
            if (shown >= limit) break;
            Theme.RowPanel row = Theme.rowPanel();
            row.setBorder(new EmptyBorder(8, 10, 8, 10));
            StringBuilder sb = new StringBuilder();
            sb.append("<b>").append(esc(h.title)).append("</b>")
                    .append(" <span style='color:#8EA3C4'>· ").append(esc(h.browser)).append(" / ").append(esc(h.profile)).append("</span><br>")
                    .append("<span style='color:#22D3EE;font-family:Consolas;font-size:11px'>").append(esc(shorten(h.url, 150))).append("</span><br>")
                    .append("<span style='color:#8EA3C4'>").append(esc(h.lastVisitText == null ? "" : h.lastVisitText))
                    .append(" · посещений: ").append(h.visits).append("</span>");
            JLabel lbl = Theme.htmlLabel(sb.toString(), 820, 12.5f, Theme.TEXT);
            row.add(lbl, BorderLayout.CENTER);
            attachClick(row, () -> openUrl(h.url));
            card.add(row);
            card.add(Theme.separator());
            shown++;
        }
        if (matched.isEmpty()) {
            JLabel empty = Theme.plain("Ничего не найдено.", 13f, Theme.MUTED);
            empty.setBorder(new EmptyBorder(12, 12, 12, 12));
            card.add(empty);
        }
        list.add(card);
        list.revalidate(); list.repaint();
        more.setVisible(matched.size() > shown);
        info.setText("Показано " + shown + " из " + matched.size() + " · всего в истории: " + all.size());
    }

    private static void attachClick(Component c, Runnable r) {
        c.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        c.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e)) r.run();
            }
        });
        if (c instanceof Container ct) for (Component ch : ct.getComponents()) attachClick(ch, r);
    }

    private void openUrl(String url) {
        try {
            if (url != null && !url.isBlank() && Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(java.net.URI.create(url));
            } else Theme.info(this, "Полная история", "Не удалось открыть ссылку: " + url);
        } catch (Exception e) {
            Theme.info(this, "Полная история", "Не удалось открыть ссылку: " + e.getMessage());
        }
    }

    private static String shorten(String s, int max) {
        if (s == null) return "";
        String t = s.replace("\n", " ").replace("\r", " ").trim();
        return t.length() > max ? t.substring(0, max - 1) + "…" : t;
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
